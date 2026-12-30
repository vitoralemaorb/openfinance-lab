package io.github.vitoralemaorb.authserver.config;

import io.github.vitoralemaorb.authserver.user.AppUser;
import io.github.vitoralemaorb.authserver.user.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class TokenCustomizerConfigTest {

    private static final String ANA_CPF = "52998224725";
    private static final String URN = "urn:openfinance-lab:7d1f3c2a-0b1c-4d2e-8f3a-9b8c7d6e5f4a";

    @Mock
    private AppUserRepository appUserRepository;

    @Test
    @DisplayName("Um bean só acrescenta os dois claims: primeiro o cpf, depois o consent_id")
    void addsTheCpfAndThenTheConsentId() {
        JwtEncodingContext context = JwtEncodingContext
                .with(JwsHeader.with(SignatureAlgorithm.RS256), JwtClaimsSet.builder().subject("ana"))
                .principal(new TestingAuthenticationToken("ana", null))
                .authorizedScopes(Set.of("accounts", "consent:" + URN))
                .tokenType(OAuth2TokenType.ACCESS_TOKEN)
                .build();
        // A consulta ao repositório é a vez do cpf: nessa hora, o consent_id ainda não pode estar no token.
        given(appUserRepository.findByUsername("ana")).willAnswer(invocation -> {
            assertThat(context.getClaims().build().hasClaim("consent_id")).isFalse();
            return Optional.of(new AppUser("ana", "{bcrypt}hash", ANA_CPF));
        });

        new TokenCustomizerConfig().tokenCustomizer(appUserRepository).customize(context);

        JwtClaimsSet claims = context.getClaims().build();
        assertThat(claims.getClaimAsString("cpf")).isEqualTo(ANA_CPF);
        assertThat(claims.getClaimAsString("consent_id")).isEqualTo(URN);
    }
}
