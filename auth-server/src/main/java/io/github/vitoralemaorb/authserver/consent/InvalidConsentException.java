package io.github.vitoralemaorb.authserver.consent;

/** O pedido está completo, mas quebra uma regra de negócio. */
public class InvalidConsentException extends RuntimeException {

    private final ConsentErrorCode code;

    public InvalidConsentException(ConsentErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ConsentErrorCode getCode() {
        return code;
    }
}
