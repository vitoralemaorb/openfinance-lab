package io.github.vitoralemaorb.authserver.consent;

// Cada permissão sabe o escopo que ela dá no token.
public enum ConsentPermission {
    ACCOUNTS_READ("accounts"),
    ACCOUNTS_BALANCES_READ("balances"),
    ACCOUNTS_TRANSACTIONS_READ("transactions");

    private final String scope;

    ConsentPermission(String scope) {
        this.scope = scope;
    }

    public String getScope() {
        return scope;
    }
}
