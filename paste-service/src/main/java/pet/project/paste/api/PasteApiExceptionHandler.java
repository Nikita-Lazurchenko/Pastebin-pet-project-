package pet.project.paste.api;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pet.project.paste.exception.EmailDeliveryException;
import pet.project.paste.exception.InvalidTwoFactorException;
import pet.project.paste.exception.PasteNotFoundException;
import pet.project.paste.exception.PrivatePasteAccessException;
import pet.project.paste.exception.TwoFactorRequiredException;

@Slf4j
@RestControllerAdvice
public class PasteApiExceptionHandler {

    @ExceptionHandler(PasteNotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(PasteNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiError("PASTE_NOT_FOUND", e.getMessage()));
    }

    @ExceptionHandler(PrivatePasteAccessException.class)
    public ResponseEntity<ApiError> handlePrivate(PrivatePasteAccessException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ApiError("PRIVATE_PASTE", e.getMessage()));
    }

    @ExceptionHandler(TwoFactorRequiredException.class)
    public ResponseEntity<ApiError> handleTwoFactorRequired(TwoFactorRequiredException e) {
        return ResponseEntity.status(HttpStatus.PRECONDITION_REQUIRED)
                .body(new ApiError("TWO_FACTOR_REQUIRED", e.getMessage()));
    }

    @ExceptionHandler(InvalidTwoFactorException.class)
    public ResponseEntity<ApiError> handleInvalidTwoFactor(InvalidTwoFactorException e) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ApiError("INVALID_TWO_FACTOR", e.getMessage()));
    }

    @ExceptionHandler(EmailDeliveryException.class)
    public ResponseEntity<ApiError> handleEmailDelivery(EmailDeliveryException e) {
        log.warn("Paste access email could not be sent: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ApiError("EMAIL_SEND_FAILED", e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> handleBadRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest()
                .body(new ApiError("INVALID_REQUEST", e.getMessage()));
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ApiError> handleUnexpected(RuntimeException e) {
        log.error("Unexpected paste service error", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiError("INTERNAL_ERROR", "Paste service error"));
    }
}
