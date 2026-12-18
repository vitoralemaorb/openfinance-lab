package io.github.vitoralemaorb.bancoorion.account;

import io.github.vitoralemaorb.bancoorion.config.SecurityConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@WebMvcTest(AccountController.class)
@Import(SecurityConfig.class)
class AccountControllerTest {

    private static final UUID ANA_CHECKING = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final String ACCOUNT_URL = "/open-banking/accounts/v1/accounts/{accountId}";

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private AccountService accountService;

    @Test
    @DisplayName("Devolve os dados da conta com status 200")
    void returnsTheAccount() {
        given(accountService.findById(ANA_CHECKING))
                .willReturn(new AccountResponse(ANA_CHECKING, "0001", "10001-1", AccountType.CHECKING, "BRL"));

        assertThat(mvc.get().uri(ACCOUNT_URL, ANA_CHECKING).with(jwt()))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.number").isEqualTo("10001-1");
    }

    @Test
    @DisplayName("Responde 404 em ProblemDetail quando a conta não existe")
    void returnsNotFoundWhenTheAccountDoesNotExist() {
        given(accountService.findById(ANA_CHECKING))
                .willThrow(new AccountNotFoundException(ANA_CHECKING));

        assertThat(mvc.get().uri(ACCOUNT_URL, ANA_CHECKING).with(jwt()))
                .hasStatus(HttpStatus.NOT_FOUND)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.title").isEqualTo("Conta não encontrada");
    }

    @Test
    @DisplayName("Responde 400 em ProblemDetail quando o id não é um UUID")
    void returnsBadRequestWhenTheIdIsNotAUuid() {
        assertThat(mvc.get().uri(ACCOUNT_URL, "abc").with(jwt()))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    @DisplayName("Responde 401 quando a requisição não traz token")
    void returnsUnauthorizedWithoutAToken() {
        assertThat(mvc.get().uri(ACCOUNT_URL, ANA_CHECKING))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }
}
