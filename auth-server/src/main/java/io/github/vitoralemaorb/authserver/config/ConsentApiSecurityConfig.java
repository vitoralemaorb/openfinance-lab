package io.github.vitoralemaorb.authserver.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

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
                .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority("SCOPE_consents"))
                // Confere o JWT com as chaves do próprio auth-server, sem chamada de rede.
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
                // Sem sessão: cada requisição traz o seu token e é conferida do zero.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Sem cookie de sessão, não há o que o CSRF proteger.
                .csrf(AbstractHttpConfigurer::disable);

        return http.build();
    }
}
