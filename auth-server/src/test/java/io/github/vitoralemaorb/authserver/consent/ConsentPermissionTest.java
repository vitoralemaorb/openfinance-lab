package io.github.vitoralemaorb.authserver.consent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ConsentPermissionTest {

    @Test
    @DisplayName("Cada permissão dá o seu escopo no token")
    void mapsEachPermissionToItsScope() {
        assertThat(ConsentPermission.ACCOUNTS_READ.getScope()).isEqualTo("accounts");
        assertThat(ConsentPermission.ACCOUNTS_BALANCES_READ.getScope()).isEqualTo("balances");
        assertThat(ConsentPermission.ACCOUNTS_TRANSACTIONS_READ.getScope()).isEqualTo("transactions");
    }
}
