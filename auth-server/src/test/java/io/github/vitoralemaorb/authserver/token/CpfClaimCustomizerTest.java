package io.github.vitoralemaorb.authserver.token;

import io.github.vitoralemaorb.authserver.user.AppUser;
import io.github.vitoralemaorb.authserver.user.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

@ExtendWith(MockitoExtension.class)
class CpfClaimCustomizerTest {

    private static final String ANA_CPF = "52998224725";

    @Mock
    private AppUserRepository appUserRepository;

    @InjectMocks
    private CpfClaimCustomizer customizer;

    @Test
    @DisplayName("Acrescenta o CPF do usuário no access token")
    void addsTheCpfToAccessToken() {
        given(appUserRepository.findByUsername("ana"))
                .willReturn(Optional.of(new AppUser("ana", "{bcrypt}hash", ANA_CPF)));
        JwtEncodingContext context = contextFor(OAuth2TokenType.ACCESS_TOKEN);

        customizer.customize(context);

        assertThat(claimsOf(context).getClaimAsString(CpfClaimCustomizer.CPF_CLAIM)).isEqualTo(ANA_CPF);
    }

    @Test
    @DisplayName("Não mexe no id_token nem consulta o banco")
    void doesNotChangeTheIdToken() {
        JwtEncodingContext context = contextFor(new OAuth2TokenType(OidcParameterNames.ID_TOKEN));

        customizer.customize(context);

        assertThat(claimsOf(context).hasClaim(CpfClaimCustomizer.CPF_CLAIM)).isFalse();
        then(appUserRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("Não acrescenta o CPF quando o usuário não existe")
    void doesNotAddCpfWhenTheUserDoesNotExist() {
        given(appUserRepository.findByUsername("ana"))
                .willReturn(Optional.empty());

        JwtEncodingContext context = contextFor(OAuth2TokenType.ACCESS_TOKEN);

        customizer.customize(context);

        assertThat(claimsOf(context).hasClaim(CpfClaimCustomizer.CPF_CLAIM)).isFalse();
    }

    // Monta a "bancada" que o Authorization Server entregaria: um token da Ana, ainda sem assinatura.
    private JwtEncodingContext contextFor(OAuth2TokenType tokenType) {
        return JwtEncodingContext.with(JwsHeader.with(SignatureAlgorithm.RS256), JwtClaimsSet.builder().subject("ana"))
                .principal(new TestingAuthenticationToken("ana", null))
                .tokenType(tokenType)
                .build();
    }

    private JwtClaimsSet claimsOf(JwtEncodingContext context) {
        return context.getClaims().build();
    }
}
