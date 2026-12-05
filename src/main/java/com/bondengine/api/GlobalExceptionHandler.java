package com.bondengine.api;

import com.bondengine.common.BondEngineException;
import com.bondengine.common.CalendarLoadException;
import com.bondengine.common.ElasticityException;
import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidMarketDataException;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.common.YieldNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Global exception translator producing RFC 7807 {@link ProblemDetail} responses
 * with stable machine-readable {@code errorCode} properties.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler({
        InvalidTermSheetException.class,
        InvalidMarketDataException.class,
        CalendarLoadException.class
    })
    public ProblemDetail handleDomainValidation(BondEngineException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.BAD_REQUEST, ex.getErrorCode().name(), "Invalid Domain Input",
                ex.getMessage(), request);
    }

    @ExceptionHandler(YieldNotFoundException.class)
    public ProblemDetail handleYieldNotFound(YieldNotFoundException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.UNPROCESSABLE_ENTITY, ex.getErrorCode().name(), "Yield Solver Failed",
                ex.getMessage(), request);
    }

    @ExceptionHandler(ElasticityException.class)
    public ProblemDetail handleElasticity(ElasticityException ex, HttpServletRequest request) {
        HttpStatus status = ex.getErrorCode() == ErrorCode.UNRELIABLE_ELASTICITY_FIT
                ? HttpStatus.UNPROCESSABLE_ENTITY
                : HttpStatus.BAD_REQUEST;
        return buildProblem(status, ex.getErrorCode().name(), "Elasticity Calculation Error",
                ex.getMessage(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleBeanValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        List<Map<String, String>> violations = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> Map.of(
                        "field", err.getField(),
                        "message", err.getDefaultMessage() == null ? "invalid value" : err.getDefaultMessage()))
                .toList();
        ProblemDetail problem = buildProblem(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_ERROR",
                "Request Validation Failed",
                "One or more request fields failed validation",
                request);
        problem.setProperty("violations", violations);
        return problem;
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleConstraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
        List<Map<String, String>> violations = ex.getConstraintViolations().stream()
                .map(v -> Map.of(
                        "field", v.getPropertyPath().toString(),
                        "message", v.getMessage()))
                .toList();
        ProblemDetail problem = buildProblem(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_ERROR",
                "Constraint Violation",
                "One or more request constraints were violated",
                request);
        problem.setProperty("violations", violations);
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleMalformedJson(HttpMessageNotReadableException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.BAD_REQUEST,
                "MALFORMED_REQUEST",
                "Malformed JSON Request",
                "Request body could not be parsed (check JSON syntax, dates, enums, and finite numbers)",
                request);
    }

    @ExceptionHandler(BatchSizeExceededException.class)
    public ProblemDetail handleBatchLimit(BatchSizeExceededException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.PAYLOAD_TOO_LARGE,
                "BATCH_LIMIT_EXCEEDED",
                "Batch Size Limit Exceeded",
                ex.getMessage(),
                request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.BAD_REQUEST,
                "INVALID_ARGUMENT",
                "Invalid Request Argument",
                ex.getMessage(),
                request);
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "Internal Engine Error",
                "An unexpected error occurred while processing the request",
                request);
    }

    private static ProblemDetail buildProblem(
            HttpStatus status,
            String errorCode,
            String title,
            String detail,
            HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setType(URI.create("urn:bondengine:error:" + errorCode));
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("errorCode", errorCode);
        return problem;
    }
}
