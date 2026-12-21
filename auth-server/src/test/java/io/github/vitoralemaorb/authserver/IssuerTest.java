package io.github.vitoralemaorb.authserver;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "AUTH_DEMO_USER_PASSWORD=authpassword",
        "FINANCE_HUB_CLIENT_SECRET=financesecret"
})
class IssuerTest {

    @LocalServerPort
    private int port;

    @Test
    @DisplayName("Mantém o issuer fixo mesmo quando a requisição chega por 127.0.0.1")
    void keepsFixedIssuerWhenRequestedByAnotherHost() {
        Map<String, Object> configuration = RestClient.create("http://127.0.0.1:" + port)
                .get()
                .uri("/.well-known/openid-configuration")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });

        assertThat(configuration).containsEntry("issuer", "http://localhost:9000");
    }
}
