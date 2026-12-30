package io.github.vitoralemaorb.authserver.consent;

import java.time.Instant;
import java.util.Set;

/** O que a tela precisa saber de um consentimento que aguarda a cliente. Não sai pela API: tem o CPF. */
public record AwaitingConsent(Set<ConsentPermission> permissions, Instant expirationDateTime, String cpf) {

    static AwaitingConsent from(Consent consent) {
        return new AwaitingConsent(consent.getPermissions(), consent.getExpirationDateTime(), consent.getCpf());
    }
}
