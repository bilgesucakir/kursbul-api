package com.kursbul.api.exception;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Turns every failure into the same JSON body. Messages are fixed texts: request values (emails, passwords,
 * codes, tokens) are never echoed back and never logged.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> handleApi(ApiException ex) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(ex.getStatus()).contentType(MediaType.APPLICATION_JSON);
        if (ex.getRetryAfterSeconds() != null) {
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()));
        }
        return builder.body(new ApiError(ex.getCode(), ex.getMessage(), ex.getDetails()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HandlerMethodValidationException.class, ConstraintViolationException.class})
    ResponseEntity<ApiError> handleValidation(Exception ex) {
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "The request is not valid. Check the fields and try again.");
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    ResponseEntity<ApiError> handleUnreadable(Exception ex) {
        // Includes unknown JSON properties, wrong types and bad enum values (for example accountType ADMIN).
        return build(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "The request could not be read.");
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    ResponseEntity<ApiError> handleTooBig(org.springframework.web.multipart.MaxUploadSizeExceededException ex) {
        // The multipart limit of the container (10 MB per file, doc 25); the service checks the same limit again.
        return build(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "The file is too big. The most is 10 MB.");
    }

    @ExceptionHandler({org.springframework.web.multipart.support.MissingServletRequestPartException.class})
    ResponseEntity<ApiError> handleMissingPart(Exception ex) {
        return build(HttpStatus.BAD_REQUEST, "FILE_REQUIRED", "Send the picture in the multipart field \"file\".");
    }

    @ExceptionHandler(org.springframework.web.multipart.MultipartException.class)
    ResponseEntity<ApiError> handleMultipart(org.springframework.web.multipart.MultipartException ex) {
        return build(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "The upload could not be read.");
    }

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    ResponseEntity<ApiError> handleDenied(org.springframework.security.access.AccessDeniedException ex) {
        // Thrown by method security (@PreAuthorize) inside controllers.
        return build(HttpStatus.FORBIDDEN, "FORBIDDEN", "You are not allowed to do this.");
    }

    @ExceptionHandler(org.springframework.security.core.AuthenticationException.class)
    ResponseEntity<ApiError> handleUnauthenticated(org.springframework.security.core.AuthenticationException ex) {
        return build(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication is required.");
    }


    @ExceptionHandler(org.springframework.orm.ObjectOptimisticLockingFailureException.class)
    ResponseEntity<ApiError> handleStale(org.springframework.orm.ObjectOptimisticLockingFailureException ex) {
        // Two writers raced on the same row (the version check in the service catches the usual case first).
        return build(HttpStatus.CONFLICT, "STALE_VERSION", "Someone else changed this. Reload it and try again.");
    }
    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiError> handleNotFound(NoResourceFoundException ex) {
        return build(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found.");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiError> handleMethod(HttpRequestMethodNotSupportedException ex) {
        return build(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "This method is not allowed here.");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiError> handleMediaType(HttpMediaTypeNotSupportedException ex) {
        return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "Send the request in the format this route takes: JSON, or multipart/form-data for picture uploads.");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> handleOther(Exception ex) {
        // Log the type and the first frame only: messages of database exceptions can contain row values.
        StackTraceElement[] trace = ex.getStackTrace();
        log.error("Unhandled {} at {}", ex.getClass().getName(), trace.length > 0 ? trace[0] : "unknown");
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Something went wrong.");
    }

    private static ResponseEntity<ApiError> build(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(new ApiError(code, message));
    }
}
