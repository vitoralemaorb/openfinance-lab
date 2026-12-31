package io.github.vitoralemaorb.bancoorion.error;

import io.github.vitoralemaorb.bancoorion.account.AccountNotFoundException;
import io.github.vitoralemaorb.bancoorion.consent.MissingConsentException;
import io.github.vitoralemaorb.bancoorion.customer.MissingCustomerIdentityException;
import io.github.vitoralemaorb.bancoorion.transaction.InvalidPeriodException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AccountNotFoundException.class)
    public ProblemDetail handleAccountNotFound(AccountNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND,
                ex.getMessage());
        problem.setTitle("Conta não encontrada");
        return problem;
    }

    @ExceptionHandler(MissingCustomerIdentityException.class)
    public ProblemDetail handleMissingCustomerIdentity(MissingCustomerIdentityException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.FORBIDDEN,
                ex.getMessage());
        problem.setTitle("Cliente não identificada");
        return problem;
    }

    @ExceptionHandler(MissingConsentException.class)
    public ProblemDetail handleMissingConsent(MissingConsentException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.FORBIDDEN,
                ex.getMessage());
        problem.setTitle("Consentimento não identificado");
        return problem;
    }

    // Chega aqui pelo IntrospectionFailureHandler. O motivo fica só no log: a receptora não vê detalhes internos.
    @ExceptionHandler(AuthenticationServiceException.class)
    public ProblemDetail handleIntrospectionFailure(AuthenticationServiceException ex) {
        log.error("Falha na introspecção do token no auth-server", ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Não foi possível validar o token de acesso agora. Tente novamente mais tarde.");
        problem.setTitle("Serviço de autorização indisponível");
        return problem;
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex) {
        log.error("Erro inesperado ao processar requisição", ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Ocorreu um erro inesperado. Tente novamente mais tarde.");
        problem.setTitle("Erro interno");
        return problem;
    }

    @ExceptionHandler(InvalidPeriodException.class)
    public ProblemDetail handleInvalidPeriod(InvalidPeriodException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                ex.getMessage());
        problem.setTitle("Período inválido");
        return problem;
    }

}
