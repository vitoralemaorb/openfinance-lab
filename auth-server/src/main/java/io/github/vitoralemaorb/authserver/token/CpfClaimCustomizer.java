package io.github.vitoralemaorb.authserver.token;

import io.github.vitoralemaorb.authserver.user.AppUserRepository;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.stereotype.Component;

/**
 * Acrescenta o CPF do usuário no access token. É por ele que os bancos acham a cliente.
 * Roda antes da assinatura: o CPF fica protegido por ela.
 */
@Component
public class CpfClaimCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

    static final String CPF_CLAIM = "cpf";

    private final AppUserRepository appUserRepository;

    public CpfClaimCustomizer(AppUserRepository appUserRepository) {
        this.appUserRepository = appUserRepository;
    }

    @Override
    public void customize(JwtEncodingContext context) {
        // Só o access token vai aos bancos; o id_token não precisa do CPF.
        if (!OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
            return;
        }

        String username = context.getPrincipal().getName();

        // Usuário não encontrado: o token sai sem CPF, e o banco recusa.
        appUserRepository.findByUsername(username)
                .ifPresent(user -> context.getClaims().claim(CPF_CLAIM, user.getCpf()));
    }
}
