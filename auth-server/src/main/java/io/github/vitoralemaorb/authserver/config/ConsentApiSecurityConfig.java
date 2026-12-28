package io.github.vitoralemaorb.authserver.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;

import static org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority;
import static org.springframework.security.authorization.AuthorizationManagers.allOf;

/**
 * Cadeia 2: a API de consentimentos, chamada pela receptora com token, sem navegador.
 * Fica separada do {@link SecurityConfig} para o @WebMvcTest importar só esta cadeia.
 */
@Configuration(proxyBeanMethods = false)
public class ConsentApiSecurityConfig {

    @Bean
    @Order(2)
    SecurityFilterChain consentApiSecurityFilterChain(HttpSecurity http) {
        http
                .securityMatcher("/open-banking/**")
                // Duas exigências: o escopo consents e um token da própria receptora, e não de uma usuária.
                .authorizeHttpRequests(auth -> auth.anyRequest().access(allOf(
                        hasAuthority("SCOPE_consents"),
                        (authentication, context) -> new AuthorizationDecision(isFromTheClientItself(authentication.get())))))
                // Confere o JWT com as chaves do próprio auth-server, sem chamada de rede.
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
                // Sem sessão: cada requisição traz o seu token e é conferida do zero.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Sem cookie de sessão, não há o que o CSRF proteger.
                .csrf(AbstractHttpConfigurer::disable);

        return http.build();
    }

    // O aud é sempre o client que pediu o token. No client_credentials, o sub também é o client;
    // num token de usuária, o sub é ela. Na falta de um dos dois, recusa.
    private static boolean isFromTheClientItself(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken token)) {
            return false;
        }
        Jwt jwt = token.getToken();
        return jwt.getSubject() != null
                && jwt.getAudience() != null
                && jwt.getAudience().contains(jwt.getSubject());
    }
}
