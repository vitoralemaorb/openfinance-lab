package io.github.vitoralemaorb.authserver;

import io.github.vitoralemaorb.authserver.consent.Consent;
import io.github.vitoralemaorb.authserver.consent.ConsentPermission;
import io.github.vitoralemaorb.authserver.consent.ConsentRepository;
import io.github.vitoralemaorb.authserver.consent.ConsentUrn;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static io.github.vitoralemaorb.authserver.consent.ConsentPermission.ACCOUNTS_BALANCES_READ;
import static io.github.vitoralemaorb.authserver.consent.ConsentPermission.ACCOUNTS_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

/**
 * Os casos A1 a A5 da spec, com as cadeias reais: prova que o validador está encaixado
 * e que o erro volta para a receptora.
 */
// Mesmas anotações do SecurityFilterChainsTest: o Spring reaproveita o contexto e o container.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"FINANCE_HUB_CLIENT_SECRET=financesecret", "BANCO_ORION_CLIENT_SECRET=orionsecret"})
@Transactional
class ConsentAuthorizationRequestTest {

    private static final String FINANCE_HUB = "finance-hub";
    private static final String REDIRECT_URI = "http://127.0.0.1:8090/authorized";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ConsentRepository consentRepository;

    private MockMvcTester mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcTester.from(context, builder -> builder.apply(springSecurity()).build());
    }

    @Test
    @DisplayName("A1: o pedido com os escopos do consentimento leva ao login")
    void redirectsAValidRequestToLogin() {
        String consent = scopeOf(newConsent(FINANCE_HUB, ACCOUNTS_READ, ACCOUNTS_BALANCES_READ));

        assertThat(authorize("openid accounts balances " + consent))
                .hasStatus(HttpStatus.FOUND)
                .hasRedirectedUrl("/login");
    }

    @Test
    @DisplayName("A2: recusa escopos de dados sem consentimento")
    void rejectsDataScopesWithoutAConsent() {
        assertInvalidScope("openid accounts");
    }

    @Test
    @DisplayName("A3: recusa dois consentimentos no mesmo pedido")
    void rejectsTwoConsents() {
        String first = scopeOf(newConsent(FINANCE_HUB, ACCOUNTS_READ));
        String second = scopeOf(newConsent(FINANCE_HUB, ACCOUNTS_READ));

        assertInvalidScope("accounts " + first + " " + second);
    }

    @Test
    @DisplayName("A4: recusa um consentimento inexistente ou uma URN inválida")
    void rejectsAnUnknownConsent() {
        assertInvalidScope("accounts consent:" + ConsentUrn.of(UUID.randomUUID()));
        assertInvalidScope("accounts consent:abc");
    }

    @Test
    @DisplayName("A4: recusa o consentimento de outro client")
    void rejectsTheConsentOfAnotherClient() {
        assertInvalidScope("accounts " + scopeOf(newConsent("outro-client", ACCOUNTS_READ)));
    }

    @Test
    @DisplayName("A4: recusa um consentimento já autorizado e, depois, rejeitado")
    void rejectsADecidedConsent() {
        Consent consent = newConsent(FINANCE_HUB, ACCOUNTS_READ);

        consent.authorise(Instant.now());
        assertInvalidScope("accounts " + scopeOf(consent));

        consent.revoke(Instant.now());
        assertInvalidScope("accounts " + scopeOf(consent));
    }

    @Test
    @DisplayName("A4: recusa um consentimento criado há mais de 60 minutos")
    void rejectsAnOverdueConsent() {
        Instant createdAt = Instant.now().minus(Duration.ofMinutes(61));

        assertInvalidScope("accounts " + scopeOf(consentCreatedAt(createdAt, FINANCE_HUB, ACCOUNTS_READ)));
    }

    @Test
    @DisplayName("A5: recusa escopos diferentes das permissões, ou nenhum escopo de dados")
    void rejectsScopesThatDoNotMatchThePermissions() {
        String consent = scopeOf(newConsent(FINANCE_HUB, ACCOUNTS_READ));

        assertInvalidScope("accounts transactions " + consent);
        assertInvalidScope(consent);
    }

    // O validador do redirect_uri continua valendo, e antes do nosso.
    @Test
    @DisplayName("Não redireciona o erro para um redirect_uri que não é do client")
    void doesNotRedirectTheErrorToAnUnknownUri() {
        MvcTestResult result = authorize("openid accounts", "https://site-estranho.example/authorized");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result.getResponse().getRedirectedUrl()).isNull();
    }

    private void assertInvalidScope(String scope) {
        MvcTestResult result = authorize(scope);

        assertThat(result).hasStatus(HttpStatus.FOUND);
        assertThat(result.getResponse().getRedirectedUrl())
                .startsWith(REDIRECT_URI + "?error=invalid_scope")
                .endsWith("&state=estado-da-receptora");
    }

    private Consent newConsent(String clientId, ConsentPermission... permissions) {
        return consentCreatedAt(Instant.now(), clientId, permissions);
    }

    private Consent consentCreatedAt(Instant createdAt, String clientId, ConsentPermission... permissions) {
        return consentRepository.save(new Consent(clientId, "52998224725", Set.of(permissions),
                createdAt.plus(Duration.ofDays(30)), createdAt));
    }

    private static String scopeOf(Consent consent) {
        return "consent:" + ConsentUrn.of(consent.getId());
    }

    private MvcTestResult authorize(String scope) {
        return authorize(scope, REDIRECT_URI);
    }

    private MvcTestResult authorize(String scope, String redirectUri) {
        return mvc.get().uri("/oauth2/authorize")
                .accept(MediaType.TEXT_HTML)
                // queryParam, e não param: o servidor só aceita o que veio na URL.
                .queryParam("response_type", "code")
                .queryParam("client_id", FINANCE_HUB)
                .queryParam("redirect_uri", redirectUri)
                .queryParam("scope", scope)
                .queryParam("state", "estado-da-receptora")
                // Par de exemplo da RFC 7636 (apêndice B).
                .queryParam("code_challenge", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
                .queryParam("code_challenge_method", "S256")
                .exchange();
    }
}
