package io.github.vitoralemaorb.authserver;

import com.jayway.jsonpath.JsonPath;
import io.github.vitoralemaorb.authserver.consent.Consent;
import io.github.vitoralemaorb.authserver.consent.ConsentPermission;
import io.github.vitoralemaorb.authserver.consent.ConsentRepository;
import io.github.vitoralemaorb.authserver.consent.ConsentUrn;
import io.github.vitoralemaorb.authserver.user.AppUser;
import io.github.vitoralemaorb.authserver.user.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

/**
 * Fotografa o comportamento de segurança visto de fora: precisa passar igual antes e depois
 * de declarar as cadeias explicitamente.
 */
// Mesmas anotações do AuthServerApplicationTests: o Spring reaproveita o contexto e o container.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"FINANCE_HUB_CLIENT_SECRET=financesecret", "BANCO_ORION_CLIENT_SECRET=orionsecret"})
// Desfaz a Ana no fim de cada teste: outros testes do mesmo contexto exigem que ela não exista.
@Transactional
class SecurityFilterChainsTest {

    private static final String ISSUER = "http://localhost:9000";
    private static final String REDIRECT_URI = "http://127.0.0.1:8090/authorized";
    private static final String ANA_CPF = "52998224725";
    private static final String ANA_PASSWORD = "senha-da-ana";

    // Par de exemplo da RFC 7636 (apêndice B): o challenge é o SHA-256 do verifier.
    private static final String CODE_VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CODE_CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private ConsentRepository consentRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtDecoder jwtDecoder;

    private MockMvcTester mvc;

    @BeforeEach
    void setUp() {
        // springSecurity() coloca as cadeias reais na frente das requisições.
        mvc = MockMvcTester.from(context, builder -> builder.apply(springSecurity()).build());
        appUserRepository.save(new AppUser("ana", passwordEncoder.encode(ANA_PASSWORD), ANA_CPF));
    }

    @Test
    @DisplayName("Publica o discovery com o issuer fixo e os endpoints, sem exigir login")
    void publishesTheDiscoveryDocument() {
        assertThat(mvc.get().uri("/.well-known/openid-configuration"))
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.issuer", value -> assertThat(value).isEqualTo(ISSUER))
                .hasPathSatisfying("$.authorization_endpoint",
                        value -> assertThat(value).isEqualTo(ISSUER + "/oauth2/authorize"))
                .hasPathSatisfying("$.token_endpoint",
                        value -> assertThat(value).isEqualTo(ISSUER + "/oauth2/token"))
                .hasPathSatisfying("$.jwks_uri",
                        value -> assertThat(value).isEqualTo(ISSUER + "/oauth2/jwks"));
    }

