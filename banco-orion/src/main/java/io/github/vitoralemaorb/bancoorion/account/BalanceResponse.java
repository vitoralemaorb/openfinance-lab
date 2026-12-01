package io.github.vitoralemaorb.bancoorion.account;

import java.math.BigDecimal;
import java.util.UUID;

public record BalanceResponse(
        UUID accountId,
        BigDecimal availableAmount,
        String currency
) {
    public static BalanceResponse from (Account account) {
        return new BalanceResponse(
                account.getId(),
                account.getBalance(),
                account.getCurrency()
        );
    }
}
