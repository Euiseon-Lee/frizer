package com.euiseon.friger.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.euiseon.friger.account.AccountPrincipal;
import com.euiseon.friger.account.AccountService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/** 토큰 필터만 따로 확인한다. DB·Spring 컨텍스트가 필요 없어 통합 테스트 없이도 규칙을 지킨다. */
class FrizerApiTokenFilterTest {
    private static final String TOKEN = "test-only-api-token-0123456789";

    private final ObjectMapper json = new ObjectMapper();
    private final AccountService accounts = mock(AccountService.class);

    private record Outcome(MockHttpServletResponse response, boolean reached) {}

    private Outcome run(String configuredToken, String header, String method, String path) throws Exception {
        var filter = new FrizerApiTokenFilter(accounts, "owner", configuredToken, json);
        var request = new MockHttpServletRequest(method, path);
        if (header != null) request.addHeader(HttpHeaders.AUTHORIZATION, header);
        var response = new MockHttpServletResponse();
        var reached = new AtomicBoolean();
        filter.doFilter(request, response, (ignored, ignoredToo) -> reached.set(true));
        return new Outcome(response, reached.get());
    }

    private static String code(MockHttpServletResponse response) throws Exception {
        return new ObjectMapper().readTree(response.getContentAsString()).path("code").asText();
    }

    private AccountPrincipal owner() {
        return new AccountPrincipal(1L, "owner", "unused", "USER", true, 0L);
    }

    @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }

    @Test void blankConfiguredTokenClosesTheApi() throws Exception {
        var outcome = run("", "Bearer anything", "GET", "/api/v1/inventory");
        assertThat(outcome.reached()).isFalse();
        assertThat(outcome.response().getStatus()).isEqualTo(401);
        assertThat(code(outcome.response())).isEqualTo("API_DISABLED");
        assertThat(outcome.response().getContentType()).startsWith("application/json");
    }

    @Test void missingOrMalformedAuthorizationHeaderNeedsTheToken() throws Exception {
        var missing = run(TOKEN, null, "GET", "/api/v1/inventory");
        assertThat(missing.response().getStatus()).isEqualTo(401);
        assertThat(code(missing.response())).isEqualTo("AUTH_REQUIRED");
        assertThat(missing.response().getHeader("WWW-Authenticate")).startsWith("Bearer");
        assertThat(run(TOKEN, TOKEN, "GET", "/api/v1/inventory").reached()).isFalse();
        assertThat(code(run(TOKEN, TOKEN, "GET", "/api/v1/inventory").response())).isEqualTo("AUTH_REQUIRED");
        assertThat(code(run(TOKEN, "Bearer  ", "GET", "/api/v1/inventory").response())).isEqualTo("AUTH_REQUIRED");
    }

    @Test void wrongTokenIsRejected() throws Exception {
        var outcome = run(TOKEN, "Bearer another-token", "GET", "/api/v1/inventory");
        assertThat(outcome.reached()).isFalse();
        assertThat(outcome.response().getStatus()).isEqualTo(401);
        assertThat(code(outcome.response())).isEqualTo("INVALID_TOKEN");
    }

    @Test void validTokenAuthenticatesAsTheConfiguredAccount() throws Exception {
        when(accounts.loadUserByUsername("owner")).thenReturn(owner());
        var outcome = run(TOKEN, "Bearer " + TOKEN, "POST", "/api/v1/inventory");
        assertThat(outcome.reached()).isTrue();
        var principal = SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        assertThat(principal).isInstanceOf(AccountPrincipal.class);
        assertThat(((AccountPrincipal) principal).userId()).isEqualTo(1L);
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting(Object::toString).containsExactly("ROLE_USER");
    }

    @Test void bearerSchemeIsCaseInsensitive() throws Exception {
        when(accounts.loadUserByUsername("owner")).thenReturn(owner());
        assertThat(run(TOKEN, "bearer " + TOKEN, "GET", "/api/v1/inventory").reached()).isTrue();
    }

    @Test void loggedInSessionCannotStandInForTheToken() throws Exception {
        var session = new UsernamePasswordAuthenticationToken(owner(), "nope", owner().getAuthorities());
        SecurityContextHolder.getContext().setAuthentication(session);
        var outcome = run(TOKEN, null, "GET", "/api/v1/inventory");
        assertThat(outcome.reached()).isFalse();
        assertThat(outcome.response().getStatus()).isEqualTo(401);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test void unknownApiAccountCannotAuthenticate() throws Exception {
        when(accounts.loadUserByUsername("owner")).thenThrow(new UsernameNotFoundException("없음"));
        var unknown = run(TOKEN, "Bearer " + TOKEN, "GET", "/api/v1/inventory");
        assertThat(unknown.reached()).isFalse();
        assertThat(unknown.response().getStatus()).isEqualTo(403);
        assertThat(code(unknown.response())).isEqualTo("API_USER_UNAVAILABLE");
    }

    @Test void disabledApiAccountCannotAuthenticate() throws Exception {
        when(accounts.loadUserByUsername("owner"))
                .thenReturn(new AccountPrincipal(1L, "owner", "unused", "USER", false, 0L));
        var disabled = run(TOKEN, "Bearer " + TOKEN, "GET", "/api/v1/inventory");
        assertThat(disabled.reached()).isFalse();
        assertThat(disabled.response().getStatus()).isEqualTo(403);
        assertThat(code(disabled.response())).isEqualTo("API_USER_UNAVAILABLE");
    }

    @Test void webPathsAndPreflightAreNotTouched() throws Exception {
        when(accounts.loadUserByUsername("owner")).thenReturn(owner());
        assertThat(run(TOKEN, null, "GET", "/inventory").reached()).isTrue();
        assertThat(run(TOKEN, null, "POST", "/login").reached()).isTrue();
        assertThat(run("", null, "GET", "/health").reached()).isTrue();
        assertThat(run("", null, "OPTIONS", "/api/v1/inventory").reached()).isTrue();
    }
}
