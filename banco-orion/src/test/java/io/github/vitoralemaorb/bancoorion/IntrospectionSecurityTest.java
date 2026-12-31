package io.github.vitoralemaorb.bancoorion;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Os casos B1 a B5 da spec, com HTTP de verdade nos dois lados: a receptora chama o banco, e o banco
 * pergunta a um auth-server falso se o token vale.
 */
@ExtendWith(OutputCaptureExtension.class)
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "BANCO_ORION_CLIENT_SECRET=orionsecret")
class IntrospectionSecurityTest {

    private static final int AUTH_SERVER_PORT = freePort();

    private static final String ACCOUNTS_URL = "/open-banking/accounts/v1/accounts";
    private static final String ANA_ACCOUNT_URL = ACCOUNTS_URL + "/20000000-0000-0000-0000-000000000001";
    private static final String BALANCES_URL = ANA_ACCOUNT_URL + "/balances";
    private static final String TRANSACTIONS_URL = ANA_ACCOUNT_URL + "/transactions?fromDate=2026-10-01&toDate=2026-10-31";

    private static final String INACTIVE = "{\"active\": false}";
    private static final String ACTIVE = """
            {"active": true, "sub": "ana", "client_id": "finance-hub", "scope": "openid accounts",
             "cpf": "52998224725", "consent_id": "urn:openfinance-lab:7d1f3c2a-0000-4000-8000-000000000001"}""";
    private static final String ACTIVE_WITHOUT_CONSENT = """
            {"active": true, "sub": "ana", "client_id": "finance-hub", "scope": "openid accounts",
             "cpf": "52998224725"}""";

    @LocalServerPort
    private int port;

    private HttpServer authServer;
    private ExecutorService authServerThreads;

    // O que o banco enviou na última introspecção.
    private volatile String receivedAuthorization;
    private volatile String receivedBody;

