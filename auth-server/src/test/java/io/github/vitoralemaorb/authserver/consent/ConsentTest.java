package io.github.vitoralemaorb.authserver.consent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConsentTest {

    private static final String ANA_CPF = "52998224725";
    private static final Instant CREATED_AT = Instant.parse("2026-12-22T14:00:00Z");
    private static final Instant EXPIRATION = Instant.parse("2027-06-22T14:00:00Z");
    private static final Instant LATER = CREATED_AT.plus(Duration.ofMinutes(5));

    @Test
    @DisplayName("Nasce aguardando a autorização, sem rejeição")
    void startsAwaitingAuthorisation() {
        Consent consent = awaitingConsent();

        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AWAITING_AUTHORISATION);
        assertThat(consent.getCreatedAt()).isEqualTo(CREATED_AT);
        assertThat(consent.getStatusUpdatedAt()).isEqualTo(CREATED_AT);
        assertThat(consent.getRejectedBy()).isNull();
        assertThat(consent.getRejectionReason()).isNull();
    }

    @Test
    @DisplayName("Autoriza um consentimento que aguardava")
    void authorisesAnAwaitingConsent() {
        Consent consent = awaitingConsent();

        consent.authorise(LATER);

        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AUTHORISED);
        assertThat(consent.getStatusUpdatedAt()).isEqualTo(LATER);
    }

    @Test
    @DisplayName("Recusar guarda quem recusou e o motivo")
    void rejectsAnAwaitingConsent() {
        Consent consent = awaitingConsent();

        consent.reject(ConsentActor.ASPSP, RejectionReason.INTERNAL_SECURITY_REASON, LATER);

        assertRejected(consent, ConsentActor.ASPSP, RejectionReason.INTERNAL_SECURITY_REASON, LATER);
    }

    @Test
    @DisplayName("Revogar antes da autorização registra CUSTOMER_MANUALLY_REJECTED")
    void revokesAnAwaitingConsent() {
        Consent consent = awaitingConsent();

        consent.revoke(LATER);

        assertRejected(consent, ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED, LATER);
    }

    @Test
    @DisplayName("Revogar um consentimento autorizado registra CUSTOMER_MANUALLY_REVOKED")
    void revokesAnAuthorisedConsent() {
        Consent consent = authorisedConsent();
        Instant revokedAt = LATER.plusSeconds(60);

        consent.revoke(revokedAt);

        assertRejected(consent, ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REVOKED, revokedAt);
    }

    @Test
    @DisplayName("Não autoriza duas vezes")
    void doesNotAuthoriseTwice() {
        Consent consent = authorisedConsent();

        assertThatThrownBy(() -> consent.authorise(LATER.plusSeconds(60)))
                .isInstanceOf(InvalidConsentStatusException.class)
                .hasMessage("O consentimento está AUTHORISED e não aceita esta operação");
        assertThat(consent.getStatusUpdatedAt()).isEqualTo(LATER);
    }

    @Test
    @DisplayName("Não autoriza um consentimento vencido, mesmo sem conferir a expiração antes")
    void doesNotAuthoriseAnExpiredConsent() {
        Consent consent = awaitingConsent();
        Instant tooLate = CREATED_AT.plus(Duration.ofMinutes(60)).plusSeconds(1);

        assertThatThrownBy(() -> consent.authorise(tooLate))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertRejected(consent, ConsentActor.ASPSP, RejectionReason.CONSENT_EXPIRED, tooLate);
    }

    @Test
    @DisplayName("Não recusa um consentimento vencido: o motivo é o da expiração")
    void doesNotRejectAnExpiredConsent() {
        Consent consent = awaitingConsent();
        Instant tooLate = CREATED_AT.plus(Duration.ofMinutes(60)).plusSeconds(1);

        assertThatThrownBy(() -> consent.reject(
                ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED, tooLate))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertRejected(consent, ConsentActor.ASPSP, RejectionReason.CONSENT_EXPIRED, tooLate);
    }

    @Test
    @DisplayName("Não revoga um consentimento vencido: o motivo é o da expiração")
    void doesNotRevokeAnExpiredConsent() {
        Consent consent = authorisedConsent();
        Instant tooLate = EXPIRATION.plusSeconds(1);

        assertThatThrownBy(() -> consent.revoke(tooLate))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertRejected(consent, ConsentActor.ASPSP, RejectionReason.CONSENT_MAX_DATE_REACHED, tooLate);
    }

    @Test
    @DisplayName("Não recusa um consentimento já autorizado")
    void doesNotRejectAnAuthorisedConsent() {
        Consent consent = authorisedConsent();

        assertThatThrownBy(() -> consent.reject(
                ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED, LATER))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AUTHORISED);
    }

    @Test
    @DisplayName("REJECTED é final: nenhuma operação muda o estado nem o motivo original")
    void rejectedIsFinal() {
        Consent consent = authorisedConsent();
        consent.revoke(LATER);
        Instant afterwards = LATER.plusSeconds(60);

        assertThatThrownBy(() -> consent.authorise(afterwards))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertThatThrownBy(() -> consent.reject(
                ConsentActor.ASPSP, RejectionReason.INTERNAL_SECURITY_REASON, afterwards))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertThatThrownBy(() -> consent.revoke(afterwards))
                .isInstanceOf(InvalidConsentStatusException.class);

        assertRejected(consent, ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REVOKED, LATER);
    }

    @Test
    @DisplayName("Aos 60 minutos exatos, ainda aguarda a autorização")
    void keepsAwaitingAtSixtyMinutes() {
        Consent consent = awaitingConsent();

        consent.expireIfNeeded(CREATED_AT.plus(Duration.ofMinutes(60)));

        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AWAITING_AUTHORISATION);
    }

    @Test
    @DisplayName("Depois de 60 minutos sem decisão, expira")
    void expiresAfterSixtyMinutes() {
        Consent consent = awaitingConsent();
        Instant readAt = CREATED_AT.plus(Duration.ofMinutes(60)).plusSeconds(1);

        consent.expireIfNeeded(readAt);

        assertRejected(consent, ConsentActor.ASPSP, RejectionReason.CONSENT_EXPIRED, readAt);
    }

    @Test
    @DisplayName("Expira antes dos 60 minutos se a data de expiração passar primeiro")
    void expiresWhenTheExpirationDatePassesBeforeSixtyMinutes() {
        Consent consent = consentExpiringAt(CREATED_AT.plus(Duration.ofMinutes(10)));
        Instant readAt = CREATED_AT.plus(Duration.ofMinutes(20));

        consent.expireIfNeeded(readAt);

        assertRejected(consent, ConsentActor.ASPSP, RejectionReason.CONSENT_EXPIRED, readAt);
    }

    @Test
    @DisplayName("Um consentimento autorizado expira depois da data de expiração")
    void expiresAnAuthorisedConsentAfterTheExpirationDate() {
        Consent consent = authorisedConsent();
        Instant readAt = EXPIRATION.plusSeconds(1);

        consent.expireIfNeeded(readAt);

        assertRejected(consent, ConsentActor.ASPSP, RejectionReason.CONSENT_MAX_DATE_REACHED, readAt);
    }

    @Test
    @DisplayName("Conferir a expiração de um REJECTED não lança erro nem muda nada")
    void expireIfNeededDoesNotChangeARejectedConsent() {
        Consent consent = authorisedConsent();
        consent.revoke(LATER);

        consent.expireIfNeeded(EXPIRATION.plusSeconds(1));

        assertRejected(consent, ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REVOKED, LATER);
    }

    @Test
    @DisplayName("Só está ativo quando autorizado e dentro da data")
    void isActiveOnlyWhenAuthorisedAndWithinTheDate() {
        Consent rejected = authorisedConsent();
        rejected.revoke(LATER);

        assertThat(awaitingConsent().isActive(LATER)).isFalse();
        assertThat(authorisedConsent().isActive(LATER)).isTrue();
        assertThat(authorisedConsent().isActive(EXPIRATION)).isTrue();
        assertThat(authorisedConsent().isActive(EXPIRATION.plusSeconds(1))).isFalse();
        assertThat(rejected.isActive(LATER)).isFalse();
    }

    @Test
    @DisplayName("Dá os escopos das permissões pedidas, e só eles")
    void grantsTheScopesOfThePermissions() {
        assertThat(awaitingConsent().grantedScopes()).containsExactlyInAnyOrder("accounts", "balances");
    }

    @Test
    @DisplayName("Reconhece o client que o criou e o CPF da cliente")
    void recognisesItsClientAndCpf() {
        Consent consent = awaitingConsent();

        assertThat(consent.belongsTo("finance-hub")).isTrue();
        assertThat(consent.belongsTo("outro-client")).isFalse();
        assertThat(consent.isFor(ANA_CPF)).isTrue();
        assertThat(consent.isFor("00000000000")).isFalse();
    }

    private Consent awaitingConsent() {
        return consentExpiringAt(EXPIRATION);
    }

    private Consent consentExpiringAt(Instant expiration) {
        return new Consent("finance-hub", ANA_CPF,
                Set.of(ConsentPermission.ACCOUNTS_READ, ConsentPermission.ACCOUNTS_BALANCES_READ),
                expiration, CREATED_AT);
    }

    private Consent authorisedConsent() {
        Consent consent = awaitingConsent();
        consent.authorise(LATER);
        return consent;
    }

    private void assertRejected(Consent consent, ConsentActor by, RejectionReason reason, Instant at) {
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.REJECTED);
        assertThat(consent.getRejectedBy()).isEqualTo(by);
        assertThat(consent.getRejectionReason()).isEqualTo(reason);
        assertThat(consent.getStatusUpdatedAt()).isEqualTo(at);
    }
}
