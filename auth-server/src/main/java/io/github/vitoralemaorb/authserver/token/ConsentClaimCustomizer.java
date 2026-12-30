package io.github.vitoralemaorb.authserver.token;

import io.github.vitoralemaorb.authserver.consent.ConsentScopeValidator;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;

/**
 * Acrescenta o consent_id no access token: a URN do consentimento que a cliente autorizou.
 * Vem do escopo consent:{consentId}, para o banco não precisar interpretar escopo.
 */
public class ConsentClaimCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

    static final String CONSENT_ID_CLAIM = "consent_id";

    @Override
    public void customize(JwtEncodingContext context) {
        // Só o access token vai aos bancos; o id_token não precisa do consentimento.
        if (!OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
            return;
        }

        // Sem o escopo consent:, como no client_credentials, o token sai sem o claim.
        ConsentScopeValidator.findConsentId(context.getAuthorizedScopes())
                .ifPresent(consentId -> context.getClaims().claim(CONSENT_ID_CLAIM, consentId));
    }
}
