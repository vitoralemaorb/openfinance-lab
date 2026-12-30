package io.github.vitoralemaorb.authserver.consent;

import io.github.vitoralemaorb.authserver.user.AppUser;
import io.github.vitoralemaorb.authserver.user.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import static io.github.vitoralemaorb.authserver.consent.ConsentPermission.ACCOUNTS_BALANCES_READ;
import static io.github.vitoralemaorb.authserver.consent.ConsentPermission.ACCOUNTS_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

@WebMvcTest(ConsentPageController.class)
class ConsentPageControllerTest {

    private static final String ANA_CPF = "52998224725";
    private static final String BRUNO_CPF = "11144477735";
    private static final String URN = "urn:openfinance-lab:7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33";
    private static final String SCOPE = "openid accounts balances consent:" + URN;

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private ConsentService consentService;

    @MockitoBean
    private AppUserRepository appUserRepository;

    @MockitoBean
    private RegisteredClientRepository registeredClientRepository;

    @BeforeEach
    void setUp() {
        given(appUserRepository.findByUsername("ana")).willReturn(Optional.of(new AppUser("ana", "hash", ANA_CPF)));
        given(registeredClientRepository.findByClientId("finance-hub")).willReturn(RegisteredClient.withId("1")
                .clientId("finance-hub")
                .clientName("Finance Hub")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://127.0.0.1:8090/authorized")
                .build());
    }

    @Test
    @DisplayName("T1: mostra o client, as permissões em português, a expiração e o CPF mascarado, sem caixas")
    void showsTheConsent() {
        givenConsentOf(ANA_CPF);

        MvcTestResult page = open(SCOPE);

        assertThat(page).hasStatusOk().bodyText()
                .contains("Finance Hub", "Dados das contas", "Saldos", "529.***.***-25")
                // 23:59 em UTC são 20:59 em Brasília.
                .contains("30/06/2027 às 20:59")
                .contains("Autorizar</button>", "Recusar</button>")
                .contains("name=\"state\" value=\"state-do-servidor\"", "value=\"consent:" + URN + "\"")
                .doesNotContain("Transações", ANA_CPF, "checkbox");
    }

    @Test
    @DisplayName("T4: com o CPF de outra pessoa, mostra o erro sem os botões e sem os dados dela")
    void showsAnErrorForTheConsentOfAnotherCustomer() {
        givenConsentOf(BRUNO_CPF);

        assertThat(open(SCOPE)).hasStatus(HttpStatus.FORBIDDEN).bodyText()
                .contains("Este consentimento foi pedido para outro CPF")
                .doesNotContain("<button", "<form", "111.***", "Dados das contas");
    }

    @Test
    @DisplayName("Um consentimento que não aguarda mais a cliente mostra o erro sem os botões")
    void showsAnErrorForAnUnavailableConsent() {
        given(consentService.findAwaiting("finance-hub", URN)).willReturn(Optional.empty());

        assertUnavailable(open(SCOPE));
    }

    @Test
    @DisplayName("Uma URL sem o consentimento ou sem parâmetro nenhum mostra a página de erro, e não JSON")
    void showsAnErrorForAnIncompleteUrl() {
        assertUnavailable(open("openid accounts"));
        assertUnavailable(mvc.get().uri("/oauth2/consent").with(user("ana")).accept(MediaType.TEXT_HTML).exchange());
    }

    // Sem o tratamento da tela, a cliente veria o ProblemDetail do GlobalExceptionHandler.
    @Test
    @DisplayName("Um erro inesperado mostra a página de erro, e não o JSON da API")
    void showsAnErrorPageForAnUnexpectedFailure() {
        given(consentService.findAwaiting("finance-hub", URN))
                .willThrow(new InvalidConsentStatusException(ConsentStatus.AUTHORISED));

        assertThat(open(SCOPE)).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                .hasContentTypeCompatibleWith(MediaType.TEXT_HTML)
                .bodyText().contains("Algo deu errado")
                .doesNotContain("CONSENTIMENTO_EM_STATUS_REJEITADO", "<button");
    }

    private void givenConsentOf(String cpf) {
        given(consentService.findAwaiting("finance-hub", URN)).willReturn(Optional.of(new AwaitingConsent(
                Set.of(ACCOUNTS_READ, ACCOUNTS_BALANCES_READ), Instant.parse("2027-06-30T23:59:59Z"), cpf)));
    }

    private static void assertUnavailable(MvcTestResult page) {
        assertThat(page).hasStatus(HttpStatus.NOT_FOUND)
                .hasContentTypeCompatibleWith(MediaType.TEXT_HTML)
                .bodyText().contains("Este pedido não está mais disponível").doesNotContain("<button");
    }

    private MvcTestResult open(String scope) {
        return mvc.get().uri("/oauth2/consent").with(user("ana"))
                .accept(MediaType.TEXT_HTML)
                .param("client_id", "finance-hub")
                .param("scope", scope)
                .param("state", "state-do-servidor")
                .exchange();
    }
}
