package com.pdk.job.controller;

import java.util.Map;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.*;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(ApiExceptionHandler.class);
    @ExceptionHandler(Exception.class)
    ProblemDetail handle(Exception e) {
        if (e instanceof ApiFailure failure) {
            return problem(failure.status(), failure.code(), failure.getMessage());
        }
        if (e instanceof MethodArgumentNotValidException validation) {
            ProblemDetail detail = problem(400, "invalid_fields", "Check the request fields.");
            detail.setProperty("errors", validation.getBindingResult().getFieldErrors().stream()
                    .map(error -> Map.of("field", error.getField(), "message", error.getField().equals("replySharingConsent") ? "Explicit reply-sharing consent is required" : "Invalid or missing value"))
                    .distinct().toList());
            return detail;
        }
        if (e instanceof MaxUploadSizeExceededException) {
            return problem(413, "upload_too_large", "The resume or multipart request exceeds its size limit.");
        }
        if (e instanceof HttpMediaTypeNotSupportedException || e instanceof InvalidMediaTypeException) {
            return problem(415, "unsupported_media_type", "Use a supported request and part media type.");
        }
        if (e instanceof HttpMessageNotReadableException || e instanceof MissingServletRequestPartException
                || e instanceof MethodArgumentTypeMismatchException || e instanceof MultipartException) {
            return problem(400, "invalid_request", "The request or required parts are malformed.");
        }
        if (e instanceof ErrorResponse response) {
            return problem(response.getStatusCode().value(), "request_failed", "The request could not be processed.");
        }
        LOGGER.error("Unexpected API failure: {}", e.getClass().getSimpleName());
        return problem(500, "internal_error", "The request could not be completed.");
    }

    private ProblemDetail problem(int status, String code, String message) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), message);
        detail.setProperty("code", code);
        return detail;
    }
}
