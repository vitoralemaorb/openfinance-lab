package io.github.vitoralemaorb.authserver;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// HTTP real, e não MockMvc: só assim o 404 passa pelo /error, que é de outra cadeia.
// Mesmas anotações do IssuerTest: o Spring reaproveita o contexto e o container.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {"FINANCE_HUB_CLIENT_SECRET=financesecret", "BANCO_ORION_CLIENT_SECRET=orionsecret"})
class ConsentApiSecurityTest {

    @LocalServerPort
    private int port;

    // A chave do próprio auth-server: o token do teste é assinado como um token de verdade.
    @Autowired
    private JWKSource<SecurityContext> jwkSource;

    @Test
    @DisplayName("Responde 401 sem token, em vez de redirecionar para o /login")
    void returnsUnauthorizedWithoutAToken() {
        assertThat(postConsent(null)).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Responde 403 quando o token não tem o escopo consents")
    void returnsForbiddenWithoutTheConsentsScope() {
        assertThat(postConsent(tokenWithScope("accounts"))).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("Deixa passar o token com o escopo consents (400: passou da segurança e falta o corpo)")
    void letsTheConsentsScopeThrough() {
        assertThat(postConsent(tokenWithScope("consents"))).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private HttpStatusCode postConsent(String token) {
        return RestClient.create("http://localhost:" + port)
                .post()
                .uri("/open-banking/consents/v1/consents")
                .headers(headers -> {
                    if (token != null) {
                        headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + token);
                    }
                })
                // exchange, e não retrieve: o retrieve lança exceção em 4xx.
                .exchange((request, response) -> response.getStatusCode());
    }

    private String tokenWithScope(String scope) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject("finance-hub")
                .audience(List.of("finance-hub"))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .claim("scope", List.of(scope))
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        return new NimbusJwtEncoder(jwkSource).encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
