package io.github.vitoralemaorb.authserver.consent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

@ExtendWith(MockitoExtension.class)
class ConsentScopeValidatorTest {

    private static final String REDIRECT_URI = "http://127.0.0.1:8090/authorized";
    private static final String URN = "urn:openfinance-lab:7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33";
    private static final String CONSENT = "consent:" + URN;
    private static final String OTHER_CONSENT = "consent:urn:openfinance-lab:00000000-0000-0000-0000-000000000000";

    // Sem o transactions: um consentimento pode dar um escopo que o client não tem no cadastro.
    private static final RegisteredClient FINANCE_HUB = RegisteredClient.withId("1")
            .clientId("finance-hub")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri(REDIRECT_URI)
            .scopes(scopes -> scopes.addAll(Set.of("openid", "accounts", "balances", "consents")))
            .build();

    @Mock
    private ConsentService consentService;

    private ConsentScopeValidator validator;

    @BeforeEach
    void setUp() {
        validator = new ConsentScopeValidator(consentService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"openid accounts balances ", "accounts balances "})
    @DisplayName("A1: aceita exatamente os escopos do consentimento, com ou sem o openid")
    void acceptsTheScopesOfTheConsent(String scopes) {
        givenConsentWith("accounts", "balances");

        assertThatNoException().isThrownBy(() -> validate(scopes + CONSENT));
    }

    @ParameterizedTest
    @ValueSource(strings = {"openid accounts", "openid", "consents"})
    @DisplayName("A2: recusa um pedido sem consent:, sem consultar o banco")
    void rejectsARequestWithoutAConsent(String scopes) {
        assertInvalidScope(scopes);
        then(consentService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("A3: recusa dois consent: no mesmo pedido, sem consultar o banco")
    void rejectsTwoConsents() {
        assertInvalidScope("accounts " + CONSENT + " " + OTHER_CONSENT);
        then(consentService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("A4: recusa um consentimento que o service não deixa autorizar")
    void rejectsAConsentThatCannotBeAuthorised() {
        given(consentService.findScopesToAuthorise("finance-hub", URN)).willReturn(Optional.empty());

        assertInvalidScope("accounts " + CONSENT);
    }

    // Um a menos, um trocado, um a mais e nenhum.
    @ParameterizedTest
    @ValueSource(strings = {"accounts ", "accounts consents ", "accounts balances consents ", "openid ", ""})
    @DisplayName("A5: recusa escopos diferentes dos que as permissões dão")
    void rejectsScopesThatDoNotMatchThePermissions(String scopes) {
        givenConsentWith("accounts", "balances");

        assertInvalidScope(scopes + CONSENT);
    }

    @Test
    @DisplayName("Recusa um escopo que o client não tem no cadastro, mesmo que o consentimento o dê")
    void rejectsAScopeTheClientIsNotRegisteredFor() {
        assertInvalidScope("accounts transactions " + CONSENT);
        then(consentService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("Sem redirect_uri no pedido, o erro vai para o do cadastro")
    void redirectsTheErrorToTheRegisteredUriWhenNoneWasSent() {
        assertThatThrownBy(() -> validator.accept(context("accounts", null)))
                .isInstanceOfSatisfying(OAuth2AuthorizationCodeRequestAuthenticationException.class,
                        ex -> assertThat(ex.getAuthorizationCodeRequestAuthentication().getRedirectUri())
                                .isEqualTo(REDIRECT_URI));
    }

    private void givenConsentWith(String... scopes) {
        given(consentService.findScopesToAuthorise("finance-hub", URN)).willReturn(Optional.of(Set.of(scopes)));
    }

    private void assertInvalidScope(String scopes) {
        assertThatThrownBy(() -> validate(scopes))
                .isInstanceOfSatisfying(OAuth2AuthorizationCodeRequestAuthenticationException.class, ex -> {
                    assertThat(ex.getError().getErrorCode()).isEqualTo("invalid_scope");
                    assertThat(ex.getAuthorizationCodeRequestAuthentication().getRedirectUri()).isEqualTo(REDIRECT_URI);
                    assertThat(ex.getAuthorizationCodeRequestAuthentication().getState()).isEqualTo("estado");
                });
    }

    private void validate(String scopes) {
        validator.accept(context(scopes, REDIRECT_URI));
    }

    private static OAuth2AuthorizationCodeRequestAuthenticationContext context(String scopes, String redirectUri) {
        OAuth2AuthorizationCodeRequestAuthenticationToken request =
                new OAuth2AuthorizationCodeRequestAuthenticationToken(
                        "http://localhost:9000/oauth2/authorize", "finance-hub",
                        new TestingAuthenticationToken("anonima", null), redirectUri, "estado",
                        Set.of(scopes.split(" ")), Map.of());
        return OAuth2AuthorizationCodeRequestAuthenticationContext.with(request)
                .registeredClient(FINANCE_HUB)
                .build();
    }
}
