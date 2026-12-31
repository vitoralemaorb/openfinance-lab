package io.github.vitoralemaorb.authserver;

import io.github.vitoralemaorb.authserver.consent.Consent;
import io.github.vitoralemaorb.authserver.consent.ConsentActor;
import io.github.vitoralemaorb.authserver.consent.ConsentPermission;
import io.github.vitoralemaorb.authserver.consent.ConsentRepository;
import io.github.vitoralemaorb.authserver.consent.ConsentService;
import io.github.vitoralemaorb.authserver.consent.ConsentStatus;
import io.github.vitoralemaorb.authserver.consent.ConsentUrn;
import io.github.vitoralemaorb.authserver.consent.RejectionReason;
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
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

/**
 * Os casos T1 a T6 da spec, com as cadeias reais: do pedido de autorização ao clique da cliente.
 */
// Mesmas anotações do SecurityFilterChainsTest: o Spring reaproveita o contexto e o container.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"FINANCE_HUB_CLIENT_SECRET=financesecret", "BANCO_ORION_CLIENT_SECRET=orionsecret"})
@Transactional
class ConsentDecisionFlowTest {

    private static final String REDIRECT_URI = "http://127.0.0.1:8090/authorized";
    private static final String ANA_CPF = "52998224725";
    private static final String BRUNO_CPF = "11144477735";
    private static final Pattern SCOPE_FIELD = Pattern.compile("name=\"scope\" value=\"([^\"]+)\"");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private ConsentRepository consentRepository;

    @Autowired
    private ConsentService consentService;

    private MockMvcTester mvc;
    private MockHttpSession session;

    @BeforeEach
    void setUp() {
        mvc = MockMvcTester.from(context, builder -> builder.apply(springSecurity()).build());
        session = new MockHttpSession();
        appUserRepository.save(new AppUser("ana", "hash", ANA_CPF));
    }

