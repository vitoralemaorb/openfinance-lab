package io.github.vitoralemaorb.bancoorion.transaction;

import io.github.vitoralemaorb.bancoorion.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.time.Instant;
import java.util.Comparator;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
public class AccountTransactionRepositoryTest {

    private static final UUID ANA_CHECKING = UUID.fromString("20000000-0000-0000-0000-000000000001");

    // 01/11 às 00:00 e 30/11 às 23:59:59 no horário de Brasília (UTC-3)
    private static final Instant NOVEMBER_START = Instant.parse("2026-11-01T03:00:00Z");
    private static final Instant NOVEMBER_END = Instant.parse("2026-12-01T02:59:59.999999999Z");

    @Autowired
    private AccountTransactionRepository transactionRepository;

    @Test
    @DisplayName("Pagina o extrato de novembro da Ana: 19 transações em 4 páginas de 5")
    void paginatesTheTransactionsOfThePeriod() {
        PageRequest firstPage = PageRequest.of(0, 5, Sort.by(Sort.Direction.DESC, "bookedAt"));

        Page<AccountTransaction> page = transactionRepository
                .findByAccountIdAndBookedAtBetween(ANA_CHECKING, NOVEMBER_START, NOVEMBER_END, firstPage);

        assertThat(page.getTotalElements()).isEqualTo(19);
        assertThat(page.getTotalPages()).isEqualTo(4);
        assertThat(page.getContent()).hasSize(5);
    }

    @Test
    @DisplayName("Ordena o extrato da transação mais recente para a mais antiga")
    void ordersFromNewestToOldest() {
        PageRequest allOfNovember = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "bookedAt"));

        Page<AccountTransaction> page = transactionRepository
                .findByAccountIdAndBookedAtBetween(ANA_CHECKING, NOVEMBER_START, NOVEMBER_END, allOfNovember);

        assertThat(page.getContent())
                .extracting(AccountTransaction::getBookedAt)
                .isSortedAccordingTo(Comparator.reverseOrder());
    }

    @Test
    @DisplayName("Traz só as transações dentro do período")
    void returnsOnlyTransactionsWithinThePeriod() {
        PageRequest allOfNovember = PageRequest.of(0, 20);

        Page<AccountTransaction> page = transactionRepository
                .findByAccountIdAndBookedAtBetween(ANA_CHECKING, NOVEMBER_START, NOVEMBER_END, allOfNovember);

        assertThat(page.getContent())
                .allSatisfy(transaction -> assertThat(transaction.getBookedAt())
                        .isBetween(NOVEMBER_START, NOVEMBER_END));
    }
}
