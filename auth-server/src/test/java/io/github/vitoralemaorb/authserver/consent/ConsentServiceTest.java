package io.github.vitoralemaorb.authserver.consent;

import io.github.vitoralemaorb.authserver.consent.ConsentResponse.ConsentData;
import io.github.vitoralemaorb.authserver.consent.CreateConsentRequest.CreateConsentData;
import io.github.vitoralemaorb.authserver.consent.CreateConsentRequest.Document;
import io.github.vitoralemaorb.authserver.consent.CreateConsentRequest.LoggedUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static io.github.vitoralemaorb.authserver.consent.ConsentPermission.ACCOUNTS_BALANCES_READ;
import static io.github.vitoralemaorb.authserver.consent.ConsentPermission.ACCOUNTS_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

@ExtendWith(MockitoExtension.class)
class ConsentServiceTest {

    private static final String FINANCE_HUB = "finance-hub";
    private static final String ANA_CPF = "52998224725";
    private static final UUID ID = UUID.fromString("7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33");
    private static final String URN = "urn:openfinance-lab:7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33";
    private static final Instant NOW = Instant.parse("2026-12-22T14:00:00Z");
    private static final Instant IN_SIX_MONTHS = Instant.parse("2027-06-22T14:00:00Z");

    @Mock
    private ConsentRepository consentRepository;

    private ConsentService consentService;

