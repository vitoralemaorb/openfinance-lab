package io.github.vitoralemaorb.bancoorion.consent;

/**
 * O token é válido, mas não veio de um consentimento (falta o claim consent_id).
 * Sem o consentimento da cliente, o banco não entrega dados: a resposta é 403.
 */
public class MissingConsentException extends RuntimeException {

    public MissingConsentException() {
        super("O token de acesso não identifica o consentimento: falta o claim consent_id.");
    }
}
