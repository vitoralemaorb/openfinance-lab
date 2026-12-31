package io.github.vitoralemaorb.authserver.token;

import io.github.vitoralemaorb.authserver.consent.ConsentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenIntrospection;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenIntrospectionAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenIntrospectionAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

@ExtendWith(MockitoExtension.class)
class ConsentAwareIntrospectionProviderTest {

    private static final String FINANCE_HUB = "finance-hub";
    private static final String URN = "urn:openfinance-lab:7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33";

    // Quem pergunta é o banco; o token é da receptora.
    private static final Authentication BANK = new TestingAuthenticationToken("banco-orion", null);
    private static final Authentication REQUEST =
            new OAuth2TokenIntrospectionAuthenticationToken("token", BANK, null, null);

    @Mock
    private AuthenticationProvider defaultProvider;

    @Mock
    private ConsentService consentService;

    private ConsentAwareIntrospectionProvider provider;

    @BeforeEach
    void setUp() {
        provider = new ConsentAwareIntrospectionProvider(defaultProvider, consentService);
    }

    @Test
    @DisplayName("I1: com o consentimento valendo, mantém a resposta do provider padrão")
    void keepsTheActiveResponse() {
        Authentication active = defaultProviderAnswers(activeTokenWithConsent());
        given(consentService.isActive(FINANCE_HUB, URN)).willReturn(true);

        assertThat(provider.authenticate(REQUEST)).isSameAs(active);
    }

    @Test
    @DisplayName("I2 e I3: com o consentimento revogado ou vencido, sobra só o active: false")
    void hidesEveryClaimWhenTheConsentIsNotActive() {
        defaultProviderAnswers(activeTokenWithConsent());
        given(consentService.isActive(FINANCE_HUB, URN)).willReturn(false);

        assertInactive(provider.authenticate(REQUEST), BANK);
    }

    @Test
    @DisplayName("Se o consentimento mudar durante a consulta, o token sai inativo, e não um erro 500")
    void isInactiveWhenTheConsentChangesConcurrently() {
        defaultProviderAnswers(activeTokenWithConsent());
        given(consentService.isActive(FINANCE_HUB, URN)).willThrow(new OptimisticLockingFailureException("versão"));

        assertInactive(provider.authenticate(REQUEST), BANK);
    }

    // Com o provider padrão de verdade: é ele quem descobre que o token venceu.
    @Test
    @DisplayName("I4: um token vencido por tempo sai inativo, e o consentimento nem é consultado")
    void doesNotCheckTheConsentOfAnExpiredToken() {
        RegisteredClient receiver = client(FINANCE_HUB);
        InMemoryOAuth2AuthorizationService issuedTokens = new InMemoryOAuth2AuthorizationService();
        issuedTokens.save(authorizationWithExpiredToken(receiver));
        AuthenticationProvider realProvider = new OAuth2TokenIntrospectionAuthenticationProvider(
                new InMemoryRegisteredClientRepository(receiver), issuedTokens);
        Authentication bank = new OAuth2ClientAuthenticationToken(
                client("banco-orion"), ClientAuthenticationMethod.CLIENT_SECRET_BASIC, null);

        Authentication result = new ConsentAwareIntrospectionProvider(realProvider, consentService)
                .authenticate(new OAuth2TokenIntrospectionAuthenticationToken("token", bank, null, null));

        assertInactive(result, bank);
        then(consentService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("Um token sem consent_id, como o de client_credentials, continua ativo")
    void keepsATokenWithoutConsentId() {
        Authentication active = defaultProviderAnswers(
                OAuth2TokenIntrospection.builder(true).clientId(FINANCE_HUB).build());

        assertThat(provider.authenticate(REQUEST)).isSameAs(active);
        then(consentService).shouldHaveNoInteractions();
    }

    private Authentication defaultProviderAnswers(OAuth2TokenIntrospection claims) {
        Authentication answer = new OAuth2TokenIntrospectionAuthenticationToken("token", BANK, claims);
        given(defaultProvider.authenticate(REQUEST)).willReturn(answer);
        return answer;
    }

    private static OAuth2TokenIntrospection activeTokenWithConsent() {
        return OAuth2TokenIntrospection.builder(true)
                .clientId(FINANCE_HUB)
                .claim("cpf", "52998224725")
                .claim("consent_id", URN)
                .build();
    }

    private static RegisteredClient client(String clientId) {
        return RegisteredClient.withId(clientId)
                .clientId(clientId)
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .build();
    }

    private static OAuth2Authorization authorizationWithExpiredToken(RegisteredClient receiver) {
        Instant now = Instant.now();
        OAuth2AccessToken expired = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "token",
                now.minusSeconds(600), now.minusSeconds(300));
        return OAuth2Authorization.withRegisteredClient(receiver)
                .principalName("ana")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .token(expired, metadata -> metadata.put(OAuth2Authorization.Token.CLAIMS_METADATA_NAME,
                        Map.of("consent_id", URN)))
                .build();
    }

    private static void assertInactive(Authentication result, Authentication bank) {
        assertThat(result).isInstanceOfSatisfying(OAuth2TokenIntrospectionAuthenticationToken.class, introspection ->
                assertThat(introspection.getTokenClaims().getClaims()).isEqualTo(Map.of("active", false)));
        assertThat(result.isAuthenticated()).isTrue();
        assertThat(result.getPrincipal()).isSameAs(bank);
    }
}
