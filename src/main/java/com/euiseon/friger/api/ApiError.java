package com.euiseon.friger.api;

import java.util.Map;

/**
 * /api/v1의 단일 오류 본문. code는 클라이언트가 분기하는 값이고, message는 사람이 읽는 한국어,
 * fields는 폼 필드 이름별 메시지다(화면 폼과 같은 이름을 쓴다).
 */
public record ApiError(String code, String message, Map<String, String> fields) {
    public ApiError {
        fields = fields == null ? Map.of() : Map.copyOf(fields);
    }

    public static ApiError of(String code, String message) {
        return new ApiError(code, message, Map.of());
    }
}
