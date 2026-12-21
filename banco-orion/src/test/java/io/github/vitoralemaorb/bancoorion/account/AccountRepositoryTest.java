package io.github.vitoralemaorb.bancoorion.account;

import io.github.vitoralemaorb.bancoorion.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class AccountRepositoryTest {

    private static final String ANA_CPF = "52998224725";
    private static final String UNKNOWN_CPF = "00000000000";
    private static final UUID ANA_CHECKING = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID BRUNO_CHECKING = UUID.fromString("20000000-0000-0000-0000-000000000003");

    @Autowired
    private AccountRepository accountRepository;

    @Test
    @DisplayName("Lista as duas contas da Ana pelo CPF")
    void findByCustomerCpfReturnsAllAccountsOfTheCustomer() {
        List<Account> accounts = accountRepository.findByCustomerCpf(ANA_CPF);

        assertThat(accounts)
                .hasSize(2)
                .extracting(Account::getType)
                .containsExactlyInAnyOrder(AccountType.CHECKING, AccountType.SAVINGS);
    }

    @Test
    @DisplayName("Devolve uma lista vazia para um CPF sem contas")
    void findByCustomerCpfReturnsEmptyListForUnknownCpf() {
        assertThat(accountRepository.findByCustomerCpf(UNKNOWN_CPF)).isEmpty();
    }

    @Test
    @DisplayName("Encontra a conta quando ela é da cliente do CPF")
    void findByIdAndCustomerCpfFindsTheCustomersOwnAccount() {
        assertThat(accountRepository.findByIdAndCustomerCpf(ANA_CHECKING, ANA_CPF)).isPresent();
    }

    @Test
    @DisplayName("Não encontra a conta de outra cliente (BOLA)")
    void findByIdAndCustomerCpfDoesNotFindAnotherCustomersAccount() {
        assertThat(accountRepository.findByIdAndCustomerCpf(BRUNO_CHECKING, ANA_CPF)).isEmpty();
    }
}
