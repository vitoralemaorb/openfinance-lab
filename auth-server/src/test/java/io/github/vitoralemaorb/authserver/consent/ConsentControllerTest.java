package io.github.vitoralemaorb.authserver.consent;

import io.github.vitoralemaorb.authserver.config.ConsentApiSecurityConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@WebMvcTest(ConsentController.class)
@Import(ConsentApiSecurityConfig.class)
class ConsentControllerTest {

    private static final String CONSENTS_URL = "/open-banking/consents/v1/consents";
    private static final String CONSENT_URL = CONSENTS_URL + "/{consentId}";
    private static final String FINANCE_HUB = "finance-hub";
    private static final String ANA_CPF = "52998224725";
    private static final String URN = "urn:openfinance-lab:7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33";
    private static final Instant CREATED_AT = Instant.parse("2026-12-22T14:00:00Z");

    private static final String VALID_BODY = """
            {
              "data": {
                "loggedUser": { "document": { "identification": "52998224725", "rel": "CPF" } },
                "permissions": ["ACCOUNTS_READ", "ACCOUNTS_BALANCES_READ"],
                "expirationDateTime": "2027-06-22T14:00:00Z"
              }
            }
            """;

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private ConsentService consentService;

    // A cadeia de segurança exige um; o jwt() dos testes entrega o token já conferido.
    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    @DisplayName("C1 e C2: cria com 201, em nome do client do token e sem devolver o CPF")
    void createsTheConsentForTheClientInTheToken() {
        given(consentService.create(eq(FINANCE_HUB), any())).willReturn(ConsentResponse.from(consent()));

        MvcTestResult result = post(VALID_BODY);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.consentId").isEqualTo(URN);
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("AWAITING_AUTHORISATION");
        assertThat(result).bodyJson().extractingPath("$.data.creationDateTime").isEqualTo("2026-12-22T14:00:00Z");
        assertThat(result).bodyJson().doesNotHavePath("$.data.rejection");
        assertThat(result).bodyText().doesNotContain(ANA_CPF);
    }

