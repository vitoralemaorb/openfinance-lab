package io.github.vitoralemaorb.authserver.consent;

import io.github.vitoralemaorb.authserver.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
        entityManager.detach(revokedCopy); // solta a cópia, como se fosse de outra requisição
        Consent authorisedCopy = consentRepository.findById(id).orElseThrow();

        authorisedCopy.authorise(LATER);
        consentRepository.saveAndFlush(authorisedCopy);
        revokedCopy.revoke(LATER);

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
}
