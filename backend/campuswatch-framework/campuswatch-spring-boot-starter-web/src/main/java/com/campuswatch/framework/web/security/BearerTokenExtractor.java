package com.campuswatch.framework.web.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;

/**
 * Extracts opaque Bearer tokens from HTTP {@code Authorization} headers.
 */
public final class BearerTokenExtractor {

    private static final String BEARER_PREFIX = "Bearer ";

    private BearerTokenExtractor() {}

    public static Optional<String> extract(HttpServletRequest request) {
        if (request == null) {
            return Optional.empty();
        }
        return extract(request.getHeader("Authorization"));
    }

    public static Optional<String> extract(String authorizationHeader) {
        if (authorizationHeader == null) {
            return Optional.empty();
        }
        if (authorizationHeader.length() <= BEARER_PREFIX.length()
                || !authorizationHeader.regionMatches(
                        true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return Optional.empty();
        }
        String token = authorizationHeader.substring(BEARER_PREFIX.length()).trim();
        return token.isEmpty() ? Optional.empty() : Optional.of(token);
    }
}
