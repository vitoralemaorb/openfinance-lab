package io.github.vitoralemaorb.authserver.token;

import io.github.vitoralemaorb.authserver.consent.ConsentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenIntrospection;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenIntrospectionAuthenticationToken;

/**
 * Acrescenta o consentimento à resposta da introspecção: um token no prazo só continua ativo se o
 * consentimento dele também valer. É assim que a revogação chega aos bancos.
 * Não é um bean: o Spring Security poderia usá-lo também no login.
 */
public class ConsentAwareIntrospectionProvider implements AuthenticationProvider {

    private static final Logger log = LoggerFactory.getLogger(ConsentAwareIntrospectionProvider.class);

    private final AuthenticationProvider delegate;
    private final ConsentService consentService;

    public ConsentAwareIntrospectionProvider(AuthenticationProvider delegate, ConsentService consentService) {
        this.delegate = delegate;
        this.consentService = consentService;
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        // O provider padrão decide primeiro: token desconhecido, vencido ou invalidado já sai inativo daqui.
        Authentication result = delegate.authenticate(authentication);
        if (!(result instanceof OAuth2TokenIntrospectionAuthenticationToken introspection)
                || !introspection.getTokenClaims().isActive()) {
            return result;
        }

        // Sem consent_id, como no client_credentials, não há consentimento a conferir.
        OAuth2TokenIntrospection claims = introspection.getTokenClaims();
        String consentId = claims.getClaimAsString(ConsentClaimCustomizer.CONSENT_ID_CLAIM);
        if (consentId == null || isConsentActive(claims.getClientId(), consentId)) {
            return result;
        }

        // Uma resposta nova, só com active: false: quem pergunta não descobre nada sobre o token.
        return new OAuth2TokenIntrospectionAuthenticationToken(introspection.getToken(),
                (Authentication) introspection.getPrincipal(), OAuth2TokenIntrospection.builder().build());
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return delegate.supports(authentication);
    }

    // O clientId é o da receptora que recebeu o token, e não o do banco que está perguntando.
    private boolean isConsentActive(String clientId, String consentId) {
        try {
            return consentService.isActive(clientId, consentId);
        } catch (OptimisticLockingFailureException ex) {
            // Outra requisição mudou o consentimento ao mesmo tempo. De AUTHORISED, ele só vai para REJECTED.
            log.info("Consentimento {} mudou durante a introspecção: {}", consentId, ex.getMessage());
            return false;
        }
    }
}
