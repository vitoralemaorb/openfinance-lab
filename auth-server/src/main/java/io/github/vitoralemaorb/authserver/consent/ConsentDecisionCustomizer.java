package io.github.vitoralemaorb.authserver.consent;

import io.github.vitoralemaorb.authserver.user.AppUser;
import io.github.vitoralemaorb.authserver.user.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationConsentAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationConsentAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Grava a decisão da cliente quando ela clica em Autorizar ou Recusar, antes de o servidor gerar o code.
 * Confere tudo de novo, porque alguém pode montar o POST sem passar pela tela.
 */
@Component
public class ConsentDecisionCustomizer implements Consumer<OAuth2AuthorizationConsentAuthenticationContext> {

    private static final Logger log = LoggerFactory.getLogger(ConsentDecisionCustomizer.class);

    private final ConsentService consentService;
    private final AppUserRepository appUserRepository;

    public ConsentDecisionCustomizer(ConsentService consentService, AppUserRepository appUserRepository) {
        this.consentService = consentService;
        this.appUserRepository = appUserRepository;
    }

    @Override
    public void accept(OAuth2AuthorizationConsentAuthenticationContext context) {
        OAuth2AuthorizationConsentAuthenticationToken submission = context.getAuthentication();
        Set<String> requestedScopes = context.getAuthorizationRequest().getScopes();

        // Só o que veio no clique. O servidor soma os escopos que a cliente aprovou em pedidos anteriores,
        // e por essa soma uma recusa pareceria uma autorização.
        boolean approved = approvesEverything(submission.getScopes(), requestedScopes);

        if (!isAuthorised(context.getRegisteredClient().getClientId(), requestedScopes,
                (Authentication) submission.getPrincipal(), approved)) {
            // Sem nenhum escopo, o próprio servidor responde access_denied à receptora.
            context.getAuthorizationConsent().authorities(Set::clear);
        }
    }

    // Tudo ou nada: um envio parcial conta como recusa. O openid não entra: o servidor o acrescenta sozinho.
    private static boolean approvesEverything(Set<String> submittedScopes, Set<String> requestedScopes) {
        Set<String> requiredScopes = new HashSet<>(requestedScopes);
        requiredScopes.remove(OidcScopes.OPENID);
        return submittedScopes.containsAll(requiredScopes);
    }

    private boolean isAuthorised(String clientId, Set<String> requestedScopes, Authentication customer,
                                 boolean approved) {
        // O validador já garantiu que o pedido tem exatamente um consent:.
        String consentId = ConsentScopeValidator.findConsentId(requestedScopes).orElseThrow();
        // Sem usuário, o CPF fica null: não confere com nenhum consentimento, e o service recusa.
        String cpf = appUserRepository.findByUsername(customer.getName()).map(AppUser::getCpf).orElse(null);

        try {
            return consentService.decide(clientId, consentId, cpf, approved) == ConsentStatus.AUTHORISED;
        } catch (InvalidConsentStatusException | ConsentNotFoundException | OptimisticLockingFailureException ex) {
            // Já decidido, revogado ou vencido entre a tela e o clique. O consentimento fica como está.
            log.info("Decisão não aceita para o consentimento {}: {}", consentId, ex.getMessage());
            return false;
        }
    }
}
