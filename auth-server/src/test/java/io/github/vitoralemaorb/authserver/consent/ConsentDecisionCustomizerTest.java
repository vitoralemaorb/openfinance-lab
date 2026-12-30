package io.github.vitoralemaorb.authserver.consent;

import io.github.vitoralemaorb.authserver.user.AppUser;
import io.github.vitoralemaorb.authserver.user.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationConsentAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationConsentAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

@ExtendWith(MockitoExtension.class)
class ConsentDecisionCustomizerTest {

    private static final String AUTHORIZE_URI = "http://localhost:9000/oauth2/authorize";
    private static final String ANA_CPF = "52998224725";
    private static final String URN = "urn:openfinance-lab:7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33";
    private static final String CONSENT = "consent:" + URN;

    private static final RegisteredClient FINANCE_HUB = RegisteredClient.withId("1")
            .clientId("finance-hub")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("http://127.0.0.1:8090/authorized")
            .build();

    @Mock
    private ConsentService consentService;

    @Mock
    private AppUserRepository appUserRepository;

    private ConsentDecisionCustomizer customizer;

    // O que o servidor pretende aprovar. Já vem com o accounts, como se a Ana o tivesse aprovado antes.
    private final OAuth2AuthorizationConsent.Builder authorizationConsent =
            OAuth2AuthorizationConsent.withId("1", "ana").scope("accounts");

    @BeforeEach
    void setUp() {
        customizer = new ConsentDecisionCustomizer(consentService, appUserRepository);
    }

    // Com e sem o openid no clique: o servidor o acrescenta sozinho.
    @ParameterizedTest
    @ValueSource(strings = {"accounts balances ", "openid accounts balances "})
    @DisplayName("T2: com todos os escopos no clique, autoriza e mantém os escopos")
    void authorisesWhenEveryScopeWasSubmitted(String scopes) {
        givenAna();
        given(consentService.decide("finance-hub", URN, ANA_CPF, true)).willReturn(ConsentStatus.AUTHORISED);

        submit(scopes + CONSENT);

        assertThat(grantedAuthorities()).isNotEmpty();
    }

    // Nenhum escopo, só o que o servidor já lembrava, sem o consent: e um escopo a menos.
    @ParameterizedTest
    @ValueSource(strings = {"", "accounts", "accounts balances", "accounts " + CONSENT})
    @DisplayName("T3: qualquer envio incompleto é uma recusa, e nenhum escopo sobra")
    void rejectsWhenAnyScopeIsMissing(String scopes) {
        givenAna();
        given(consentService.decide("finance-hub", URN, ANA_CPF, false)).willReturn(ConsentStatus.REJECTED);

        submit(scopes);

        assertThat(grantedAuthorities()).isEmpty();
    }

    @Test
    @DisplayName("T5: se o service recusa apesar do Autorizar (outro CPF), nenhum escopo sobra")
    void clearsTheScopesWhenTheServiceRejectsAnApproval() {
        givenAna();
        given(consentService.decide("finance-hub", URN, ANA_CPF, true)).willReturn(ConsentStatus.REJECTED);

        submit("accounts balances " + CONSENT);

        assertThat(grantedAuthorities()).isEmpty();
    }

    @Test
    @DisplayName("Sem o usuário no banco, decide sem CPF, e o service recusa")
    void decidesWithoutACpfWhenTheUserDoesNotExist() {
        given(appUserRepository.findByUsername("ana")).willReturn(Optional.empty());
        given(consentService.decide("finance-hub", URN, null, true)).willReturn(ConsentStatus.REJECTED);

        submit("accounts balances " + CONSENT);

        then(consentService).should().decide("finance-hub", URN, null, true);
        assertThat(grantedAuthorities()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("refusedDecisions")
    @DisplayName("T6: já decidido, inexistente ou mudado ao mesmo tempo: nenhum escopo sobra, sem exceção")
    void clearsTheScopesWhenTheDecisionIsNotAccepted(RuntimeException refusal) {
        givenAna();
        given(consentService.decide("finance-hub", URN, ANA_CPF, true)).willThrow(refusal);

        submit("accounts balances " + CONSENT);

        assertThat(grantedAuthorities()).isEmpty();
    }

    static Stream<RuntimeException> refusedDecisions() {
        return Stream.of(
                new InvalidConsentStatusException(ConsentStatus.AUTHORISED),
                new InvalidConsentStatusException(ConsentStatus.REJECTED),
                new ConsentNotFoundException(URN),
                new OptimisticLockingFailureException("mudou antes"));
    }

    private void givenAna() {
        given(appUserRepository.findByUsername("ana")).willReturn(Optional.of(new AppUser("ana", "hash", ANA_CPF)));
    }

    private Set<GrantedAuthority> grantedAuthorities() {
        Set<GrantedAuthority> granted = new HashSet<>();
        authorizationConsent.authorities(granted::addAll);
        return granted;
    }

    private void submit(String scopes) {
        Set<String> submittedScopes = scopes.isEmpty() ? Set.of() : Set.of(scopes.split(" "));
        TestingAuthenticationToken ana = new TestingAuthenticationToken("ana", null, "ROLE_USER");

        customizer.accept(OAuth2AuthorizationConsentAuthenticationContext
                .with(new OAuth2AuthorizationConsentAuthenticationToken(
                        AUTHORIZE_URI, "finance-hub", ana, "state-do-servidor", submittedScopes, Map.of()))
                .authorizationConsent(authorizationConsent)
                .registeredClient(FINANCE_HUB)
                .authorization(OAuth2Authorization.withRegisteredClient(FINANCE_HUB)
                        .principalName("ana")
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .build())
                .authorizationRequest(OAuth2AuthorizationRequest.authorizationCode()
                        .authorizationUri(AUTHORIZE_URI)
                        .clientId("finance-hub")
                        .scopes(Set.of("openid", "accounts", "balances", CONSENT))
                        .build())
                .build());
    }
}