    @Test
    @DisplayName("Publica as chaves públicas (JWKS) sem exigir login")
    void publishesTheJwks() {
        assertThat(mvc.get().uri("/oauth2/jwks"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.keys[0].kty").isEqualTo("RSA");
    }

    @Test
    @DisplayName("Leva ao /login quem pede autorização pelo navegador sem ter entrado")
    void redirectsTheAuthorizationRequestToLogin() {
        assertThat(authorize(new MockHttpSession(), createConsentScope()))
                .hasStatus(HttpStatus.FOUND)
                .hasRedirectedUrl("/login");
    }

    @Test
    @DisplayName("Leva ao /login quem abre qualquer outra página sem ter entrado")
    void redirectsAnyOtherPageToLogin() {
        assertThat(mvc.get().uri("/").accept(MediaType.TEXT_HTML))
                .hasStatus(HttpStatus.FOUND)
                .hasRedirectedUrl("/login");
    }

    @Test
    @DisplayName("Mostra a página de login padrão")
    void showsTheLoginPage() {
        assertThat(mvc.get().uri("/login").accept(MediaType.TEXT_HTML))
                .hasStatusOk()
                .bodyText().contains("name=\"username\"", "name=\"password\"");
    }

    @Test
    @DisplayName("Responde 401 no /oauth2/token quando o segredo do client está errado")
    void rejectsAWrongClientSecret() {
        assertThat(mvc.post().uri("/oauth2/token")
                .with(httpBasic("finance-hub", "segredo-errado"))
                .param("grant_type", "authorization_code")
                .param("code", "qualquer"))
                .hasStatus(HttpStatus.UNAUTHORIZED)
                .bodyJson()
                .extractingPath("$.error").isEqualTo("invalid_client");
    }

    @Test
    @DisplayName("Fluxo completo: login, consentimento e um token com issuer e CPF, aceito pelo /userinfo")
    void issuesATokenThroughTheAuthorizationCodeFlow() throws Exception {
        String consentScope = createConsentScope();
        String accessToken = obtainAccessToken(consentScope);

        // Decodifica com o bean da aplicação: a assinatura também é conferida.
        Jwt jwt = jwtDecoder.decode(accessToken);
        assertThat(jwt.getClaimAsString("iss")).isEqualTo(ISSUER);
        assertThat(jwt.getSubject()).isEqualTo("ana");
        assertThat(jwt.getAudience()).containsExactly("finance-hub");
        assertThat(jwt.getClaimAsStringList("scope")).containsExactlyInAnyOrder("openid", "accounts", consentScope);
        assertThat(jwt.getClaimAsString("cpf")).isEqualTo(ANA_CPF);

        // O próprio servidor aceita o token que emitiu.
        assertThat(mvc.get().uri("/userinfo").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.sub").isEqualTo("ana");
    }

    // O mesmo caminho do scripts/obter-token.ps1, com a sessão fazendo o papel do navegador.
    private String obtainAccessToken(String consentScope) throws Exception {
        MockHttpSession session = new MockHttpSession();

        // 1. Sem login: o pedido fica guardado na sessão.
        assertThat(authorize(session, consentScope)).hasRedirectedUrl("/login");

        // 2. Login: volta para o pedido guardado.
        MvcTestResult login = mvc.post().uri("/login").session(session).with(csrf())
                .param("username", "ana")
                .param("password", ANA_PASSWORD)
                .exchange();
        assertThat(login).hasStatus(HttpStatus.FOUND);
        URI savedRequest = URI.create(login.getResponse().getRedirectedUrl());
        assertThat(savedRequest.getPath()).isEqualTo("/oauth2/authorize");

        // 3. O servidor leva à nossa tela de consentimento. O state dela é do servidor, diferente do nosso.
        MvcTestResult consentRedirect = mvc.get().uri(savedRequest).session(session)
                .accept(MediaType.TEXT_HTML)
                .exchange();
        assertThat(consentRedirect).hasStatus(HttpStatus.FOUND);
        URI consentUri = URI.create(consentRedirect.getResponse().getRedirectedUrl());
        assertThat(consentUri.getPath()).isEqualTo("/oauth2/consent");
        MvcTestResult consentPage = mvc.get().uri(consentUri).session(session)
                .accept(MediaType.TEXT_HTML)
                .exchange();
        assertThat(consentPage).hasStatusOk();
        Matcher state = Pattern.compile("name=\"state\" value=\"([^\"]+)\"")
                .matcher(consentPage.getResponse().getContentAsString());
        assertThat(state.find()).isTrue();

        // 4. Consentimento aprovado: volta para a receptora com o code.
        MvcTestResult approval = mvc.post().uri("/oauth2/authorize").session(session)
                .param("client_id", "finance-hub")
                .param("state", state.group(1))
                .param("scope", "accounts", consentScope)
                .exchange();
        assertThat(approval).hasStatus(HttpStatus.FOUND);
        String callback = approval.getResponse().getRedirectedUrl();
        assertThat(callback).startsWith(REDIRECT_URI + "?code=");
        String code = UriComponentsBuilder.fromUriString(callback).build().getQueryParams().getFirst("code");

        // 5. Troca do code pelo token, sem sessão: quem chama agora é o client.
        MvcTestResult token = mvc.post().uri("/oauth2/token")
                .with(httpBasic("finance-hub", "financesecret"))
                .param("grant_type", "authorization_code")
                .param("code", code)
                .param("redirect_uri", REDIRECT_URI)
                .param("code_verifier", CODE_VERIFIER)
                .exchange();
        assertThat(token).hasStatusOk();
        return JsonPath.read(token.getResponse().getContentAsString(), "$.access_token");
    }

    // O que a receptora faz antes, pela API: aqui, direto no banco.
    private String createConsentScope() {
        Instant now = Instant.now();
        Consent consent = consentRepository.save(new Consent("finance-hub", ANA_CPF,
                Set.of(ConsentPermission.ACCOUNTS_READ), now.plus(Duration.ofDays(30)), now));
        return "consent:" + ConsentUrn.of(consent.getId());
    }

    private MvcTestResult authorize(MockHttpSession session, String consentScope) {
        return mvc.get().uri("/oauth2/authorize").session(session)
                .accept(MediaType.TEXT_HTML)
                // queryParam, e não param: o servidor só aceita o que veio na URL.
                .queryParam("response_type", "code")
                .queryParam("client_id", "finance-hub")
                .queryParam("redirect_uri", REDIRECT_URI)
                .queryParam("scope", "openid accounts " + consentScope)
                .queryParam("state", "estado-da-receptora")
                .queryParam("code_challenge", CODE_CHALLENGE)
                .queryParam("code_challenge_method", "S256")
                .exchange();
    }
}