    @Test
    @DisplayName("C3: responde 401 sem token")
    void returnsUnauthorizedWithoutAToken() {
        assertThat(mvc.post().uri(CONSENTS_URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        then(consentService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("C4: responde 403 quando o token não tem o escopo consents")
    void returnsForbiddenWithoutTheConsentsScope() {
        assertThat(mvc.post().uri(CONSENTS_URL).with(token("ana", "accounts"))
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .hasStatus(HttpStatus.FORBIDDEN);
        then(consentService).shouldHaveNoInteractions();
    }

    // O escopo está certo, mas o token é da Ana (sub = ana), e não da receptora (sub = aud = finance-hub).
    @Test
    @DisplayName("C12: responde 403 para o token de uma usuária, mesmo com o escopo consents")
    void returnsForbiddenForAUserTokenWithTheConsentsScope() {
        assertThat(mvc.post().uri(CONSENTS_URL).with(token("ana", "consents"))
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri(CONSENT_URL, URN).with(token("ana", "consents")))
                .hasStatus(HttpStatus.FORBIDDEN);
        then(consentService).shouldHaveNoInteractions();
    }

    // C5: sem data, sem permissões, sem expiração, sem documento. C6: permissão desconhecida. Por fim, JSON quebrado.
    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            """
            {"data": {"loggedUser": {"document": {"identification": "52998224725", "rel": "CPF"}},
             "permissions": [], "expirationDateTime": "2027-06-22T14:00:00Z"}}""",
            """
            {"data": {"loggedUser": {"document": {"identification": "52998224725", "rel": "CPF"}},
             "permissions": ["ACCOUNTS_READ"]}}""",
            """
            {"data": {"loggedUser": {},
             "permissions": ["ACCOUNTS_READ"], "expirationDateTime": "2027-06-22T14:00:00Z"}}""",
            """
            {"data": {"loggedUser": {"document": {"identification": "52998224725", "rel": "CPF"}},
             "permissions": ["LOANS_READ"], "expirationDateTime": "2027-06-22T14:00:00Z"}}""",
            "{\"data\":"
    })
    @DisplayName("C5 e C6: responde 400 em ProblemDetail quando o corpo está incompleto ou malformado")
    void returnsBadRequestForAnInvalidBody(String body) {
        assertProblem(post(body), HttpStatus.BAD_REQUEST, "Requisição inválida");
        then(consentService).shouldHaveNoInteractions();
    }

    @ParameterizedTest
    @EnumSource(value = ConsentErrorCode.class, mode = EnumSource.Mode.EXCLUDE,
            names = "CONSENTIMENTO_EM_STATUS_REJEITADO")
    @DisplayName("C7 a C10: responde 422 com o código oficial quando o pedido quebra uma regra")
    void returnsUnprocessableContentWithTheOfficialCode(ConsentErrorCode code) {
        given(consentService.create(eq(FINANCE_HUB), any()))
                .willThrow(new InvalidConsentException(code, "O motivo da recusa."));

        MvcTestResult result = post(VALID_BODY);

        assertProblem(result, HttpStatus.UNPROCESSABLE_CONTENT, "Consentimento inválido");
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code.name());
        assertThat(result).bodyJson().extractingPath("$.detail").isEqualTo("O motivo da recusa.");
    }

    @Test
    @DisplayName("G1: devolve o consentimento com status 200")
    void returnsTheConsent() {
        given(consentService.find(FINANCE_HUB, URN)).willReturn(ConsentResponse.from(consent()));

        MvcTestResult result = get(URN);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.data.consentId").isEqualTo(URN);
        assertThat(result).bodyText().doesNotContain(ANA_CPF);
    }

    // De outro client ou inexistente (G2) e malformada (G3): para a receptora, é tudo igual.
    @ParameterizedTest
    @ValueSource(strings = {URN, "abc"})
    @DisplayName("G2 e G3: responde 404 em ProblemDetail quando o consentimento não é encontrado")
    void returnsNotFound(String consentId) {
        given(consentService.find(FINANCE_HUB, consentId)).willThrow(new ConsentNotFoundException(consentId));

        assertProblem(get(consentId), HttpStatus.NOT_FOUND, "Consentimento não encontrado");
    }

    @Test
    @DisplayName("G4: mostra quem rejeitou e o motivo de um consentimento expirado")
    void showsTheRejectionOfAnExpiredConsent() {
        Consent expired = consent();
        expired.expireIfNeeded(CREATED_AT.plus(Duration.ofMinutes(61)));
        given(consentService.find(FINANCE_HUB, URN)).willReturn(ConsentResponse.from(expired));

        MvcTestResult result = get(URN);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("REJECTED");
        assertThat(result).bodyJson().extractingPath("$.data.rejection.rejectedBy").isEqualTo("ASPSP");
        assertThat(result).bodyJson().extractingPath("$.data.rejection.reason.code").isEqualTo("CONSENT_EXPIRED");
    }

    @Test
    @DisplayName("Responde 409 quando outra requisição mudou o consentimento ao mesmo tempo")
    void returnsConflictOnAConcurrentUpdate() {
        given(consentService.find(FINANCE_HUB, URN)).willThrow(new OptimisticLockingFailureException("versão antiga"));

        assertProblem(get(URN), HttpStatus.CONFLICT, "Consentimento alterado ao mesmo tempo");
    }

    @Test
    @DisplayName("D1: revoga com 204, sem corpo, em nome do client do token")
    void revokesTheConsent() {
        MvcTestResult result = delete(URN);

        assertThat(result).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(result).body().isEmpty();
        then(consentService).should().revoke(FINANCE_HUB, URN);
    }

    @Test
    @DisplayName("D3: responde 422 com o código oficial quando o consentimento já está rejeitado")
    void returnsUnprocessableContentWhenAlreadyRejected() {
        willThrow(new InvalidConsentStatusException(ConsentStatus.REJECTED))
                .given(consentService).revoke(FINANCE_HUB, URN);

        MvcTestResult result = delete(URN);

        assertProblem(result, HttpStatus.UNPROCESSABLE_CONTENT, "Consentimento já rejeitado");
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("CONSENTIMENTO_EM_STATUS_REJEITADO");
    }

    // De outro client, inexistente ou malformada: igual ao GET.
    @ParameterizedTest
    @ValueSource(strings = {URN, "abc"})
    @DisplayName("D4: responde 404 ao revogar um consentimento que não é encontrado")
    void returnsNotFoundWhenRevoking(String consentId) {
        willThrow(new ConsentNotFoundException(consentId)).given(consentService).revoke(FINANCE_HUB, consentId);

        assertProblem(delete(consentId), HttpStatus.NOT_FOUND, "Consentimento não encontrado");
    }

    private MvcTestResult post(String body) {
        return mvc.post().uri(CONSENTS_URL).with(token(FINANCE_HUB, "consents"))
                .contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private MvcTestResult get(String consentId) {
        return mvc.get().uri(CONSENT_URL, consentId).with(token(FINANCE_HUB, "consents")).exchange();
    }

    private MvcTestResult delete(String consentId) {
        return mvc.delete().uri(CONSENT_URL, consentId).with(token(FINANCE_HUB, "consents")).exchange();
    }

    private static void assertProblem(MvcTestResult result, HttpStatus status, String title) {
        assertThat(result).hasStatus(status).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().extractingPath("$.title").isEqualTo(title);
    }

    private static JwtRequestPostProcessor token(String subject, String scope) {
        return jwt().jwt(token -> token.subject(subject).audience(List.of(FINANCE_HUB)))
                .authorities(new SimpleGrantedAuthority("SCOPE_" + scope));
    }

    private static Consent consent() {
        Consent consent = new Consent(FINANCE_HUB, ANA_CPF,
                Set.of(ConsentPermission.ACCOUNTS_READ, ConsentPermission.ACCOUNTS_BALANCES_READ),
                Instant.parse("2027-06-22T14:00:00Z"), CREATED_AT);
        // Quem gera o id é o Hibernate, que não existe neste teste.
        ReflectionTestUtils.setField(consent, "id", UUID.fromString("7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33"));
        return consent;
    }
}
