package io.github.vitoralemaorb.authserver.consent;

// Cada permissão sabe o escopo que ela dá no token e o nome que a cliente lê na tela.
public enum ConsentPermission {
    ACCOUNTS_READ("accounts", "Dados das contas"),
    ACCOUNTS_BALANCES_READ("balances", "Saldos"),
    ACCOUNTS_TRANSACTIONS_READ("transactions", "Transações");

    private final String scope;
    private final String description;

    ConsentPermission(String scope, String description) {
        this.scope = scope;
        this.description = description;
    }

    public String getScope() {
        return scope;
    }

    public String getDescription() {
        return description;
    }
}
