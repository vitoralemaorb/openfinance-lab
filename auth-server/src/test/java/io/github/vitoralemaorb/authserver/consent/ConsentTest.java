package io.github.vitoralemaorb.authserver.consent;

import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class ConsentTest {

    private static final String ANA_CPF = "52998224725";
    private static final Instant CREATED_AT = Instant.parse("2026-12-22T14:00:00Z");
    private static final Instant EXPIRATION = Instant.parse("2027-06-22T14:00:00Z");
    private static final Instant LATER = CREATED_AT.plus(Duration.ofMinutes(5));

    // Uma linha do histórico como tupla: de, para, quem, motivo e quando.
    private static final Function<ConsentStatusChange, Tuple> HISTORY_LINE = change -> tuple(
            change.getFromStatus(), change.getToStatus(), change.getChangedBy(),
            change.getRejectionReason(), change.getChangedAt());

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

        assertRejected(consent, ConsentStatus.AWAITING_AUTHORISATION,
                ConsentActor.ASPSP, RejectionReason.INTERNAL_SECURITY_REASON, LATER);
    }

    @Test
    @DisplayName("Revogar antes da autorização registra CUSTOMER_MANUALLY_REJECTED")
    void revokesAnAwaitingConsent() {
        Consent consent = awaitingConsent();

        consent.revoke(LATER);

        assertRejected(consent, ConsentStatus.AWAITING_AUTHORISATION,
                ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED, LATER);
    }

    @Test
    @DisplayName("Revogar um consentimento autorizado registra CUSTOMER_MANUALLY_REVOKED")
    void revokesAnAuthorisedConsent() {
        Consent consent = authorisedConsent();
        Instant revokedAt = LATER.plusSeconds(60);

        consent.revoke(revokedAt);

        assertRejected(consent, ConsentStatus.AUTHORISED,
                ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REVOKED, revokedAt);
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
        assertRejected(consent, ConsentStatus.AWAITING_AUTHORISATION,
                ConsentActor.ASPSP, RejectionReason.CONSENT_EXPIRED, tooLate);
    }

    @Test
    @DisplayName("Não recusa um consentimento vencido: o motivo é o da expiração")
    void doesNotRejectAnExpiredConsent() {
        Consent consent = awaitingConsent();
        Instant tooLate = CREATED_AT.plus(Duration.ofMinutes(60)).plusSeconds(1);

        assertThatThrownBy(() -> consent.reject(
                ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED, tooLate))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertRejected(consent, ConsentStatus.AWAITING_AUTHORISATION,
                ConsentActor.ASPSP, RejectionReason.CONSENT_EXPIRED, tooLate);
    }

    @Test
    @DisplayName("Não revoga um consentimento vencido: o motivo é o da expiração")
    void doesNotRevokeAnExpiredConsent() {
        Consent consent = authorisedConsent();
        Instant tooLate = EXPIRATION.plusSeconds(1);

        assertThatThrownBy(() -> consent.revoke(tooLate))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertRejected(consent, ConsentStatus.AUTHORISED,
                ConsentActor.ASPSP, RejectionReason.CONSENT_MAX_DATE_REACHED, tooLate);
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

        assertRejected(consent, ConsentStatus.AUTHORISED,
                ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REVOKED, LATER);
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

        assertRejected(consent, ConsentStatus.AWAITING_AUTHORISATION,
                ConsentActor.ASPSP, RejectionReason.CONSENT_EXPIRED, readAt);
    }

    @Test
    @DisplayName("Expira antes dos 60 minutos se a data de expiração passar primeiro")
    void expiresWhenTheExpirationDatePassesBeforeSixtyMinutes() {
        Consent consent = consentExpiringAt(CREATED_AT.plus(Duration.ofMinutes(10)));
        Instant readAt = CREATED_AT.plus(Duration.ofMinutes(20));

        consent.expireIfNeeded(readAt);

        assertRejected(consent, ConsentStatus.AWAITING_AUTHORISATION,
                ConsentActor.ASPSP, RejectionReason.CONSENT_EXPIRED, readAt);
    }

    @Test
    @DisplayName("Um consentimento autorizado expira depois da data de expiração")
    void expiresAnAuthorisedConsentAfterTheExpirationDate() {
        Consent consent = authorisedConsent();
        Instant readAt = EXPIRATION.plusSeconds(1);

        consent.expireIfNeeded(readAt);

        assertRejected(consent, ConsentStatus.AUTHORISED,
                ConsentActor.ASPSP, RejectionReason.CONSENT_MAX_DATE_REACHED, readAt);
    }

    @Test
    @DisplayName("Conferir a expiração de um REJECTED não lança erro nem muda nada")
    void expireIfNeededDoesNotChangeARejectedConsent() {
        Consent consent = authorisedConsent();
        consent.revoke(LATER);

        consent.expireIfNeeded(EXPIRATION.plusSeconds(1));

        assertRejected(consent, ConsentStatus.AUTHORISED,
                ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REVOKED, LATER);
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

    @Test
    @DisplayName("A criação abre o histórico, em nome da receptora")
    void creationOpensTheHistory() {
        assertThat(awaitingConsent().getHistory())
                .extracting(HISTORY_LINE)
                .containsExactly(
                        tuple(null, ConsentStatus.AWAITING_AUTHORISATION, ConsentActor.TPP, null, CREATED_AT));
    }

    @Test
    @DisplayName("O histórico guarda o ciclo completo, em ordem")
    void recordsTheFullCycle() {
        Consent consent = authorisedConsent();
        Instant revokedAt = LATER.plusSeconds(60);

        consent.revoke(revokedAt);

        assertThat(consent.getHistory())
                .extracting(HISTORY_LINE)
                .containsExactly(
                        tuple(null, ConsentStatus.AWAITING_AUTHORISATION, ConsentActor.TPP, null, CREATED_AT),
                        tuple(ConsentStatus.AWAITING_AUTHORISATION, ConsentStatus.AUTHORISED,
                                ConsentActor.USER, null, LATER),
                        tuple(ConsentStatus.AUTHORISED, ConsentStatus.REJECTED,
                                ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REVOKED, revokedAt));
    }

    @Test
    @DisplayName("A recusa da cliente vai direto de AWAITING_AUTHORISATION para REJECTED")
    void recordsTheCustomerRefusal() {
        Consent consent = awaitingConsent();

        consent.reject(ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED, LATER);

        assertThat(consent.getHistory()).hasSize(2);
        assertRejected(consent, ConsentStatus.AWAITING_AUTHORISATION,
                ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED, LATER);
    }

    @Test
    @DisplayName("Uma transição recusada não acrescenta linha ao histórico")
    void refusedTransitionsAddNoLine() {
        Consent authorised = authorisedConsent();
        Consent rejected = authorisedConsent();
        rejected.revoke(LATER);

        assertThatThrownBy(() -> authorised.authorise(LATER))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertThatThrownBy(() -> authorised.reject(
                ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED, LATER))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertThatThrownBy(() -> rejected.authorise(LATER))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertThatThrownBy(() -> rejected.reject(
                ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED, LATER))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertThatThrownBy(() -> rejected.revoke(LATER))
                .isInstanceOf(InvalidConsentStatusException.class);

        assertThat(authorised.getHistory()).hasSize(2);
        assertThat(rejected.getHistory()).hasSize(3);
    }

    @Test
    @DisplayName("Autorizar um consentimento vencido registra só a expiração")
    void authorisingAnExpiredConsentRecordsOnlyTheExpiration() {
        Consent consent = awaitingConsent();
        Instant tooLate = CREATED_AT.plus(Duration.ofMinutes(60)).plusSeconds(1);

        assertThatThrownBy(() -> consent.authorise(tooLate))
                .isInstanceOf(InvalidConsentStatusException.class);

        assertThat(consent.getHistory()).hasSize(2);
        assertRejected(consent, ConsentStatus.AWAITING_AUTHORISATION,
                ConsentActor.ASPSP, RejectionReason.CONSENT_EXPIRED, tooLate);
    }

    @Test
    @DisplayName("Conferir a expiração sem nada vencido não acrescenta linha")
    void checkingTheExpirationAddsNoLineWhenNothingExpires() {
        Consent awaiting = awaitingConsent();
        Consent authorised = authorisedConsent();
        Consent rejected = authorisedConsent();
        rejected.revoke(LATER);

        awaiting.expireIfNeeded(LATER);
        authorised.expireIfNeeded(LATER);
        rejected.expireIfNeeded(EXPIRATION.plusSeconds(1));

        assertThat(awaiting.getHistory()).hasSize(1);
        assertThat(authorised.getHistory()).hasSize(2);
        assertThat(rejected.getHistory()).hasSize(3);
    }

    @Test
    @DisplayName("Ninguém de fora altera o histórico")
    void historyCannotBeChangedFromOutside() {
        List<ConsentStatusChange> history = awaitingConsent().getHistory();

        assertThatThrownBy(history::clear).isInstanceOf(UnsupportedOperationException.class);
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

    // Confere o estado atual e a última linha do histórico: os dois precisam contar a mesma história.
    private void assertRejected(Consent consent, ConsentStatus from,
                                ConsentActor by, RejectionReason reason, Instant at) {
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.REJECTED);
        assertThat(consent.getRejectedBy()).isEqualTo(by);
        assertThat(consent.getRejectionReason()).isEqualTo(reason);
        assertThat(consent.getStatusUpdatedAt()).isEqualTo(at);
        assertThat(HISTORY_LINE.apply(consent.getHistory().getLast()))
                .isEqualTo(tuple(from, ConsentStatus.REJECTED, by, reason, at));
    }
}