    @Test
    @DisplayName("T1 e T2: a Ana vê o pedido, autoriza, e a receptora recebe o code")
    void authorisesTheConsent() throws Exception {
        Consent consent = newConsent(ANA_CPF);
        URI page = requestAuthorization(consent);

        String html = openPage(page, HttpStatus.OK);
        assertThat(html).contains("Finance Hub", "Dados das contas", "Saldos", "529.***.***-25");

        // Envia o que o formulário da tela enviaria.
        List<String> scopes = SCOPE_FIELD.matcher(html).results().map(result -> result.group(1)).toList();
        assertCode(submit(page, scopes.toArray(String[]::new)));
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AUTHORISED);
        assertThat(consent.getStatusUpdatedAt()).isAfter(consent.getCreatedAt());
    }

    @Test
    @DisplayName("T3: a Ana recusa, e a receptora recebe access_denied")
    void rejectsTheConsent() {
        Consent consent = newConsent(ANA_CPF);

        assertAccessDenied(submit(requestAuthorization(consent)));

        assertRejected(consent, ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED);
    }

    // O servidor lembra os escopos da primeira autorização e os soma aos do clique: sem olhar só o clique,
    // esta recusa daria um code à receptora.
    @Test
    @DisplayName("T3: a recusa vale mesmo depois de a Ana já ter autorizado outro consentimento")
    void rejectsTheConsentAfterAnEarlierAuthorisation() {
        Consent first = newConsent(ANA_CPF);
        assertCode(submit(requestAuthorization(first), allScopesOf(first)));

        Consent second = newConsent(ANA_CPF);
        assertAccessDenied(submit(requestAuthorization(second)));

        assertRejected(second, ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED);
        assertThat(first.getStatus()).isEqualTo(ConsentStatus.AUTHORISED);
    }

    @Test
    @DisplayName("Um POST montado à mão com só parte dos escopos é uma recusa")
    void treatsAPartialSubmissionAsARejection() {
        Consent consent = newConsent(ANA_CPF);

        assertAccessDenied(submit(requestAuthorization(consent), "accounts", scopeOf(consent)));

        assertRejected(consent, ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED);
    }

    @Test
    @DisplayName("T4: a tela do consentimento do Bruno mostra um erro sem botões, e nada muda")
    void showsAnErrorForTheConsentOfAnotherCustomer() throws Exception {
        Consent consent = newConsent(BRUNO_CPF);

        assertThat(openPage(requestAuthorization(consent), HttpStatus.FORBIDDEN))
                .contains("outro CPF")
                .doesNotContain("<button");

        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AWAITING_AUTHORISATION);
    }

    @Test
    @DisplayName("T5: o POST direto no consentimento do Bruno é recusado pela instituição")
    void rejectsADirectPostForAnotherCustomer() {
        Consent consent = newConsent(BRUNO_CPF);

        assertAccessDenied(submit(requestAuthorization(consent), allScopesOf(consent)));

        assertRejected(consent, ConsentActor.ASPSP, RejectionReason.INTERNAL_SECURITY_REASON);
    }

    @Test
    @DisplayName("T6: revogado entre a tela e o clique, o Autorizar recebe access_denied e o motivo não muda")
    void doesNotAuthoriseAConsentRevokedMeanwhile() throws Exception {
        Consent consent = newConsent(ANA_CPF);
        URI page = requestAuthorization(consent);
        openPage(page, HttpStatus.OK);

        consent.authorise(Instant.now());
        consentService.revoke("finance-hub", ConsentUrn.of(consent.getId()));

        assertAccessDenied(submit(page, allScopesOf(consent)));
        assertRejected(consent, ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REVOKED);
    }

    @Test
    @DisplayName("Com o mesmo pedido em duas abas, a segunda recebe access_denied, e o consentimento segue autorizado")
    void doesNotDecideTheSameConsentTwice() {
        Consent consent = newConsent(ANA_CPF);
        URI firstTab = requestAuthorization(consent);
        URI secondTab = requestAuthorization(consent);

        assertCode(submit(firstTab, allScopesOf(consent)));
        assertAccessDenied(submit(secondTab, allScopesOf(consent)));

        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AUTHORISED);
    }

    private static void assertCode(String callback) {
        assertThat(callback).startsWith(REDIRECT_URI + "?code=").endsWith("&state=estado-da-receptora");
    }

    private static void assertAccessDenied(String callback) {
        assertThat(callback).startsWith(REDIRECT_URI + "?error=access_denied").endsWith("&state=estado-da-receptora");
    }

    private static void assertRejected(Consent consent, ConsentActor by, RejectionReason reason) {
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.REJECTED);
        assertThat(consent.getRejectedBy()).isEqualTo(by);
        assertThat(consent.getRejectionReason()).isEqualTo(reason);
    }

    // O que a receptora faz antes, pela API: aqui, direto no banco.
    private Consent newConsent(String cpf) {
        Instant createdAt = Instant.now().minus(Duration.ofMinutes(1));
        return consentRepository.save(new Consent("finance-hub", cpf,
                Set.of(ConsentPermission.ACCOUNTS_READ, ConsentPermission.ACCOUNTS_BALANCES_READ),
                createdAt.plus(Duration.ofDays(30)), createdAt));
    }

    private static String scopeOf(Consent consent) {
        return "consent:" + ConsentUrn.of(consent.getId());
    }

    private static String[] allScopesOf(Consent consent) {
        return new String[]{"accounts", "balances", scopeOf(consent)};
    }

    // Com a Ana já logada, o servidor leva direto à tela. Devolve o endereço dela.
    private URI requestAuthorization(Consent consent) {
        MvcTestResult result = mvc.get().uri("/oauth2/authorize").session(session).with(user("ana"))
                .accept(MediaType.TEXT_HTML)
                .queryParam("response_type", "code")
                .queryParam("client_id", "finance-hub")
                .queryParam("redirect_uri", REDIRECT_URI)
                .queryParam("scope", "openid accounts balances " + scopeOf(consent))
                .queryParam("state", "estado-da-receptora")
                // Par de exemplo da RFC 7636 (apêndice B).
                .queryParam("code_challenge", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
                .queryParam("code_challenge_method", "S256")
                .exchange();
        assertThat(result).hasStatus(HttpStatus.FOUND);
        URI page = URI.create(result.getResponse().getRedirectedUrl());
        assertThat(page.getPath()).isEqualTo("/oauth2/consent");
        return page;
    }

    private String openPage(URI page, HttpStatus expected) throws Exception {
        MvcTestResult result = mvc.get().uri(page).session(session).with(user("ana"))
                .accept(MediaType.TEXT_HTML)
                .exchange();
        assertThat(result).hasStatus(expected);
        return result.getResponse().getContentAsString();
    }

    // O clique num dos botões. Sem escopos, é o Recusar. Devolve para onde a receptora é chamada.
    private String submit(URI page, String... scopes) {
        // O state da tela é do servidor, diferente do da receptora.
        String state = UriComponentsBuilder.fromUri(page).build().getQueryParams().getFirst("state");
        var form = mvc.post().uri("/oauth2/authorize").session(session).with(user("ana"))
                .param("client_id", "finance-hub")
                .param("state", UriUtils.decode(state, StandardCharsets.UTF_8));
        if (scopes.length > 0) {
            form = form.param("scope", scopes);
        }
        MvcTestResult result = form.exchange();
        assertThat(result).hasStatus(HttpStatus.FOUND);
        return result.getResponse().getRedirectedUrl();
    }
}
