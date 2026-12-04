package com.campuswatch.module.identity.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "campuswatch.auth")
public record AuthSessionProperties(Duration sessionTtl) {

    public static final Duration DEFAULT_SESSION_TTL = Duration.ofHours(12);

    public AuthSessionProperties {
        if (sessionTtl == null || sessionTtl.isZero() || sessionTtl.isNegative()) {
            sessionTtl = DEFAULT_SESSION_TTL;
        }
    }
}
