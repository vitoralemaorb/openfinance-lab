package io.github.vitoralemaorb.bancoorion.transaction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransactionResponse(
        UUID transactionId,
        TransactionType creditDebitType,
        BigDecimal amount,
        String currency,
        TransactionCategory category,
        String description,
        Instant transactionDateTime
) {
    public static TransactionResponse from(AccountTransaction transaction) {
        return new TransactionResponse(
                transaction.getId(),
                transaction.getType(),
                transaction.getAmount(),
                transaction.getAccount().getCurrency(),
                transaction.getCategory(),
                transaction.getDescription(),
                transaction.getBookedAt()
        );
    }
}
