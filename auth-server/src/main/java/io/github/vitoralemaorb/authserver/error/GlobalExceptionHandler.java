package io.github.vitoralemaorb.authserver.error;

import io.github.vitoralemaorb.authserver.consent.ConsentErrorCode;
import io.github.vitoralemaorb.authserver.consent.ConsentNotFoundException;
import io.github.vitoralemaorb.authserver.consent.InvalidConsentException;
import io.github.vitoralemaorb.authserver.consent.InvalidConsentStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.stream.Collectors;

/** Transforma as exceções da API em respostas de erro no formato ProblemDetail (RFC 9457). */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ConsentNotFoundException.class)
    public ProblemDetail handleConsentNotFound(ConsentNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Consentimento não encontrado", ex.getMessage());
    }

    // O code é o do Open Finance Brasil: a receptora decide o que fazer por ele, e não pelo texto.
    @ExceptionHandler(InvalidConsentException.class)
    public ProblemDetail handleInvalidConsent(InvalidConsentException ex) {
        ProblemDetail problem = problem(HttpStatus.UNPROCESSABLE_CONTENT, "Consentimento inválido", ex.getMessage());
        problem.setProperty("code", ex.getCode());
        return problem;
    }

    // Na API, só a revogação lança esta exceção, e só quando o consentimento já está REJECTED.
    // A decisão na tela também pode lançá-la, mas não chega aqui: o ConsentDecisionCustomizer a trata.
    @ExceptionHandler(InvalidConsentStatusException.class)
    public ProblemDetail handleInvalidConsentStatus(InvalidConsentStatusException ex) {
        ProblemDetail problem = problem(HttpStatus.UNPROCESSABLE_CONTENT, "Consentimento já rejeitado", ex.getMessage());
        problem.setProperty("code", ConsentErrorCode.CONSENTIMENTO_EM_STATUS_REJEITADO);
        return problem;
    }

    // Trava otimista (@Version): outra requisição mudou o mesmo consentimento primeiro.
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleConcurrentUpdate(OptimisticLockingFailureException ex) {
        return problem(HttpStatus.CONFLICT, "Consentimento alterado ao mesmo tempo",
                "Outra requisição acabou de mudar este consentimento. Tente de novo.");
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex) {
        log.error("Erro inesperado ao processar requisição", ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Erro interno",
                "Ocorreu um erro inesperado. Tente novamente mais tarde.");
    }

    // O Spring já responde 400 aqui, mas em inglês e sem dizer quais campos faltam.
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String fields = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getField)
                .distinct()
                .sorted()
                .collect(Collectors.joining(", "));
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Requisição inválida",
                "Campos obrigatórios ausentes ou vazios: " + fields + ".");
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    // JSON malformado ou um valor que não existe, como uma permissão desconhecida.
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Requisição inválida",
                "O corpo não é um JSON válido ou tem um valor que a API não aceita.");
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