    @BeforeEach
    void setUp() {
        // Relógio parado: o teste escolhe que horas são.
        consentService = new ConsentService(consentRepository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("C1 e C2: cria o consentimento aguardando autorização, em nome do client recebido")
    void createsTheConsentForTheGivenClient() {
        given(consentRepository.save(any())).willAnswer(call -> withId(call.getArgument(0)));

        ConsentData data = consentService.create(FINANCE_HUB,
                request(ANA_CPF, "CPF", IN_SIX_MONTHS, ACCOUNTS_READ, ACCOUNTS_BALANCES_READ)).data();

        assertThat(data.consentId()).isEqualTo(URN);
        assertThat(data.status()).isEqualTo(ConsentStatus.AWAITING_AUTHORISATION);
        assertThat(data.creationDateTime()).isEqualTo(NOW).isEqualTo(data.statusUpdateDateTime());
        assertThat(data.permissions()).containsExactly(ACCOUNTS_READ, ACCOUNTS_BALANCES_READ);
        assertThat(data.rejection()).isNull();

        ArgumentCaptor<Consent> saved = ArgumentCaptor.forClass(Consent.class);
        then(consentRepository).should().save(saved.capture());
        assertThat(saved.getValue().getClientId()).isEqualTo(FINANCE_HUB);
        assertThat(saved.getValue().getCpf()).isEqualTo(ANA_CPF);
    }

    // C7: um segundo no passado e o instante exato. C8: um segundo além dos 12 meses.
    @ParameterizedTest
    @ValueSource(strings = {"2026-12-22T13:59:59Z", "2026-12-22T14:00:00Z", "2027-12-22T14:00:01Z"})
    @DisplayName("C7 e C8: recusa a expiração que não está no futuro ou passa de 12 meses")
    void rejectsAnExpirationOutsideTheAllowedPeriod(Instant expiration) {
        assertRejected(request(ANA_CPF, "CPF", expiration, ACCOUNTS_READ), ConsentErrorCode.DATA_EXPIRACAO_INVALIDA);
    }

    @Test
    @DisplayName("Aceita a expiração em exatamente 12 meses")
    void acceptsAnExpirationInExactlyTwelveMonths() {
        given(consentRepository.save(any())).willAnswer(call -> withId(call.getArgument(0)));
        Instant limit = Instant.parse("2027-12-22T14:00:00Z");

        ConsentResponse response = consentService.create(FINANCE_HUB, request(ANA_CPF, "CPF", limit, ACCOUNTS_READ));

        assertThat(response.data().expirationDateTime()).isEqualTo(limit);
    }

    @Test
    @DisplayName("C9: recusa a permissão de saldo sem a de contas")
    void rejectsPermissionsWithoutAccountsRead() {
        assertRejected(request(ANA_CPF, "CPF", IN_SIX_MONTHS, ACCOUNTS_BALANCES_READ),
                ConsentErrorCode.COMBINACAO_PERMISSOES_INCORRETA);
    }

    @ParameterizedTest
    @CsvSource({"123, CPF", "529.982.247-25, CPF", "5299822472a, CPF", "52998224725, CNPJ"})
    @DisplayName("C10: recusa um CPF fora do formato ou um documento que não é CPF")
    void rejectsAnInvalidDocument(String identification, String rel) {
        assertRejected(request(identification, rel, IN_SIX_MONTHS, ACCOUNTS_READ), ConsentErrorCode.ERRO_NAO_MAPEADO);
    }

    @Test
    @DisplayName("G1: devolve o consentimento do próprio client")
    void findsTheConsentOfTheClient() {
        given(consentRepository.findById(ID)).willReturn(Optional.of(consentCreatedAt(NOW)));

        ConsentData data = consentService.find(FINANCE_HUB, URN).data();

        assertThat(data.consentId()).isEqualTo(URN);
        assertThat(data.status()).isEqualTo(ConsentStatus.AWAITING_AUTHORISATION);
        assertThat(data.expirationDateTime()).isEqualTo(IN_SIX_MONTHS);
    }

    @Test
    @DisplayName("G2: o consentimento de outro client não é encontrado, nem expira por essa leitura")
    void doesNotFindTheConsentOfAnotherClient() {
        Consent overdue = consentCreatedAt(NOW.minus(Duration.ofMinutes(61)));
        given(consentRepository.findById(ID)).willReturn(Optional.of(overdue));

        assertThatThrownBy(() -> consentService.find("outro-client", URN))
                .isInstanceOf(ConsentNotFoundException.class);
        assertThat(overdue.getStatus()).isEqualTo(ConsentStatus.AWAITING_AUTHORISATION);
    }

    @Test
    @DisplayName("Um id que não existe dá o mesmo erro do consentimento de outro client")
    void doesNotFindAnUnknownConsent() {
        given(consentRepository.findById(ID)).willReturn(Optional.empty());

        assertThatThrownBy(() -> consentService.find(FINANCE_HUB, URN))
                .isInstanceOf(ConsentNotFoundException.class);
    }

    @Test
    @DisplayName("G3: uma URN inválida não é encontrada, e o banco nem é consultado")
    void doesNotFindAnInvalidUrn() {
        assertThatThrownBy(() -> consentService.find(FINANCE_HUB, "abc"))
                .isInstanceOf(ConsentNotFoundException.class);
        then(consentRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("G4: depois de 60 minutos sem autorização, a leitura devolve REJECTED")
    void expiresAnOverdueConsentWhenReading() {
        given(consentRepository.findById(ID))
                .willReturn(Optional.of(consentCreatedAt(NOW.minus(Duration.ofMinutes(61)))));

        assertExpired(consentService.find(FINANCE_HUB, URN).data(), RejectionReason.CONSENT_EXPIRED);
    }

    @Test
    @DisplayName("G5: um consentimento autorizado que passou da data máxima volta como REJECTED")
    void expiresAnAuthorisedConsentPastItsExpiration() {
        Instant createdAt = NOW.minus(Duration.ofDays(30));
        Consent consent = withId(new Consent(FINANCE_HUB, ANA_CPF, Set.of(ACCOUNTS_READ),
                NOW.minusSeconds(1), createdAt));
        consent.authorise(createdAt.plusSeconds(60));
        given(consentRepository.findById(ID)).willReturn(Optional.of(consent));

        assertExpired(consentService.find(FINANCE_HUB, URN).data(), RejectionReason.CONSENT_MAX_DATE_REACHED);
    }

    @Test
    @DisplayName("G6: dentro dos 60 minutos, continua aguardando autorização")
    void keepsAConsentStillWithinTheDeadline() {
        given(consentRepository.findById(ID))
                .willReturn(Optional.of(consentCreatedAt(NOW.minus(Duration.ofMinutes(59)))));

        assertThat(consentService.find(FINANCE_HUB, URN).data().status())
                .isEqualTo(ConsentStatus.AWAITING_AUTHORISATION);
    }

    @Test
    @DisplayName("D1: revoga um consentimento autorizado")
    void revokesAnAuthorisedConsent() {
        Consent consent = consentCreatedAt(NOW.minus(Duration.ofMinutes(10)));
        consent.authorise(NOW.minus(Duration.ofMinutes(5)));
        given(consentRepository.findById(ID)).willReturn(Optional.of(consent));

        consentService.revoke(FINANCE_HUB, URN);

        assertRevoked(consent, RejectionReason.CUSTOMER_MANUALLY_REVOKED);
    }

    @Test
    @DisplayName("D2: cancela um consentimento que ainda aguardava autorização")
    void revokesAnAwaitingConsent() {
        Consent consent = consentCreatedAt(NOW.minus(Duration.ofMinutes(10)));
        given(consentRepository.findById(ID)).willReturn(Optional.of(consent));

        consentService.revoke(FINANCE_HUB, URN);

        assertRevoked(consent, RejectionReason.CUSTOMER_MANUALLY_REJECTED);
    }

    @Test
    @DisplayName("D4: não revoga o consentimento de outro client, que continua como estava")
    void doesNotRevokeTheConsentOfAnotherClient() {
        Consent consent = consentCreatedAt(NOW);
        given(consentRepository.findById(ID)).willReturn(Optional.of(consent));

        assertThatThrownBy(() -> consentService.revoke("outro-client", URN))
                .isInstanceOf(ConsentNotFoundException.class);
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AWAITING_AUTHORISATION);
    }

    @Test
    @DisplayName("Devolve os escopos das permissões de um consentimento que aguarda a cliente")
    void findsTheScopesOfAnAwaitingConsent() {
        Consent consent = withId(new Consent(FINANCE_HUB, ANA_CPF,
                Set.of(ACCOUNTS_READ, ACCOUNTS_BALANCES_READ), IN_SIX_MONTHS, NOW));
        given(consentRepository.findById(ID)).willReturn(Optional.of(consent));

        assertThat(consentService.findScopesToAuthorise(FINANCE_HUB, URN))
                .hasValue(Set.of("accounts", "balances"));
    }

    @Test
    @DisplayName("A4: não há escopos a autorizar se o consentimento não existe ou a URN é inválida")
    void findsNoScopesForAnUnknownConsent() {
        given(consentRepository.findById(ID)).willReturn(Optional.empty());

        assertThat(consentService.findScopesToAuthorise(FINANCE_HUB, URN)).isEmpty();
        assertThat(consentService.findScopesToAuthorise(FINANCE_HUB, "abc")).isEmpty();
    }

    @Test
    @DisplayName("A4: não há escopos a autorizar no consentimento de outro client, que nem expira")
    void findsNoScopesForTheConsentOfAnotherClient() {
        Consent overdue = consentCreatedAt(NOW.minus(Duration.ofMinutes(61)));
        given(consentRepository.findById(ID)).willReturn(Optional.of(overdue));

        assertThat(consentService.findScopesToAuthorise("outro-client", URN)).isEmpty();
        assertThat(overdue.getStatus()).isEqualTo(ConsentStatus.AWAITING_AUTHORISATION);
    }

    @Test
    @DisplayName("A4: não há escopos a autorizar num consentimento já autorizado ou rejeitado")
    void findsNoScopesForADecidedConsent() {
        Consent consent = consentCreatedAt(NOW);
        given(consentRepository.findById(ID)).willReturn(Optional.of(consent));

        consent.authorise(NOW);
        assertThat(consentService.findScopesToAuthorise(FINANCE_HUB, URN)).isEmpty();

        consent.revoke(NOW);
        assertThat(consentService.findScopesToAuthorise(FINANCE_HUB, URN)).isEmpty();
    }

    @Test
    @DisplayName("A4: não há escopos a autorizar num consentimento vencido, que vira REJECTED")
    void findsNoScopesForAnOverdueConsent() {
        Consent overdue = consentCreatedAt(NOW.minus(Duration.ofMinutes(61)));
        given(consentRepository.findById(ID)).willReturn(Optional.of(overdue));

        assertThat(consentService.findScopesToAuthorise(FINANCE_HUB, URN)).isEmpty();
        assertThat(overdue.getStatus()).isEqualTo(ConsentStatus.REJECTED);
        assertThat(overdue.getRejectionReason()).isEqualTo(RejectionReason.CONSENT_EXPIRED);
    }

    @Test
    @DisplayName("T1: devolve para a tela as permissões, a expiração e o CPF do consentimento que aguarda")
    void findsAnAwaitingConsentForThePage() {
        given(consentRepository.findById(ID)).willReturn(Optional.of(consentCreatedAt(NOW)));

        assertThat(consentService.findAwaiting(FINANCE_HUB, URN))
                .hasValue(new AwaitingConsent(Set.of(ACCOUNTS_READ), IN_SIX_MONTHS, ANA_CPF));
        assertThat(consentService.findAwaiting("outro-client", URN)).isEmpty();
    }

    @Test
    @DisplayName("Não devolve para a tela um consentimento vencido nem um já autorizado")
    void doesNotFindADecidedOrOverdueConsentForThePage() {
        Consent authorised = consentCreatedAt(NOW);
        authorised.authorise(NOW);
        given(consentRepository.findById(ID)).willReturn(
                Optional.of(authorised), Optional.of(consentCreatedAt(NOW.minus(Duration.ofMinutes(61)))));

        assertThat(consentService.findAwaiting(FINANCE_HUB, URN)).isEmpty();
        assertThat(consentService.findAwaiting(FINANCE_HUB, URN)).isEmpty();
    }

    @Test
    @DisplayName("T2: a cliente autoriza")
    void authorisesTheConsent() {
        Consent consent = consentCreatedAt(NOW.minus(Duration.ofMinutes(10)));
        given(consentRepository.findById(ID)).willReturn(Optional.of(consent));

        assertThat(consentService.decide(FINANCE_HUB, URN, ANA_CPF, true)).isEqualTo(ConsentStatus.AUTHORISED);

        assertThat(consent.getStatusUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("T3: a cliente recusa")
    void rejectsTheConsent() {
        Consent consent = consentCreatedAt(NOW.minus(Duration.ofMinutes(10)));
        given(consentRepository.findById(ID)).willReturn(Optional.of(consent));

        assertThat(consentService.decide(FINANCE_HUB, URN, ANA_CPF, false)).isEqualTo(ConsentStatus.REJECTED);

        assertThat(consent.getRejectedBy()).isEqualTo(ConsentActor.USER);
        assertThat(consent.getRejectionReason()).isEqualTo(RejectionReason.CUSTOMER_MANUALLY_REJECTED);
    }

    // O CPF null é o de uma usuária que não está mais no banco.
    @ParameterizedTest
    @CsvSource({"11122233344, true", "11122233344, false", ", true"})
    @DisplayName("T5: com outro CPF, quem recusa é a instituição, seja qual for o botão")
    void rejectsTheDecisionOfAnotherCustomer(String cpf, boolean approved) {
        Consent consent = consentCreatedAt(NOW);
        given(consentRepository.findById(ID)).willReturn(Optional.of(consent));

        assertThat(consentService.decide(FINANCE_HUB, URN, cpf, approved)).isEqualTo(ConsentStatus.REJECTED);

        assertThat(consent.getRejectedBy()).isEqualTo(ConsentActor.ASPSP);
        assertThat(consent.getRejectionReason()).isEqualTo(RejectionReason.INTERNAL_SECURITY_REASON);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Um consentimento já autorizado não aceita outra decisão e continua autorizado")
    void doesNotDecideTwice(boolean approved) {
        Consent consent = consentCreatedAt(NOW);
        consent.authorise(NOW);
        given(consentRepository.findById(ID)).willReturn(Optional.of(consent));

        assertThatThrownBy(() -> consentService.decide(FINANCE_HUB, URN, ANA_CPF, approved))
                .isInstanceOf(InvalidConsentStatusException.class);
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AUTHORISED);
    }

    @Test
    @DisplayName("I1 e I2: o consentimento vale depois de autorizado e deixa de valer quando é revogado")
    void isActiveOnlyWhileAuthorised() {
        Consent consent = consentCreatedAt(NOW);
        given(consentRepository.findById(ID)).willReturn(Optional.of(consent));

        assertThat(consentService.isActive(FINANCE_HUB, URN)).isFalse();

        consent.authorise(NOW);
        assertThat(consentService.isActive(FINANCE_HUB, URN)).isTrue();

        consent.revoke(NOW);
        assertThat(consentService.isActive(FINANCE_HUB, URN)).isFalse();
    }

    @Test
    @DisplayName("Não vale um consentimento que não existe, de outro client ou com a URN inválida")
    void isNotActiveWhenTheConsentIsNotFound() {
        Consent consent = consentCreatedAt(NOW);
        consent.authorise(NOW);
        given(consentRepository.findById(ID)).willReturn(Optional.of(consent), Optional.empty());

        assertThat(consentService.isActive("outro-client", URN)).isFalse();
        assertThat(consentService.isActive(FINANCE_HUB, URN)).isFalse();
        assertThat(consentService.isActive(FINANCE_HUB, "abc")).isFalse();
    }

    private void assertRejected(CreateConsentRequest request, ConsentErrorCode code) {
        assertThatThrownBy(() -> consentService.create(FINANCE_HUB, request))
                .isInstanceOfSatisfying(InvalidConsentException.class, ex -> assertThat(ex.getCode()).isEqualTo(code));
        then(consentRepository).shouldHaveNoInteractions();
    }

    private void assertExpired(ConsentData data, RejectionReason reason) {
        assertThat(data.status()).isEqualTo(ConsentStatus.REJECTED);
        assertThat(data.statusUpdateDateTime()).isEqualTo(NOW);
        assertThat(data.rejection().rejectedBy()).isEqualTo(ConsentActor.ASPSP);
        assertThat(data.rejection().reason().code()).isEqualTo(reason);
    }

    private void assertRevoked(Consent consent, RejectionReason reason) {
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.REJECTED);
        assertThat(consent.getStatusUpdatedAt()).isEqualTo(NOW);
        assertThat(consent.getRejectedBy()).isEqualTo(ConsentActor.USER);
        assertThat(consent.getRejectionReason()).isEqualTo(reason);
    }

    private static CreateConsentRequest request(String identification, String rel, Instant expiration,
                                                ConsentPermission... permissions) {
        return new CreateConsentRequest(new CreateConsentData(
                new LoggedUser(new Document(identification, rel)), Set.of(permissions), expiration));
    }

    private static Consent consentCreatedAt(Instant createdAt) {
        return withId(new Consent(FINANCE_HUB, ANA_CPF, Set.of(ACCOUNTS_READ), IN_SIX_MONTHS, createdAt));
    }

    // Quem gera o id é o Hibernate, que não existe neste teste.
    private static Consent withId(Consent consent) {
        ReflectionTestUtils.setField(consent, "id", ID);
        return consent;
    }
}
