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

    private static final UUID ANA = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID UNKNOWN_CUSTOMER = UUID.fromString("10000000-0000-0000-0000-000000000999");

    @Autowired
    private AccountRepository accountRepository;

    @Test
    @DisplayName("Lista as duas contas da Ana: corrente e poupança")
    void findByCustomerIdReturnsAllAccountsOfTheCustomer() {
        List<Account> accounts = accountRepository.findByCustomerId(ANA);

        assertThat(accounts)
                .hasSize(2)
                .extracting(Account::getType)
                .containsExactlyInAnyOrder(AccountType.CHECKING, AccountType.SAVINGS);
    }

    @Test
    @DisplayName("Devolve uma lista vazia para um cliente sem contas")
    void findByCustomerIdReturnsEmptyListForUnknownCustomer() {
        List<Account> accounts = accountRepository.findByCustomerId(UNKNOWN_CUSTOMER);
        assertThat(accounts).isEmpty();
    }
}
