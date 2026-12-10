package com.euiseon.friger.api;

import com.euiseon.friger.inventory.exception.FoodNotFoundException;
import com.euiseon.friger.inventory.exception.InvalidFoodException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * /api 경로의 오류만 JSON으로 바꾼다. 화면(HTML)의 오류 처리와 CSRF 안내는 그대로 둔다.
 * 서비스 예외에는 상태 코드가 없으므로, 의미가 분명한 경우만 여기서 정한다.
 */
@RestControllerAdvice(basePackages = "com.euiseon.friger.api")
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> api(ApiException error) {
        return ResponseEntity.status(error.status())
                .body(new ApiError(error.code(), error.getMessage(), error.fields()));
    }

    /** 필드 오류는 fields로, 폼 전체 오류(빈 키)는 message로 전달한다. */
    @ExceptionHandler(InvalidFoodException.class)
    ResponseEntity<ApiError> invalid(InvalidFoodException error) {
        Map<String, String> fields = new LinkedHashMap<>(error.errors());
        String message = fields.remove("");
        return ResponseEntity.badRequest().body(new ApiError("VALIDATION_FAILED",
                message == null ? "입력 내용을 확인해줘." : message, fields));
    }

    @ExceptionHandler(FoodNotFoundException.class)
    ResponseEntity<ApiError> missing(FoodNotFoundException error) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiError.of("NOT_FOUND", "음식을 찾을 수 없습니다."));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException error) {
        return ResponseEntity.badRequest()
                .body(ApiError.of("MALFORMED_JSON", "요청 본문을 JSON으로 읽지 못했어. 형식을 확인해줘."));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiError> mismatch(MethodArgumentTypeMismatchException error) {
        return ResponseEntity.badRequest().body(new ApiError("INVALID_PARAMETER",
                error.getName() + " 값이 올바르지 않아.", Map.of(error.getName(), "허용된 값 중 하나를 보내줘.")));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<ApiError> missingParameter(MissingServletRequestParameterException error) {
        return ResponseEntity.badRequest().body(new ApiError("MISSING_PARAMETER",
                error.getParameterName() + " 값이 필요해.",
                Map.of(error.getParameterName(), "필수 값이야.")));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiError> method(HttpRequestMethodNotSupportedException error) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(ApiError.of("METHOD_NOT_ALLOWED", error.getMethod() + " 메서드는 이 경로에서 쓸 수 없어."));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiError> mediaType(HttpMediaTypeNotSupportedException error) {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(ApiError.of("UNSUPPORTED_MEDIA_TYPE", "Content-Type: application/json으로 보내줘."));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiError> noResource(NoResourceFoundException error) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiError.of("NOT_FOUND", "없는 API 경로야."));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ApiError> responseStatus(ResponseStatusException error) {
        // 서비스가 상태 코드를 직접 정한 경우(예: 없는 요리 기록 404)는 그대로 따른다.
        return ResponseEntity.status(error.getStatusCode()).body(ApiError.of(
                error.getStatusCode().is4xxClientError() ? "NOT_FOUND" : "REQUEST_FAILED",
                error.getReason() == null ? "요청을 처리할 수 없어." : error.getReason()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiError> denied(AccessDeniedException error) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiError.of("FORBIDDEN", "이 요청을 처리할 권한이 없어."));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception error) {
        log.error("API 요청 처리 실패", error);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiError.of("INTERNAL_ERROR", "서버에서 요청을 처리하지 못했어."));
    }
}
