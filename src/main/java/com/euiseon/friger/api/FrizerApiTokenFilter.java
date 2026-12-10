package com.euiseon.friger.api;

import com.euiseon.friger.account.AccountPrincipal;
import com.euiseon.friger.account.AccountService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * /api/**의 무상태 Bearer 인증.
 *
 * <p>세션을 읽지도 쓰지도 않는다. 모든 API 요청은 빈 SecurityContext에서 시작하므로,
 * 브라우저 로그인 세션이 토큰을 대신할 수 없고(따라서 /api/**는 CSRF의 대상이 될 수 없다)
 * API 호출이 세션을 만들지도 않는다.
 *
 * <p>principal은 DB에서 읽은 AccountPrincipal이므로 {@code CurrentUser}와 모든 소유권 검사가
 * 화면과 똑같이 동작한다.
 *
 * <p>{@code FRIZER_API_TOKEN}이 비어 있으면 API는 닫힌 상태이며 모든 /api/** 요청을 401로 거절한다.
 */
public final class FrizerApiTokenFilter extends OncePerRequestFilter {
    private static final String PATH_PREFIX = "/api";
    private static final String BEARER_PREFIX = "Bearer ";

    private final AccountService accounts;
    private final String apiUser;
    private final String apiToken;
    private final ObjectMapper json;

    public FrizerApiTokenFilter(AccountService accounts, String apiUser, String apiToken, ObjectMapper json) {
        this.accounts = accounts;
        this.apiUser = apiUser == null || apiUser.isBlank() ? "frizer" : apiUser.strip();
        this.apiToken = apiToken == null ? "" : apiToken.strip();
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // 사전 요청(OPTIONS)은 인증 없이 통과시킨다. 실제 요청은 다시 검사받는다.
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;
        return !isApiRequest(request);
    }

    public static boolean isApiRequest(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.equals(PATH_PREFIX) || path.startsWith(PATH_PREFIX + "/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());

        if (apiToken.isEmpty()) {
            ApiErrors.write(response, json, HttpStatus.UNAUTHORIZED, "API_DISABLED",
                    "API가 꺼져 있어. 서버에 FRIZER_API_TOKEN을 설정해야 해.");
            return;
        }
        String token = bearer(request.getHeader(HttpHeaders.AUTHORIZATION));
        if (token == null) {
            ApiErrors.write(response, json, HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED",
                    "Authorization: Bearer <token> 헤더가 필요해.");
            return;
        }
        if (!MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8), apiToken.getBytes(StandardCharsets.UTF_8))) {
            ApiErrors.write(response, json, HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "토큰이 올바르지 않아.");
            return;
        }

        AccountPrincipal principal;
        try {
            principal = accounts.loadUserByUsername(apiUser);
        } catch (UsernameNotFoundException missing) {
            ApiErrors.write(response, json, HttpStatus.FORBIDDEN, "API_USER_UNAVAILABLE",
                    "API 사용자 계정을 찾을 수 없어. FRIZER_API_USER를 확인해줘.");
            return;
        }
        if (!principal.isEnabled()) {
            ApiErrors.write(response, json, HttpStatus.FORBIDDEN, "API_USER_UNAVAILABLE",
                    "API 사용자 계정이 비활성 상태야.");
            return;
        }

        principal.eraseCredentials();
        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);
        chain.doFilter(request, response);
    }

    private static String bearer(String header) {
        if (header == null) return null;
        String value = header.strip();
        if (value.length() <= BEARER_PREFIX.length()
                || !value.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) return null;
        String token = value.substring(BEARER_PREFIX.length()).strip();
        return token.isEmpty() ? null : token;
    }
}
