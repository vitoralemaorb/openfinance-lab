package io.github.vitoralemaorb.authserver.consent;

public enum RejectionReason {
    CUSTOMER_MANUALLY_REJECTED,
    CUSTOMER_MANUALLY_REVOKED,
    CONSENT_EXPIRED,
    CONSENT_MAX_DATE_REACHED,
    INTERNAL_SECURITY_REASON
}
