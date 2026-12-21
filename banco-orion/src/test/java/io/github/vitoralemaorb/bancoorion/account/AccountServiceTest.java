package io.github.vitoralemaorb.bancoorion.account;

import io.github.vitoralemaorb.bancoorion.customer.Customer;
import io.github.vitoralemaorb.bancoorion.transaction.AccountTransactionRepository;
import io.github.vitoralemaorb.bancoorion.transaction.InvalidPeriodException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
public class AccountServiceTest {

    private static final UUID ACCOUNT_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final String ANA_CPF = "52998224725";

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private AccountTransactionRepository transactionRepository;

    @InjectMocks
    private AccountService accountService;

    private final Account account = new Account(
            new Customer("52998224725", "Ana Souza", "ana.souza@email.com"),
            "0001", "10001-1", AccountType.CHECKING, "BRL");

    @Test
    @DisplayName("Recusa o extrato quando o início do período é depois do fim, sem consultar o banco")
    void rejectsInvertedPeriod() {
        assertThatThrownBy(() -> accountService.findTransactions(ACCOUNT_ID, ANA_CPF,
                LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 1),
                PageRequest.of(0, 20)))
                .isInstanceOf(InvalidPeriodException.class);

        verifyNoInteractions(accountRepository, transactionRepository);
    }

    @Test
    @DisplayName("Converte o período do extrato para instantes no horário de Brasília")
    void convertsThePeriodToBrasiliaTime() {
        given(accountRepository.findByIdAndCustomerCpf(ACCOUNT_ID, ANA_CPF)).willReturn(Optional.of(account));
        given(transactionRepository.findByAccountIdAndBookedAtBetween(any(), any(), any(), any()))
                .willReturn(Page.empty());

        accountService.findTransactions(ACCOUNT_ID, ANA_CPF,
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30),
                PageRequest.of(0, 20));

        verify(transactionRepository).findByAccountIdAndBookedAtBetween(
                any(),
                eq(Instant.parse("2026-11-01T03:00:00Z")),
                eq(Instant.parse("2026-12-01T02:59:59.999999999Z")),
                any());
    }

    @Test
    @DisplayName("Lança AccountNotFoundException quando a conta não existe ou não é da cliente")
    void throwsWhenTheAccountDoesNotExist() {
        given(accountRepository.findByIdAndCustomerCpf(ACCOUNT_ID, ANA_CPF)).willReturn(Optional.empty());
        assertThatThrownBy(() -> accountService.findBalance(ACCOUNT_ID, ANA_CPF))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    @DisplayName("Devolve o saldo e a moeda da conta")
    void returnsTheBalance() {
        given(accountRepository.findByIdAndCustomerCpf(ACCOUNT_ID, ANA_CPF)).willReturn(Optional.of(account));

        BalanceResponse balance = accountService.findBalance(ACCOUNT_ID, ANA_CPF);

        assertThat(balance.availableAmount()).isEqualByComparingTo("0.00");
        assertThat(balance.currency()).isEqualTo("BRL");
    }

}
