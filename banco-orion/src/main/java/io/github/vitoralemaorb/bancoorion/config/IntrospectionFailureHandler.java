package io.github.vitoralemaorb.bancoorion.config;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;

/**
 * Separa as duas falhas da introspecção: token recusado é 401; auth-server sem resposta é 503.
 * Sem esta classe, as duas virariam 401, e a receptora acharia que o problema é o token.
 * A falha acontece no filtro, antes dos controllers: por isso é entregue ao GlobalExceptionHandler por aqui.
 */
public class IntrospectionFailureHandler implements AuthenticationFailureHandler {

    private final AuthenticationEntryPoint unauthorized = new BearerTokenAuthenticationEntryPoint();
    private final HandlerExceptionResolver exceptionResolver;

    public IntrospectionFailureHandler(HandlerExceptionResolver exceptionResolver) {
        this.exceptionResolver = exceptionResolver;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException, ServletException {
        if (!(exception instanceof AuthenticationServiceException)) {
            unauthorized.commence(request, response, exception);
            return;
        }
        // Sem quem trate, a exceção segue: a resposta nunca pode virar um 200 vazio.
        if (exceptionResolver.resolveException(request, response, null, exception) == null) {
            throw exception;
        }
    }
}
