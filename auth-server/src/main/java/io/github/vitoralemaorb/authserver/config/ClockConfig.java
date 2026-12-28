package io.github.vitoralemaorb.authserver.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * O relógio da aplicação. Quem precisa da hora recebe este bean em vez de chamar Instant.now():
 * assim os testes trocam o relógio por um Clock.fixed e escolhem que horas são.
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
