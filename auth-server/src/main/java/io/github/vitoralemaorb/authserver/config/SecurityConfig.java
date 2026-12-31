package io.github.vitoralemaorb.authserver.config;

import io.github.vitoralemaorb.authserver.consent.ConsentDecisionCustomizer;
import io.github.vitoralemaorb.authserver.consent.ConsentScopeValidator;
import io.github.vitoralemaorb.authserver.consent.ConsentService;
import io.github.vitoralemaorb.authserver.token.ConsentAwareIntrospectionProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationValidator;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationConsentAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenIntrospectionAuthenticationProvider;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;

import java.util.List;
import java.util.Set;

/**
 * Cadeias 1 (servidor de autorização) e 3 (padrão, com login). A 2, da API de consentimentos,
 * fica em {@link ConsentApiSecurityConfig}. Cada requisição usa só a primeira que combinar.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    // Cadeia 1: só os endpoints do servidor de autorização (/oauth2/**, discovery, /userinfo).
    @Bean
    @Order(1)
    SecurityFilterChain authorizationServerSecurityFilterChain(HttpSecurity http,
                                                               ConsentScopeValidator consentScopeValidator,
                                                               ConsentDecisionCustomizer consentDecisionCustomizer,
                                                               ConsentService consentService) {
        // Só o navegador (text/html) vai para o /login; os outros recebem o erro direto.
        MediaTypeRequestMatcher browser = new MediaTypeRequestMatcher(MediaType.TEXT_HTML);
        browser.setIgnoredMediaTypes(Set.of(MediaType.ALL));

        http
                .oauth2AuthorizationServer(server -> {
                    http.securityMatcher(server.getEndpointsMatcher());
                    // Sem o OIDC, não há id_token, /userinfo nem o discovery do OpenID.
                    server.oidc(Customizer.withDefaults());
                    // O pedido de autorização passa a exigir um consentimento.
                    server.authorizationEndpoint(endpoint -> endpoint
                            // A nossa tela (ConsentPageController), no lugar da padrão com caixas.
                            .consentPage("/oauth2/consent")
                            .authenticationProviders(providers -> useConsentRules(
                                    providers, consentScopeValidator, consentDecisionCustomizer)));
                    // A resposta ao banco passa a considerar o consentimento do token.
                    server.tokenIntrospectionEndpoint(endpoint -> endpoint
                            .authenticationProviders(providers -> addConsentCheck(providers, consentService)));
                })
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                // O /userinfo recebe o access token que este mesmo servidor emitiu.
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
                .exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
                        new LoginUrlAuthenticationEntryPoint("/login"), browser));

        return http.build();
    }

    // No pedido, troca só a conferência dos escopos. A do redirect_uri continua a padrão e vem antes:
    // um erro nunca é redirecionado para um endereço que não foi conferido.
    // No clique da cliente, grava a decisão no consentimento.
    private static void useConsentRules(List<AuthenticationProvider> providers,
                                        ConsentScopeValidator consentScopeValidator,
                                        ConsentDecisionCustomizer consentDecisionCustomizer) {
        for (AuthenticationProvider provider : providers) {
            if (provider instanceof OAuth2AuthorizationCodeRequestAuthenticationProvider codeRequestProvider) {
                codeRequestProvider.setAuthenticationValidator(
                        OAuth2AuthorizationCodeRequestAuthenticationValidator.DEFAULT_REDIRECT_URI_VALIDATOR
                                .andThen(consentScopeValidator));
            } else if (provider instanceof OAuth2AuthorizationConsentAuthenticationProvider consentProvider) {
                consentProvider.setAuthorizationConsentCustomizer(consentDecisionCustomizer);
            }
        }
    }

    // Embrulha o provider padrão da introspecção, que continua conferindo o token.
    private static void addConsentCheck(List<AuthenticationProvider> providers, ConsentService consentService) {
        providers.replaceAll(provider -> provider instanceof OAuth2TokenIntrospectionAuthenticationProvider
                ? new ConsentAwareIntrospectionProvider(provider, consentService)
                : provider);
    }

    // Cadeia 3: tudo o que sobrou. Sem securityMatcher, combina com qualquer rota: por isso é a última.
    @Bean
    @Order(3)
    SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http) {
        http
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .formLogin(Customizer.withDefaults());

        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
