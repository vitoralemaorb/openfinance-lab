package io.github.vitoralemaorb.authserver.consent;

import io.github.vitoralemaorb.authserver.TestcontainersConfiguration;
import io.github.vitoralemaorb.authserver.consent.CreateConsentRequest.CreateConsentData;
import io.github.vitoralemaorb.authserver.consent.CreateConsentRequest.Document;
import io.github.vitoralemaorb.authserver.consent.CreateConsentRequest.LoggedUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * O que o Mockito não enxerga: se o ConsentService grava mesmo no PostgreSQL.
 */
@DataJpaTest
@Import({TestcontainersConfiguration.class, ConsentService.class})
// Desliga a transação do teste: só a do service vale, como na aplicação. Com a do teste por fora,
// um readOnly no service passaria despercebido.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ConsentServicePersistenceTest {

    private static final String FINANCE_HUB = "finance-hub";
    private static final Instant NOW = Instant.parse("2026-12-22T14:00:00Z");
    private static final Instant IN_SIX_MONTHS = Instant.parse("2027-06-22T14:00:00Z");

    @Autowired
    private ConsentService consentService;

    @Autowired
    private ConsentRepository consentRepository;

    @Autowired
    private JdbcTemplate jdbc;

    // Sem a transação do teste, nada é desfeito sozinho.
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM consent_status_history");
        jdbc.update("DELETE FROM consent_permission");
        jdbc.update("DELETE FROM consent");
    }

    @Test
    @DisplayName("C11 e H1: grava o consentimento de um CPF sem usuário e abre o histórico")
    void savesTheConsentOfACpfWithoutAUser() {
        CreateConsentRequest request = new CreateConsentRequest(new CreateConsentData(
                new LoggedUser(new Document("11122233344", "CPF")),
                Set.of(ConsentPermission.ACCOUNTS_READ), IN_SIX_MONTHS));

        String urn = consentService.create(FINANCE_HUB, request).data().consentId();

        UUID id = ConsentUrn.parse(urn).orElseThrow();
        assertThat(consentRow(id)).containsEntry("status", "AWAITING_AUTHORISATION")
                .containsEntry("client_id", FINANCE_HUB);
        assertThat(historyOf(id)).containsExactly("null -> AWAITING_AUTHORISATION (TPP)");
    }

    @Test
    @DisplayName("G4 e H3: a expiração descoberta na leitura fica gravada, com uma linha no histórico")
    void savesTheExpirationFoundWhenReading() {
        UUID id = consentRepository.save(new Consent(FINANCE_HUB, "52998224725",
                Set.of(ConsentPermission.ACCOUNTS_READ), IN_SIX_MONTHS, NOW.minus(Duration.ofMinutes(61)))).getId();

        consentService.find(FINANCE_HUB, ConsentUrn.of(id));
        consentService.find(FINANCE_HUB, ConsentUrn.of(id)); // a segunda leitura não acrescenta nada

        assertThat(consentRow(id)).containsEntry("status", "REJECTED")
                .containsEntry("rejection_reason", "CONSENT_EXPIRED");
        assertThat(historyOf(id)).containsExactly(
                "null -> AWAITING_AUTHORISATION (TPP)",
                "AWAITING_AUTHORISATION -> REJECTED (ASPSP)");
    }

    @Test
    @DisplayName("D1, D3, H2 e H4: grava a revogação, e a segunda tentativa não muda nada")
    void savesTheRevocationOnlyOnce() {
        Consent consent = new Consent(FINANCE_HUB, "52998224725",
                Set.of(ConsentPermission.ACCOUNTS_READ), IN_SIX_MONTHS, NOW.minus(Duration.ofMinutes(10)));
        consent.authorise(NOW.minus(Duration.ofMinutes(5)));
        UUID id = consentRepository.save(consent).getId();
        String urn = ConsentUrn.of(id);

        consentService.revoke(FINANCE_HUB, urn);
        assertThatThrownBy(() -> consentService.revoke(FINANCE_HUB, urn))
                .isInstanceOf(InvalidConsentStatusException.class);

        ConsentResponse.Rejection rejection = consentService.find(FINANCE_HUB, urn).data().rejection();
        assertThat(rejection.rejectedBy()).isEqualTo(ConsentActor.USER);
        assertThat(rejection.reason().code()).isEqualTo(RejectionReason.CUSTOMER_MANUALLY_REVOKED);
        assertThat(historyOf(id)).containsExactly(
                "null -> AWAITING_AUTHORISATION (TPP)",
                "AWAITING_AUTHORISATION -> AUTHORISED (USER)",
                "AUTHORISED -> REJECTED (USER)");
    }

    // Sem o noRollbackFor no service, a exceção desfaria a expiração.
    @Test
    @DisplayName("D6: revogar um consentimento vencido dá erro, mas a expiração fica gravada")
    void savesTheExpirationFoundWhenRevoking() {
        UUID id = consentRepository.save(new Consent(FINANCE_HUB, "52998224725",
                Set.of(ConsentPermission.ACCOUNTS_READ), IN_SIX_MONTHS, NOW.minus(Duration.ofMinutes(61)))).getId();

        assertThatThrownBy(() -> consentService.revoke(FINANCE_HUB, ConsentUrn.of(id)))
                .isInstanceOf(InvalidConsentStatusException.class);

        assertThat(consentRow(id)).containsEntry("status", "REJECTED")
                .containsEntry("rejection_reason", "CONSENT_EXPIRED");
        assertThat(historyOf(id)).containsExactly(
                "null -> AWAITING_AUTHORISATION (TPP)",
                "AWAITING_AUTHORISATION -> REJECTED (ASPSP)");
    }

    @Test
    @DisplayName("T2: grava a autorização da cliente, com a linha do histórico")
    void savesTheAuthorisation() {
        UUID id = saveConsentCreatedAt(NOW);

        consentService.decide(FINANCE_HUB, ConsentUrn.of(id), "52998224725", true);

        assertThat(consentRow(id)).containsEntry("status", "AUTHORISED").containsEntry("rejection_reason", null);
        assertThat(historyOf(id)).contains("AWAITING_AUTHORISATION -> AUTHORISED (USER)").hasSize(2);
    }

    @Test
    @DisplayName("T3: grava a recusa da cliente, com a linha do histórico")
    void savesTheRejection() {
        UUID id = saveConsentCreatedAt(NOW);

        consentService.decide(FINANCE_HUB, ConsentUrn.of(id), "52998224725", false);

        assertThat(consentRow(id)).containsEntry("status", "REJECTED")
                .containsEntry("rejection_reason", "CUSTOMER_MANUALLY_REJECTED");
        assertThat(historyOf(id)).contains("AWAITING_AUTHORISATION -> REJECTED (USER)").hasSize(2);
    }

    @Test
    @DisplayName("T5: grava a recusa da instituição quando o CPF é outro")
    void savesTheRejectionOfAnotherCpf() {
        UUID id = saveConsentCreatedAt(NOW);

        consentService.decide(FINANCE_HUB, ConsentUrn.of(id), "11122233344", true);

        assertThat(consentRow(id)).containsEntry("status", "REJECTED")
                .containsEntry("rejection_reason", "INTERNAL_SECURITY_REASON");
        assertThat(historyOf(id)).contains("AWAITING_AUTHORISATION -> REJECTED (ASPSP)").hasSize(2);
    }

    // Sem o noRollbackFor no service, a exceção desfaria a expiração.
    @Test
    @DisplayName("Autorizar um consentimento vencido dá erro, mas a expiração fica gravada")
    void savesTheExpirationFoundWhenDeciding() {
        UUID id = saveConsentCreatedAt(NOW.minus(Duration.ofMinutes(61)));

        assertThatThrownBy(() -> consentService.decide(FINANCE_HUB, ConsentUrn.of(id), "52998224725", true))
                .isInstanceOf(InvalidConsentStatusException.class);

        assertThat(consentRow(id)).containsEntry("status", "REJECTED")
                .containsEntry("rejection_reason", "CONSENT_EXPIRED");
    }

    @Test
    @DisplayName("I3: a expiração descoberta na introspecção fica gravada, com uma linha no histórico")
    void savesTheExpirationFoundWhenIntrospecting() {
        UUID id = saveConsentAuthorisedUntil(NOW.minusSeconds(1));

        assertThat(consentService.isActive(FINANCE_HUB, ConsentUrn.of(id))).isFalse();
        assertThat(consentService.isActive(FINANCE_HUB, ConsentUrn.of(id))).isFalse(); // a segunda não acrescenta nada

        assertThat(consentRow(id)).containsEntry("status", "REJECTED")
                .containsEntry("rejection_reason", "CONSENT_MAX_DATE_REACHED");
        assertThat(historyOf(id)).containsExactly(
                "null -> AWAITING_AUTHORISATION (TPP)",
                "AWAITING_AUTHORISATION -> AUTHORISED (USER)",
                "AUTHORISED -> REJECTED (ASPSP)");
    }

    @Test
    @DisplayName("H5: duas introspecções de um consentimento que vale não mudam o histórico")
    void doesNotChangeTheHistoryWhenIntrospecting() {
        UUID id = saveConsentAuthorisedUntil(IN_SIX_MONTHS);

        assertThat(consentService.isActive(FINANCE_HUB, ConsentUrn.of(id))).isTrue();
        assertThat(consentService.isActive(FINANCE_HUB, ConsentUrn.of(id))).isTrue();

        assertThat(consentRow(id)).containsEntry("status", "AUTHORISED");
        assertThat(historyOf(id)).hasSize(2);
    }

    private UUID saveConsentAuthorisedUntil(Instant expiration) {
        Instant createdAt = NOW.minus(Duration.ofDays(30));
        Consent consent = new Consent(FINANCE_HUB, "52998224725",
                Set.of(ConsentPermission.ACCOUNTS_READ), expiration, createdAt);
        consent.authorise(createdAt.plusSeconds(60));
        return consentRepository.save(consent).getId();
    }

    private UUID saveConsentCreatedAt(Instant createdAt) {
        return consentRepository.save(new Consent(FINANCE_HUB, "52998224725",
                Set.of(ConsentPermission.ACCOUNTS_READ), IN_SIX_MONTHS, createdAt)).getId();
    }

    // SQL direto: mostra o que está no banco, e não na memória do Hibernate.
    private Map<String, Object> consentRow(UUID id) {
        return jdbc.queryForMap("SELECT client_id, status, rejection_reason FROM consent WHERE id = ?", id);
    }

    private List<String> historyOf(UUID id) {
        return jdbc.query("SELECT from_status, to_status, changed_by FROM consent_status_history "
                        + "WHERE consent_id = ? ORDER BY changed_at",
                (row, index) -> row.getString("from_status") + " -> " + row.getString("to_status")
                        + " (" + row.getString("changed_by") + ")", id);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfiguration {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
