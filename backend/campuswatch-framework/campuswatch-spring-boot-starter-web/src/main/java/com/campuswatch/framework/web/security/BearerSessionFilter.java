package com.campuswatch.framework.web.security;

import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Enforces opaque Bearer session authentication for protected {@code /api/v1/**} endpoints.
 */
public class BearerSessionFilter extends OncePerRequestFilter {

    public static final String ACTOR_ATTRIBUTE =
            BearerSessionFilter.class.getName() + ".AUTHENTICATED_ACTOR";

    private final ObjectProvider<SessionAuthenticator> sessionAuthenticatorProvider;

    public BearerSessionFilter(ObjectProvider<SessionAuthenticator> sessionAuthenticatorProvider) {
        this.sessionAuthenticatorProvider = sessionAuthenticatorProvider;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        String method = request.getMethod();
        if ("OPTIONS".equalsIgnoreCase(method)) {
            return true;
        }
        if (path == null || !path.startsWith("/api/v1/")) {
            return true;
        }
        if ("GET".equalsIgnoreCase(method) && "/api/v1/health".equals(path)) {
            return true;
        }
        if ("POST".equalsIgnoreCase(method) && "/api/v1/auth/sessions".equals(path)) {
            return true;
        }
        // DELETE /api/v1/auth/sessions/current handles repeatable logout (including already-revoked tokens)
        return "DELETE".equalsIgnoreCase(method) && "/api/v1/auth/sessions/current".equals(path);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)
            throws ServletException, IOException {
        Optional<String> rawToken = BearerTokenExtractor.extract(request);
        if (rawToken.isEmpty()) {
            writeUnauthorized(response, request, "缺少有效的 Bearer 登录令牌");
            return;
        }

        SessionAuthenticator authenticator = sessionAuthenticatorProvider.getIfAvailable();
        if (authenticator == null) {
            writeUnauthorized(response, request, "认证服务尚未就绪");
            return;
        }

        Optional<AuthenticatedActor> actor = authenticator.authenticate(rawToken.get());
        if (actor.isEmpty()) {
            writeUnauthorized(response, request, "会话已失效或账号已禁用，请重新登录");
            return;
        }

        request.setAttribute(ACTOR_ATTRIBUTE, actor.get());
        filterChain.doFilter(request, response);
    }

    private void writeUnauthorized(
            HttpServletResponse response, HttpServletRequest request, String message)
            throws IOException {
        String traceId = TraceIdFilter.resolveTraceId(request);
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(TraceIdFilter.TRACE_ID_HEADER, traceId);
        String body =
                "{\"code\":\""
                        + escapeJson(ErrorCode.UNAUTHENTICATED)
                        + "\",\"message\":\""
                        + escapeJson(message)
                        + "\",\"traceId\":\""
                        + escapeJson(traceId)
                        + "\"}";
        response.getWriter().write(body);
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }
}
