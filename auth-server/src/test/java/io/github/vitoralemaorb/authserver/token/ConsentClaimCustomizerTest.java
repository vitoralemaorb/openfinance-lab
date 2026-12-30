package io.github.vitoralemaorb.authserver.token;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ConsentClaimCustomizerTest {

    private static final String URN = "urn:openfinance-lab:7d1f3c2a-0b1c-4d2e-8f3a-9b8c7d6e5f4a";

    private final ConsentClaimCustomizer customizer = new ConsentClaimCustomizer();

    @Test
    @DisplayName("Acrescenta a URN do consentimento no access token")
    void addsTheConsentIdToAccessToken() {
        JwtEncodingContext context = contextFor(OAuth2TokenType.ACCESS_TOKEN,
                "openid", "accounts", "consent:" + URN);

        customizer.customize(context);

        assertThat(claimsOf(context).getClaimAsString(ConsentClaimCustomizer.CONSENT_ID_CLAIM)).isEqualTo(URN);
    }

    @Test
    @DisplayName("Não mexe no id_token, mesmo com o escopo consent:")
    void doesNotChangeTheIdToken() {
        JwtEncodingContext context = contextFor(new OAuth2TokenType(OidcParameterNames.ID_TOKEN),
                "openid", "accounts", "consent:" + URN);

        customizer.customize(context);

        assertThat(claimsOf(context).hasClaim(ConsentClaimCustomizer.CONSENT_ID_CLAIM)).isFalse();
    }

    // O consents é o escopo da API da receptora: parecido no nome, mas não é um consentimento.
    @Test
    @DisplayName("Não acrescenta nada quando o token não tem o escopo consent:")
    void doesNotAddTheClaimWithoutAConsentScope() {
        JwtEncodingContext context = contextFor(OAuth2TokenType.ACCESS_TOKEN, "consents");

        customizer.customize(context);

        assertThat(claimsOf(context).hasClaim(ConsentClaimCustomizer.CONSENT_ID_CLAIM)).isFalse();
    }

    // O que o Authorization Server entregaria: um token com estes escopos, ainda sem assinatura.
    private JwtEncodingContext contextFor(OAuth2TokenType tokenType, String... scopes) {
        return JwtEncodingContext.with(JwsHeader.with(SignatureAlgorithm.RS256), JwtClaimsSet.builder().subject("ana"))
                .principal(new TestingAuthenticationToken("ana", null))
                .authorizedScopes(Set.of(scopes))
                .tokenType(tokenType)
                .build();
    }

    private JwtClaimsSet claimsOf(JwtEncodingContext context) {
        return context.getClaims().build();
    }
}
