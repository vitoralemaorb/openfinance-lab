package io.github.vitoralemaorb.authserver.consent;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Confere os escopos do pedido de autorização, no lugar do validador padrão: exige exatamente um
 * consent:{consentId} e só os escopos que esse consentimento dá.
 * Roda antes do login e de novo depois dele. Não confere o CPF: antes do login, ainda não há cliente.
 */
@Component
public class ConsentScopeValidator implements Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> {

    static final String CONSENT_SCOPE_PREFIX = "consent:";

    private static final String ERROR_URI = "https://datatracker.ietf.org/doc/html/rfc6749#section-4.1.2.1";

    private final ConsentService consentService;

    public ConsentScopeValidator(ConsentService consentService) {
        this.consentService = consentService;
    }

    @Override
    public void accept(OAuth2AuthorizationCodeRequestAuthenticationContext context) {
        OAuth2AuthorizationCodeRequestAuthenticationToken request = context.getAuthentication();
        RegisteredClient client = context.getRegisteredClient();

        if (!isValid(request.getScopes(), client)) {
            throw invalidScope(request, client);
        }
    }

    private boolean isValid(Set<String> requestedScopes, RegisteredClient client) {
        Optional<String> consentId = findConsentId(requestedScopes);
        if (consentId.isEmpty()) {
            return false;
        }

        // Os outros escopos continuam precisando estar no cadastro do client, como no validador padrão.
        Set<String> otherScopes = new HashSet<>(requestedScopes);
        otherScopes.remove(CONSENT_SCOPE_PREFIX + consentId.get());
        if (!client.getScopes().containsAll(otherScopes)) {
            return false;
        }

        // O openid é opcional: ele pede o login, e não dados.
        Set<String> dataScopes = new HashSet<>(otherScopes);
        dataScopes.remove(OidcScopes.OPENID);

        return consentService.findScopesToAuthorise(client.getClientId(), consentId.get())
                .filter(dataScopes::equals)
                .isPresent();
    }

    // O id do único consent: da lista. Vazio se não houver nenhum ou se houver mais de um.
    public static Optional<String> findConsentId(Set<String> scopes) {
        List<String> consentScopes = scopes.stream()
                .filter(scope -> scope.startsWith(CONSENT_SCOPE_PREFIX))
                .toList();
        return consentScopes.size() == 1
                ? Optional.of(consentScopes.getFirst().substring(CONSENT_SCOPE_PREFIX.length()))
                : Optional.empty();
    }

    // O mesmo erro do validador padrão, que não é público. Ele não diz qual regra falhou:
    // assim, a receptora não descobre que existe um consentimento de outro client.
    private static OAuth2AuthorizationCodeRequestAuthenticationException invalidScope(
            OAuth2AuthorizationCodeRequestAuthenticationToken request, RegisteredClient client) {
        // O redirect_uri já foi conferido. Se não veio no pedido, vale o do cadastro.
        String redirectUri = StringUtils.hasText(request.getRedirectUri())
                ? request.getRedirectUri()
                : client.getRedirectUris().iterator().next();

        // É por este objeto que o servidor sabe para onde redirecionar o erro.
        OAuth2AuthorizationCodeRequestAuthenticationToken failedRequest =
                new OAuth2AuthorizationCodeRequestAuthenticationToken(
                        request.getAuthorizationUri(), request.getClientId(),
                        (Authentication) request.getPrincipal(), redirectUri, request.getState(),
                        request.getScopes(), request.getAdditionalParameters());

        OAuth2Error error = new OAuth2Error(OAuth2ErrorCodes.INVALID_SCOPE, "OAuth 2.0 Parameter: scope", ERROR_URI);
        return new OAuth2AuthorizationCodeRequestAuthenticationException(error, failedRequest);
    }
}
