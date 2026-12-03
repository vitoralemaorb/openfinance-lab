package io.github.vitoralemaorb.bancoorion.transaction;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountTransactionTest {

    private AccountTransaction transactionWithAmount(BigDecimal amount) {
        return new AccountTransaction(null, TransactionType.DEBIT, amount,
                TransactionCategory.GROCERIES, "Compra no mercado", Instant.now());
    }

    @Test
    @DisplayName("Recusa transação sem valor")
    void rejectsNullAmount() {
        assertThatThrownBy(() -> transactionWithAmount(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O valor da transação deve ser maior que zero");
    }

    @Test
    @DisplayName("Recusa transação com valor zero")
    void rejectsZeroAmount() {
        assertThatThrownBy(() -> transactionWithAmount(BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Recusa transação com valor negativo")
    void rejectsNegativeAmount() {
        assertThatThrownBy(() -> transactionWithAmount(new BigDecimal("-10.00")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Aceita transação com valor positivo")
    void acceptsPositiveAmount() {
        AccountTransaction transaction = transactionWithAmount(new BigDecimal("50.00"));
        assertThat(transaction.getAmount()).isEqualByComparingTo("50.00");
    }
}