    @DynamicPropertySource
    static void introspectionUri(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.opaquetoken.introspection-uri",
                () -> "http://127.0.0.1:" + AUTH_SERVER_PORT + "/oauth2/introspect");
    }

    @BeforeEach
    void startAuthServer() throws IOException {
        authServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), AUTH_SERVER_PORT), 0);
        authServerThreads = Executors.newCachedThreadPool();
        authServer.setExecutor(authServerThreads);
        authServer.start();
    }

    @AfterEach
    void stopAuthServer() {
        authServer.stop(0);
        authServerThreads.shutdownNow();
    }

    @Test
    @DisplayName("B1: com o token ativo, responde 200 só com as contas da Ana")
    void returnsOnlyAnasAccountsWithAnActiveToken() {
        authServerAnswers(HttpStatus.OK, ACTIVE);

        ResponseEntity<String> response = call(ACCOUNTS_URL);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<String> numbers = JsonPath.read(response.getBody(), "$[*].number");
        assertThat(numbers).containsExactlyInAnyOrder("10001-1", "10001-2");
    }

    @Test
    @DisplayName("O banco se autentica como banco-orion e envia o token recebido")
    void authenticatesAsTheBankInTheIntrospection() {
        authServerAnswers(HttpStatus.OK, ACTIVE);

        call(ACCOUNTS_URL);

        assertThat(receivedAuthorization)
                .isEqualTo("Basic " + HttpHeaders.encodeBasicAuth("banco-orion", "orionsecret", StandardCharsets.UTF_8));
        assertThat(receivedBody).isEqualTo("token=token-da-ana");
    }

    @ParameterizedTest
    @ValueSource(strings = {ACCOUNTS_URL, ANA_ACCOUNT_URL, BALANCES_URL, TRANSACTIONS_URL})
    @DisplayName("B2: depois da revogação (active: false), qualquer rota responde 401")
    void returnsUnauthorizedWithAnInactiveToken(String url) {
        authServerAnswers(HttpStatus.OK, INACTIVE);

        ResponseEntity<String> response = call(url);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).contains("invalid_token");
        assertThat(response.getBody()).isNull();
    }

    @Test
    @DisplayName("B3: token ativo sem consent_id responde 403")
    void returnsForbiddenWithoutAConsentId() {
        authServerAnswers(HttpStatus.OK, ACTIVE_WITHOUT_CONSENT);

        assertProblem(call(ACCOUNTS_URL), HttpStatus.FORBIDDEN, "Consentimento não identificado");
    }

    @Test
    @DisplayName("B4: token só com accounts responde 403 no saldo")
    void returnsForbiddenForTheBalanceWithoutTheScope() {
        authServerAnswers(HttpStatus.OK, ACTIVE);

        assertThat(call(BALANCES_URL).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {ACCOUNTS_URL, ANA_ACCOUNT_URL, BALANCES_URL, TRANSACTIONS_URL})
    @DisplayName("B5: com o auth-server fora do ar, qualquer rota responde 503, e o log mostra o erro de conexão")
    void returnsServiceUnavailableWhenTheAuthServerIsDown(String url, CapturedOutput output) {
        authServer.stop(0);

        assertServiceUnavailable(call(url));
        assertThat(output).contains("Falha na introspecção do token").contains("ConnectException");
    }

    @Test
    @DisplayName("B5: com o auth-server travado, responde 503 depois do tempo limite")
    void returnsServiceUnavailableWhenTheAuthServerHangs(CapturedOutput output) {
        CountDownLatch never = new CountDownLatch(1);
        authServer.createContext("/oauth2/introspect", exchange -> {
            try {
                never.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });

        assertServiceUnavailable(call(ACCOUNTS_URL));
        assertThat(output).contains("SocketTimeoutException");
    }

    @Test
    @DisplayName("Se o auth-server recusa o segredo do banco, responde 503, e não 401: o token não tem culpa")
    void returnsServiceUnavailableWhenTheAuthServerRejectsTheBank() {
        authServerAnswers(HttpStatus.UNAUTHORIZED, "{\"error\": \"invalid_client\"}");

        assertServiceUnavailable(call(ACCOUNTS_URL));
    }

    // Nenhum dado e nenhum detalhe interno, como o endereço do auth-server.
    private static void assertServiceUnavailable(ResponseEntity<String> response) {
        assertProblem(response, HttpStatus.SERVICE_UNAVAILABLE, "Serviço de autorização indisponível");
        String detail = JsonPath.read(response.getBody(), "$.detail");
        assertThat(detail).isEqualTo("Não foi possível validar o token de acesso agora. Tente novamente mais tarde.");
        assertThat(response.getBody()).doesNotContain("10001-", "introspect");
    }

    private static void assertProblem(ResponseEntity<String> response, HttpStatus status, String title) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        String actualTitle = JsonPath.read(response.getBody(), "$.title");
        assertThat(actualTitle).isEqualTo(title);
    }

    private void authServerAnswers(HttpStatus status, String json) {
        HttpHandler handler = exchange -> {
            receivedAuthorization = exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION);
            receivedBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            answer(exchange, status, json);
        };
        authServer.createContext("/oauth2/introspect", handler);
    }

    private static void answer(HttpExchange exchange, HttpStatus status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
        // Cada teste sobe um servidor novo: a conexão não pode ser reaproveitada.
        exchange.getResponseHeaders().add(HttpHeaders.CONNECTION, "close");
        exchange.sendResponseHeaders(status.value(), body.length);
        try (exchange) {
            exchange.getResponseBody().write(body);
        }
    }

    // Qualquer status volta como resposta, sem exceção: quem confere é o teste.
    private ResponseEntity<String> call(String url) {
        return RestClient.create("http://localhost:" + port).get()
                .uri(url)
                .headers(headers -> headers.setBearerAuth("token-da-ana"))
                .retrieve()
                .onStatus(status -> true, (request, response) -> { })
                .toEntity(String.class);
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException ex) {
            throw new IllegalStateException("Nenhuma porta livre para o auth-server falso", ex);
        }
    }
}
