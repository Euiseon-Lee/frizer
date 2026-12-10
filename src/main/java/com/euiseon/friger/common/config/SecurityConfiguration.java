package com.euiseon.friger.common.config;

import com.euiseon.friger.api.ApiErrors;
import com.euiseon.friger.api.FrizerApiTokenFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration(proxyBeanMethods = false)
@org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfiguration {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
            @Value("${frizer.security.enabled:true}") boolean enabled, com.euiseon.friger.account.AccountService accounts,
            com.euiseon.friger.common.errorlog.ErrorLogRecorder errorLogs,
            ObjectMapper json,
            @Value("${frizer.api.token:}") String apiToken,
            @Value("${frizer.api.user:frizer}") String apiUser) throws Exception {
        // /api/**는 세션 대신 Bearer 토큰으로 인증한다. 토큰이 비어 있으면 API는 닫힌 상태다.
        var apiFilter = new FrizerApiTokenFilter(accounts, apiUser, apiToken, json);
        var apiMatcher = PathPatternRequestMatcher.withDefaults().matcher("/api/**");
        AuthenticationEntryPoint apiEntryPoint = (request, response, error) ->
                ApiErrors.write(response, json, HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "인증이 필요해.");
        AccessDeniedHandler apiDeniedHandler = (request, response, error) ->
                ApiErrors.write(response, json, HttpStatus.FORBIDDEN, "FORBIDDEN", "이 요청을 처리할 권한이 없어.");
        if (!enabled) {
            // Explicit opt-out for the loopback-only local development profile and isolated tests.
            // API 토큰 규칙은 그대로 적용한다: 설정이 없으면 /api/**는 닫힌 상태다.
            http.addFilterBefore(apiFilter,
                            org.springframework.security.web.access.intercept.AuthorizationFilter.class)
                    .authorizeHttpRequests(auth -> auth.anyRequest().permitAll()).csrf(csrf -> csrf.disable());
        } else {
            var sessionFilter = new com.euiseon.friger.account.AccountSessionFilter(accounts);
            var denied = new org.springframework.security.web.access.AccessDeniedHandlerImpl();
            denied.setErrorPage("/access-denied");
            var loginFailure = new org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler("/login?error");
            http.addFilterBefore(sessionFilter, org.springframework.security.web.access.intercept.AuthorizationFilter.class)
                // 토큰 필터는 세션 검사를 마친 뒤에 실행되어 /api/**를 항상 토큰만으로 판단한다.
                .addFilterAfter(apiFilter, com.euiseon.friger.account.AccountSessionFilter.class)
                .addFilterBefore(new org.springframework.web.filter.OncePerRequestFilter() {
                    @Override protected void doFilterInternal(jakarta.servlet.http.HttpServletRequest request,
                            jakarta.servlet.http.HttpServletResponse response, jakarta.servlet.FilterChain chain)
                            throws jakarta.servlet.ServletException, java.io.IOException {
                        errorLogs.captureIdentity(request);
                        chain.doFilter(request, response);
                    }
                }, org.springframework.security.web.access.intercept.AuthorizationFilter.class)
                // 화면 폼의 CSRF는 그대로 두고 JSON API만 뺀다. API는 쿠키 세션을 쓰지 않는다.
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**"))
                .authorizeHttpRequests(auth -> auth
                    .requestMatchers("/login", "/login/csrf", "/health", "/css/**", "/assets/**", "/favicon.ico", "/apple-touch-icon.png", "/js/choco-selector.js", "/js/choco.js", "/js/notices.js", "/js/login.js", "/error", "/access-denied").permitAll()
                    .requestMatchers("/admin/**").hasRole("ADMIN")
                    .anyRequest().authenticated())
                .formLogin(login -> login.loginPage("/login").successHandler(new RoleBasedLoginSuccessHandler())
                    .failureHandler((request, response, error) -> {
                        errorLogs.mark(request, "AUTHENTICATION_FAILED", 302, error);
                        loginFailure.onAuthenticationFailure(request, response, error);
                    }).permitAll())
                .logout(logout -> logout.logoutSuccessUrl("/login?logout").deleteCookies("JSESSIONID"))
                .exceptionHandling(errors -> errors
                    .defaultAuthenticationEntryPointFor(apiEntryPoint, apiMatcher)
                    .defaultAccessDeniedHandlerFor(apiDeniedHandler, apiMatcher)
                    .accessDeniedHandler((request, response, error) -> {
                    String code = error instanceof org.springframework.security.web.csrf.MissingCsrfTokenException ? "CSRF_MISSING"
                            : error instanceof org.springframework.security.web.csrf.InvalidCsrfTokenException ? "CSRF_INVALID" : "ACCESS_DENIED";
                    if (error instanceof org.springframework.security.web.csrf.CsrfException
                            && "POST".equals(request.getMethod())
                            && (request.getContextPath() + "/login").equals(request.getRequestURI())) {
                        errorLogs.mark(request, code, 302, error);
                        response.sendRedirect(request.getContextPath() + "/login?expired");
                    } else {
                        errorLogs.mark(request, code, 403, error);
                        denied.handle(request, response, error);
                    }
                }));
        }
        return http.build();
    }
}
