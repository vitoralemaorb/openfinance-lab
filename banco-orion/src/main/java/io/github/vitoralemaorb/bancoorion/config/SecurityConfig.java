package io.github.vitoralemaorb.bancoorion.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.client.support.BasicAuthenticationInterceptor;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector;
import org.springframework.security.oauth2.server.resource.introspection.SpringOpaqueTokenIntrospector;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    // Sem limite, um auth-server travado prenderia também as requisições do banco.
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(3);

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver)
            throws Exception {
        http
                // As regras são lidas de cima para baixo: vale a primeira que combinar.
                .authorizeHttpRequests(auth -> auth
                        // O Swagger fica aberto: é onde se cola o token. As chamadas continuam exigindo token.
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        // Só o health do Actuator fica aberto: o resto mostra detalhes internos.
                        .requestMatchers("/actuator/health").permitAll()
                        // Cada rota exige o escopo que a cliente autorizou no consentimento.
                        .requestMatchers(HttpMethod.GET, "/open-banking/accounts/v1/accounts/*/balances")
                            .hasAuthority("SCOPE_balances")
                        .requestMatchers(HttpMethod.GET, "/open-banking/accounts/v1/accounts/*/transactions")
                            .hasAuthority("SCOPE_transactions")
                        .requestMatchers(HttpMethod.GET, "/open-banking/accounts/v1/accounts", "/open-banking/accounts/v1/accounts/*")
                            .hasAuthority("SCOPE_accounts")
                        .anyRequest().authenticated())
                // Pergunta ao auth-server, a cada requisição, se o token ainda vale.
                .oauth2ResourceServer(oauth2 -> oauth2
                        .opaqueToken(Customizer.withDefaults())
                        .withObjectPostProcessor(introspectionFailureHandling(exceptionResolver)))
                // Sem sessão: cada requisição traz o seu token e é conferida do zero.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Sem cookie de sessão, não há o que o CSRF proteger.
                .csrf(AbstractHttpConfigurer::disable);

        return http.build();
    }

    // O padrão do Spring Security, mais o tempo limite.
    @Bean
    OpaqueTokenIntrospector opaqueTokenIntrospector(OAuth2ResourceServerProperties properties) {
        OAuth2ResourceServerProperties.Opaquetoken settings = properties.getOpaquetoken();

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
        requestFactory.setReadTimeout(READ_TIMEOUT);

        RestTemplate restTemplate = new RestTemplate(requestFactory);
        // client_secret_basic: id e segredo vão codificados no cabeçalho.
        restTemplate.getInterceptors().add(new BasicAuthenticationInterceptor(
                URLEncoder.encode(settings.getClientId(), StandardCharsets.UTF_8),
                URLEncoder.encode(settings.getClientSecret(), StandardCharsets.UTF_8)));
        return new SpringOpaqueTokenIntrospector(settings.getIntrospectionUri(), restTemplate);
    }

    // O Spring Security não tem uma opção direta para isso: ajusta o filtro que lê o token.
    private static ObjectPostProcessor<BearerTokenAuthenticationFilter> introspectionFailureHandling(
            HandlerExceptionResolver exceptionResolver) {
        // Classe anônima, e não lambda: o Spring precisa ler o tipo do filtro.
        return new ObjectPostProcessor<>() {
            @Override
            public <O extends BearerTokenAuthenticationFilter> O postProcess(O filter) {
                filter.setAuthenticationFailureHandler(new IntrospectionFailureHandler(exceptionResolver));
                return filter;
            }
        };
    }
}
