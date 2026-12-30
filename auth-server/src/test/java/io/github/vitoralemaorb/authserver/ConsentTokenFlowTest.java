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
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

/**
 * Os casos K1 a K4 da spec, com as cadeias reais: do consentimento autorizado aos tokens da receptora.
 */
// Mesmas anotações do ConsentDecisionFlowTest: o Spring reaproveita o contexto e o container.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "FINANCE_HUB_CLIENT_SECRET=financesecret")
@Transactional
class ConsentTokenFlowTest {

    private static final String REDIRECT_URI = "http://127.0.0.1:8090/authorized";
    private static final String ANA_CPF = "52998224725";
    private static final String ANA_PASSWORD = "senha-da-ana";

    // Par de exemplo da RFC 7636 (apêndice B).
    private static final String CODE_VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CODE_CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private ConsentRepository consentRepository;

    // O da aplicação: confere a assinatura antes de mostrar os claims.
    @Autowired
    private JwtDecoder jwtDecoder;

    private MockMvcTester mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcTester.from(context, builder -> builder.apply(springSecurity()).build());
        appUserRepository.save(new AppUser("ana", "{noop}" + ANA_PASSWORD, ANA_CPF));
    }

    @Test
    @DisplayName("K1: o access token tem o consent_id do consentimento autorizado e o CPF da Ana")
    void addsTheConsentIdToTheAccessToken() throws Exception {
        Consent consent = newConsent();

        Jwt accessToken = decode(authoriseAndGetTokens(consent), "access_token");

        assertThat(accessToken.getClaimAsString("consent_id")).isEqualTo(ConsentUrn.of(consent.getId()));
        assertThat(accessToken.getClaimAsString("cpf")).isEqualTo(ANA_CPF);
    }

    @Test
    @DisplayName("K2: o id_token não tem o consent_id")
    void doesNotAddTheConsentIdToTheIdToken() throws Exception {
        Jwt idToken = decode(authoriseAndGetTokens(newConsent()), "id_token");

        assertThat(idToken.getSubject()).isEqualTo("ana");
        assertThat(idToken.hasClaim("consent_id")).isFalse();
    }

    @Test
    @DisplayName("K3: o token de client_credentials não tem consent_id nem cpf")
    void doesNotAddCustomerClaimsToTheClientToken() throws Exception {
        Jwt accessToken = decode(requestTokens(Map.of(
                "grant_type", "client_credentials",
                "scope", "consents")), "access_token");

        assertThat(accessToken.getSubject()).isEqualTo("finance-hub");
        assertThat(accessToken.hasClaim("consent_id")).isFalse();
        assertThat(accessToken.hasClaim("cpf")).isFalse();
    }

    @Test
    @DisplayName("K4: o refresh gera outro access token, com o mesmo consent_id")
    void keepsTheConsentIdAfterARefresh() throws Exception {
        Consent consent = newConsent();
        Map<String, Object> firstTokens = authoriseAndGetTokens(consent);

        Map<String, Object> newTokens = requestTokens(Map.of(
                "grant_type", "refresh_token",
                "refresh_token", (String) firstTokens.get("refresh_token")));

        assertThat(newTokens.get("access_token")).isNotEqualTo(firstTokens.get("access_token"));
        assertThat(decode(newTokens, "access_token").getClaimAsString("consent_id"))
                .isEqualTo(ConsentUrn.of(consent.getId()));
    }

    // O que a receptora faz antes, pela API: aqui, direto no banco.
    private Consent newConsent() {
        Instant createdAt = Instant.now().minus(Duration.ofMinutes(1));
        return consentRepository.save(new Consent("finance-hub", ANA_CPF,
                Set.of(ConsentPermission.ACCOUNTS_READ, ConsentPermission.ACCOUNTS_BALANCES_READ),
                createdAt.plus(Duration.ofDays(30)), createdAt));
    }

    // O caminho feliz inteiro: o login, o pedido, o clique em Autorizar e a troca do code.
    private Map<String, Object> authoriseAndGetTokens(Consent consent) throws Exception {
        MockHttpSession session = new MockHttpSession();
        logIn(session);
        String consentScope = "consent:" + ConsentUrn.of(consent.getId());

        String page = redirectOf(mvc.get().uri("/oauth2/authorize").session(session)
                .accept(MediaType.TEXT_HTML)
                .queryParam("response_type", "code")
                .queryParam("client_id", "finance-hub")
                .queryParam("redirect_uri", REDIRECT_URI)
                .queryParam("scope", "openid accounts balances " + consentScope)
                .queryParam("state", "estado-da-receptora")
                .queryParam("code_challenge", CODE_CHALLENGE)
                .queryParam("code_challenge_method", "S256")
                .exchange());

        String callback = redirectOf(mvc.post().uri("/oauth2/authorize").session(session)
                .param("client_id", "finance-hub")
                .param("state", queryParam(page, "state"))
                .param("scope", "accounts", "balances", consentScope)
                .exchange());

        return requestTokens(Map.of(
                "grant_type", "authorization_code",
                "code", queryParam(callback, "code"),
                "redirect_uri", REDIRECT_URI,
                "code_verifier", CODE_VERIFIER));
    }

    // Login de verdade, e não o user("ana"): o id_token leva a hora do login, que o simulado não tem.
    private void logIn(MockHttpSession session) {
        assertThat(redirectOf(mvc.post().uri("/login").session(session).with(csrf())
                .param("username", "ana")
                .param("password", ANA_PASSWORD)
                .exchange())).isEqualTo("/");
    }

    // A receptora no /oauth2/token, com o id e o segredo dela.
    private Map<String, Object> requestTokens(Map<String, String> params) throws Exception {
        var request = mvc.post().uri("/oauth2/token").with(httpBasic("finance-hub", "financesecret"));
        for (Map.Entry<String, String> param : params.entrySet()) {
            request = request.param(param.getKey(), param.getValue());
        }
        MvcTestResult result = request.exchange();
        assertThat(result).hasStatus(HttpStatus.OK);
        return JsonPath.read(result.getResponse().getContentAsString(), "$");
    }

    private Jwt decode(Map<String, Object> tokens, String name) {
        return jwtDecoder.decode((String) tokens.get(name));
    }

    private static String redirectOf(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.FOUND);
        return result.getResponse().getRedirectedUrl();
    }

    private static String queryParam(String url, String name) {
        String value = UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst(name);
        assertThat(value).as("%s em %s", name, url).isNotNull();
        return UriUtils.decode(value, StandardCharsets.UTF_8);
    }
}
