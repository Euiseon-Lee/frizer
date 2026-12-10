package com.euiseon.friger.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/** MVC에 닿지 않고 끝나는 요청(토큰 거부, API 접근 거부)도 같은 오류 본문을 쓴다. */
public final class ApiErrors {
    private ApiErrors() {}

    public static void write(HttpServletResponse response, ObjectMapper json, HttpStatus status,
                             String code, String message) throws IOException {
        if (status == HttpStatus.UNAUTHORIZED) response.setHeader("WWW-Authenticate", "Bearer realm=\"frizer\"");
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        json.writeValue(response.getOutputStream(), ApiError.of(code, message));
    }
}
