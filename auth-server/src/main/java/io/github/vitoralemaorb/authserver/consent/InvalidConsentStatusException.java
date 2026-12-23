package io.github.vitoralemaorb.authserver.consent;

public class InvalidConsentStatusException extends RuntimeException {
    public InvalidConsentStatusException(ConsentStatus currentStatus) {
        super("O consentimento está " + currentStatus + " e não aceita esta operação");
    }
}
