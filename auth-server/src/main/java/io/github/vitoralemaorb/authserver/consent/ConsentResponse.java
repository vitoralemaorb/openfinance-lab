package io.github.vitoralemaorb.authserver.consent;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.TreeSet;

/**
 * O consentimento que a receptora enxerga. O CPF não volta: ela já o tem,
 * e o dado pessoal sai o mínimo possível.
 */
public record ConsentResponse(ConsentData data) {

    public static ConsentResponse from(Consent consent) {
        return new ConsentResponse(new ConsentData(
                ConsentUrn.of(consent.getId()),
                toSeconds(consent.getCreatedAt()),
                consent.getStatus(),
                toSeconds(consent.getStatusUpdatedAt()),
                // TreeSet: as permissões saem sempre na ordem do enum.
                new TreeSet<>(consent.getPermissions()),
                toSeconds(consent.getExpirationDateTime()),
                Rejection.from(consent)
        ));
    }

    // O formato do Open Finance Brasil não tem fração de segundo; o banco guarda a hora completa.
    private static Instant toSeconds(Instant instant) {
        return instant.truncatedTo(ChronoUnit.SECONDS);
    }

    public record ConsentData(
            String consentId,
            Instant creationDateTime,
            ConsentStatus status,
            Instant statusUpdateDateTime,
            Set<ConsentPermission> permissions,
            Instant expirationDateTime,
            // Só aparece no JSON de um consentimento REJECTED.
            @JsonInclude(JsonInclude.Include.NON_NULL) Rejection rejection
    ) {
    }

    public record Rejection(ConsentActor rejectedBy, RejectionReasonResponse reason) {

        private static Rejection from(Consent consent) {
            if (consent.getStatus() != ConsentStatus.REJECTED) {
                return null;
            }
            return new Rejection(consent.getRejectedBy(), RejectionReasonResponse.from(consent.getRejectionReason()));
        }
    }

    public record RejectionReasonResponse(RejectionReason code, String additionalInformation) {

        // Sem default: um motivo novo no enum não compila até ganhar o seu texto aqui.
        private static RejectionReasonResponse from(RejectionReason code) {
            return new RejectionReasonResponse(code, switch (code) {
                case CUSTOMER_MANUALLY_REJECTED -> "A cliente recusou o consentimento.";
                case CUSTOMER_MANUALLY_REVOKED -> "A cliente revogou o consentimento depois de autorizar.";
                case CONSENT_EXPIRED -> "O prazo para a cliente autorizar o consentimento terminou.";
                case CONSENT_MAX_DATE_REACHED -> "O consentimento passou da data de expiração.";
                case INTERNAL_SECURITY_REASON -> "O consentimento foi recusado por uma regra de segurança da instituição.";
            });
        }
    }
}
