package io.github.vitoralemaorb.authserver.config;

import io.github.vitoralemaorb.authserver.token.ConsentClaimCustomizer;
import io.github.vitoralemaorb.authserver.token.CpfClaimCustomizer;
import io.github.vitoralemaorb.authserver.user.AppUserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;

/**
 * Junta os customizadores de token num bean só. O servidor de autorização procura um único:
 * se achasse dois, ignoraria ambos sem avisar, e o token sairia sem cpf e sem consent_id.
 */
@Configuration(proxyBeanMethods = false)
public class TokenCustomizerConfig {

    @Bean
    OAuth2TokenCustomizer<JwtEncodingContext> tokenCustomizer(AppUserRepository appUserRepository) {
        CpfClaimCustomizer cpf = new CpfClaimCustomizer(appUserRepository);
        ConsentClaimCustomizer consent = new ConsentClaimCustomizer();

        return context -> {
            cpf.customize(context);
            consent.customize(context);
        };
    }
}
