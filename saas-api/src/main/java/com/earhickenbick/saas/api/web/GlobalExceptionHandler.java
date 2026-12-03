package com.earhickenbick.saas.api.web;

import com.earhickenbick.saas.core.exception.SaasDomainException;
import com.earhickenbick.saas.core.exception.SaasExceptions.DuplicateResourceException;
import com.earhickenbick.saas.core.exception.SaasExceptions.ForbiddenOperationException;
import com.earhickenbick.saas.core.exception.SaasExceptions.InvalidCredentialsException;
import com.earhickenbick.saas.core.exception.SaasExceptions.InvalidTokenException;
import com.earhickenbick.saas.core.exception.SaasExceptions.OptimisticConflictException;
import com.earhickenbick.saas.core.exception.SaasExceptions.QuotaExceededException;
import com.earhickenbick.saas.core.exception.SaasExceptions.RateLimitExceededException;
import com.earhickenbick.saas.core.exception.SaasExceptions.ResourceNotFoundException;
import com.earhickenbick.saas.core.exception.SaasExceptions.TenantIsolationViolationException;
import com.earhickenbick.saas.core.exception.SaasExceptions.ValidationDomainException;
import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler({InvalidCredentialsException.class, InvalidTokenException.class})
    public ProblemDetail handleUnauthorized(SaasDomainException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.UNAUTHORIZED, "Unauthorized", ex.getMessage(), ex.errorCode(), request);
    }

    @ExceptionHandler({ForbiddenOperationException.class, TenantIsolationViolationException.class})
    public ProblemDetail handleForbidden(SaasDomainException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.FORBIDDEN, "Forbidden", ex.getMessage(), ex.errorCode(), request);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleNotFound(ResourceNotFoundException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.NOT_FOUND, "Not Found", ex.getMessage(), ex.errorCode(), request);
    }

    @ExceptionHandler({DuplicateResourceException.class, OptimisticConflictException.class})
    public ProblemDetail handleConflict(SaasDomainException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.CONFLICT, "Conflict", ex.getMessage(), ex.errorCode(), request);
    }

    @ExceptionHandler({ObjectOptimisticLockingFailureException.class, OptimisticLockException.class})
    public ProblemDetail handleJpaOptimisticLock(Exception ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.CONFLICT, "Conflict", "Resource was modified concurrently; reload and retry", "OPTIMISTIC_CONFLICT", request);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.CONFLICT, "Conflict", "Resource violates a uniqueness or integrity constraint", "DATA_INTEGRITY_CONFLICT", request);
    }

    @ExceptionHandler(QuotaExceededException.class)
    public ProblemDetail handleQuotaExceeded(QuotaExceededException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.UNPROCESSABLE_ENTITY, "Quota Exceeded", ex.getMessage(), ex.errorCode(), request);
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ProblemDetail> handleRateLimit(RateLimitExceededException ex, HttpServletRequest request) {
        ProblemDetail problem = buildProblem(HttpStatus.TOO_MANY_REQUESTS, "Too Many Requests", ex.getMessage(), ex.errorCode(), request);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.retryAfterSeconds()))
                .body(problem);
    }

    @ExceptionHandler(ValidationDomainException.class)
    public ProblemDetail handleValidationDomain(ValidationDomainException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.BAD_REQUEST, "Bad Request", ex.getMessage(), ex.errorCode(), request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.BAD_REQUEST, "Bad Request", "Invalid parameter value for '" + ex.getName() + "'", "INVALID_PARAMETER", request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Request validation failed");
        problem.setTitle("Validation Error");
        problem.setType(URI.create("https://saas-api.local/errors/validation_error"));
        problem.setProperty("errorCode", "VALIDATION_ERROR");
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
        }
        problem.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Malformed JSON or invalid field type");
        problem.setTitle("Bad Request");
        problem.setType(URI.create("https://saas-api.local/errors/malformed_json"));
        problem.setProperty("errorCode", "MALFORMED_JSON");
        return ResponseEntity.badRequest().body(problem);
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), ex);
        return buildProblem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error", "Unexpected server error", "INTERNAL_ERROR", request);
    }

    private ProblemDetail buildProblem(HttpStatus status, String title, String detail, String errorCode, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setType(URI.create("https://saas-api.local/errors/" + errorCode.toLowerCase()));
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("errorCode", errorCode);
        return problem;
    }
}
