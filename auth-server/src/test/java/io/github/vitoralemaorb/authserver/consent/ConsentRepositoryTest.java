package io.github.vitoralemaorb.authserver.consent;

import io.github.vitoralemaorb.authserver.TestcontainersConfiguration;
import org.hibernate.query.NativeQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ConsentRepositoryTest {

    private static final String ANA_CPF = "52998224725";
    private static final Instant CREATED_AT = Instant.parse("2026-12-22T14:00:00Z");
    private static final Instant EXPIRATION = Instant.parse("2027-06-22T14:00:00Z");
    private static final Instant LATER = CREATED_AT.plus(Duration.ofMinutes(5));

    @Autowired
    private ConsentRepository consentRepository;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    @DisplayName("Grava e lê o consentimento com as permissões")
    void savesAndLoadsTheConsentWithItsPermissions() {
        UUID id = consentRepository.saveAndFlush(newConsent(ANA_CPF)).getId();
        entityManager.clear(); // força a leitura no banco, e não na memória do Hibernate

        Consent loaded = consentRepository.findById(id).orElseThrow();

        assertThat(loaded.getStatus()).isEqualTo(ConsentStatus.AWAITING_AUTHORISATION);
        assertThat(loaded.getCreatedAt()).isEqualTo(CREATED_AT);
        assertThat(loaded.getPermissions()).containsExactlyInAnyOrder(
                ConsentPermission.ACCOUNTS_READ, ConsentPermission.ACCOUNTS_BALANCES_READ);
    }

    @Test
    @DisplayName("Recusa a segunda de duas gravações concorrentes")
    void rejectsTheSecondOfTwoConcurrentUpdates() {
        UUID id = consentRepository.saveAndFlush(newConsent(ANA_CPF)).getId();
        entityManager.clear();

        Consent revokedCopy = consentRepository.findById(id).orElseThrow();
        revokedCopy.revoke(LATER); // antes do detach: o histórico LAZY precisa da sessão aberta
        entityManager.detach(revokedCopy); // solta a cópia, como se fosse de outra requisição
        Consent authorisedCopy = consentRepository.findById(id).orElseThrow();

        authorisedCopy.authorise(LATER);
        consentRepository.flush(); // já é gerenciado: o Hibernate percebe a mudança sem o save

        assertThatThrownBy(() -> consentRepository.saveAndFlush(revokedCopy))
                .isInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    @DisplayName("O banco recusa um CPF que não tem 11 dígitos")
    void rejectsAnInvalidCpf() {
        assertThatThrownBy(() -> consentRepository.saveAndFlush(newConsent("123")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_consent_cpf_digits");
    }

    @Test
    @DisplayName("O banco recusa um status que não existe")
    void rejectsAnUnknownStatus() {
        UUID id = consentRepository.saveAndFlush(newConsent(ANA_CPF)).getId();

        assertThatThrownBy(() -> forceStatus(id, "CONSUMED"))
                .hasMessageContaining("ck_consent_status");
    }

    @Test
    @DisplayName("O banco recusa um REJECTED sem autor e sem motivo")
    void rejectsARejectedStatusWithoutReason() {
        UUID id = consentRepository.saveAndFlush(newConsent(ANA_CPF)).getId();

        assertThatThrownBy(() -> forceStatus(id, "REJECTED"))
                .hasMessageContaining("ck_consent_rejection");
    }

    @Test
    @DisplayName("Grava cada mudança de status junto com o consentimento")
    void savesEachStatusChangeWithTheConsent() {
        Instant revokedAt = LATER.plusSeconds(60);
        UUID id = consentRepository.saveAndFlush(newConsent(ANA_CPF)).getId();
        entityManager.clear();

        // Relê a cada passo, como fariam três requisições diferentes.
        consentRepository.findById(id).orElseThrow().authorise(LATER);
        flushAndClear();
        consentRepository.findById(id).orElseThrow().revoke(revokedAt);
        flushAndClear();

        assertThat(consentRepository.findById(id).orElseThrow().getHistory())
                .extracting(ConsentStatusChange::getFromStatus, ConsentStatusChange::getToStatus,
                        ConsentStatusChange::getChangedBy, ConsentStatusChange::getRejectionReason,
                        ConsentStatusChange::getChangedAt)
                .containsExactly(
                        tuple(null, ConsentStatus.AWAITING_AUTHORISATION, ConsentActor.TPP, null, CREATED_AT),
                        tuple(ConsentStatus.AWAITING_AUTHORISATION, ConsentStatus.AUTHORISED,
                                ConsentActor.USER, null, LATER),
                        tuple(ConsentStatus.AUTHORISED, ConsentStatus.REJECTED,
                                ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REVOKED, revokedAt));
    }

    @Test
    @DisplayName("Lê o histórico pela data da mudança, e não pela ordem de gravação")
    void loadsTheHistoryOrderedByChangeDate() {
        UUID id = consentRepository.saveAndFlush(newConsent(ANA_CPF)).getId();
        insertHistoryLine(id, "AUTHORISED", "REJECTED", "USER", "CUSTOMER_MANUALLY_REVOKED", LATER.plusSeconds(60));
        insertHistoryLine(id, "AWAITING_AUTHORISATION", "AUTHORISED", "USER", null, LATER);
        entityManager.clear();

        assertThat(consentRepository.findById(id).orElseThrow().getHistory())
                .extracting(ConsentStatusChange::getToStatus)
                .containsExactly(ConsentStatus.AWAITING_AUTHORISATION, ConsentStatus.AUTHORISED,
                        ConsentStatus.REJECTED);
    }

    // Cada linha quebra uma única regra. Campo vazio vira null.
    @ParameterizedTest
    @CsvSource({
            "CONSUMED, AUTHORISED, USER, , ck_consent_status_history_from_status",
            "AWAITING_AUTHORISATION, CONSUMED, USER, , ck_consent_status_history_to_status",
            "AWAITING_AUTHORISATION, AUTHORISED, BANK, , ck_consent_status_history_changed_by",
            ", AUTHORISED, USER, , ck_consent_status_history_creation",
            "AUTHORISED, AWAITING_AUTHORISATION, USER, , ck_consent_status_history_creation",
            "AWAITING_AUTHORISATION, AUTHORISED, USER, CONSENT_EXPIRED, ck_consent_status_history_rejection",
            "AUTHORISED, REJECTED, USER, , ck_consent_status_history_rejection"
    })
    @DisplayName("O banco recusa uma linha incoerente no histórico")
    void rejectsAnInconsistentHistoryLine(String from, String to, String changedBy, String reason,
                                          String constraint) {
        UUID id = consentRepository.saveAndFlush(newConsent(ANA_CPF)).getId();

        assertThatThrownBy(() -> insertHistoryLine(id, from, to, changedBy, reason, LATER))
                .hasMessageContaining(constraint);
    }

    private Consent newConsent(String cpf) {
        return new Consent("finance-hub", cpf,
                Set.of(ConsentPermission.ACCOUNTS_READ, ConsentPermission.ACCOUNTS_BALANCES_READ),
                EXPIRATION, CREATED_AT);
    }

    // SQL direto porque a entidade não deixa montar um estado inválido.
    private void forceStatus(UUID id, String status) {
        entityManager.getEntityManager()
                .createNativeQuery("UPDATE consent SET status = :status WHERE id = :id")
                .setParameter("status", status)
                .setParameter("id", id)
                .executeUpdate();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    // SQL direto porque o Consent só cria linhas coerentes. O tipo é informado por causa dos nulls.
    private void insertHistoryLine(UUID consentId, String from, String to, String changedBy,
                                   String reason, Instant changedAt) {
        entityManager.getEntityManager()
                .createNativeQuery("""
                        INSERT INTO consent_status_history
                            (id, consent_id, from_status, to_status, changed_by, rejection_reason, changed_at)
                        VALUES (:id, :consentId, :from, :to, :changedBy, :reason, :changedAt)
                        """)
                .unwrap(NativeQuery.class)
                .setParameter("id", UUID.randomUUID())
                .setParameter("consentId", consentId)
                .setParameter("from", from, String.class)
                .setParameter("to", to)
                .setParameter("changedBy", changedBy)
                .setParameter("reason", reason, String.class)
                .setParameter("changedAt", changedAt)
                .executeUpdate();
    }
}
