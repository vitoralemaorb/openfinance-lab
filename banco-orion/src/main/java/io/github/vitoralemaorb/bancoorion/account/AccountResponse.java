package io.github.vitoralemaorb.bancoorion.account;

import java.util.UUID;

public record AccountResponse(
        UUID accountId,
        String branch,
        String number,
        AccountType type,
        String currency
) {
    public static AccountResponse from(Account account) {
        return new AccountResponse(
                account.getId(),
                account.getBranch(),
                account.getNumber(),
                account.getType(),
                account.getCurrency()
        );
    }
}
