package com.fraudarena.common;

import com.fraudarena.account.AccountNotFoundException;
import com.fraudarena.transaction.IdempotencyConflictException;
import com.fraudarena.transaction.SelfTransferException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.Map;

@RestControllerAdvice
@Slf4j
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(AccountNotFoundException.class)
    ProblemDetail accountNotFound(AccountNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", exception.getMessage());
    }

    @ExceptionHandler(SelfTransferException.class)
    ProblemDetail selfTransfer(SelfTransferException exception) {
        return problem(HttpStatus.BAD_REQUEST, "SELF_TRANSFER", exception.getMessage());
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    ProblemDetail duplicateKey(IdempotencyConflictException exception) {
        return problem(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT", exception.getMessage());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail integrityError(DataIntegrityViolationException exception) {
        log.atError().addKeyValue("errorType", exception.getClass().getSimpleName())
                .log("A database write violated an integrity constraint");
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "DATABASE_WRITE_FAILED", "The database write failed.");
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException exception, HttpHeaders headers, HttpStatusCode status,
            WebRequest request) {
        var error = problem(status, "VALIDATION_FAILED", "One or more request fields are invalid.");
        var fields = exception.getBindingResult().getFieldErrors().stream()
                .map(field -> Map.of("field", field.getField(), "message", field.getDefaultMessage()))
                .toList();
        error.setProperty("errors", fields);
        return handleExceptionInternal(exception, error, headers, status, request);
    }

    private ProblemDetail problem(HttpStatusCode status, String code, String description) {
        var error = ProblemDetail.forStatusAndDetail(status, description);
        error.setProperty("code", code);
        return error;
    }
}
