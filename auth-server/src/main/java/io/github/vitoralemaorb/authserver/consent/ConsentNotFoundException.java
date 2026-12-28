package io.github.vitoralemaorb.authserver.consent;

/**
 * A mesma exceção para URN inválida, consentimento inexistente ou de outro client:
 * a receptora não descobre em qual dos casos caiu.
 */
public class ConsentNotFoundException extends RuntimeException {

    public ConsentNotFoundException(String consentId) {
        super("Consentimento não encontrado: " + consentId);
    }
}
