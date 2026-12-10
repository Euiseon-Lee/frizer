package com.euiseon.friger.api;

import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * API가 직접 정하는 오류. 서비스 예외가 상태 코드를 담지 않으므로, 사전 확인으로 확정할 수 있는
 * 경우(오래된 버전, 남은 항목이 있는 그룹 등)는 여기서 정확한 상태 코드를 붙인다.
 */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final Map<String, String> fields;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, Map.of());
    }

    public ApiException(HttpStatus status, String code, String message, Map<String, String> fields) {
        super(message);
        this.status = status;
        this.code = code;
        this.fields = Map.copyOf(fields);
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
    public Map<String, String> fields() { return fields; }
}
