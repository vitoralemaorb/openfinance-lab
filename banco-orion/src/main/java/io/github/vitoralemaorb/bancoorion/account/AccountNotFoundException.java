package io.github.vitoralemaorb.bancoorion.account;

import java.util.UUID;

public class AccountNotFoundException extends RuntimeException {

    public AccountNotFoundException(UUID accountId) {
        super("Conta não encontrada: " + accountId);
    }
}
