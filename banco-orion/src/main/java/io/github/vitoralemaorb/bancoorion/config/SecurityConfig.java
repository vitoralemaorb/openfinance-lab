package io.github.vitoralemaorb.bancoorion.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // As regras são lidas de cima para baixo: vale a primeira que combinar.
                .authorizeHttpRequests(auth -> auth
                        // O Swagger fica aberto: é onde se cola o token. As chamadas continuam exigindo token.
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        // Só o health do Actuator fica aberto: o resto mostra detalhes internos.
                        .requestMatchers("/actuator/health").permitAll()
                        .anyRequest().authenticated())
                // Confere o JWT de cada requisição com as chaves do issuer-uri.
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
                // Sem sessão: cada requisição traz o seu token e é conferida do zero.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Sem cookie de sessão, não há o que o CSRF proteger.
                .csrf(AbstractHttpConfigurer::disable);

        return http.build();
    }
}
