package com.campuswatch.framework.web.security;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import java.util.Optional;

/**
 * SPI implemented by the identity domain to resolve a raw opaque Bearer token into a live actor.
 */
@FunctionalInterface
public interface SessionAuthenticator {

    Optional<AuthenticatedActor> authenticate(String rawBearerToken);
}
