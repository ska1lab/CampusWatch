package com.campuswatch.framework.common.security;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Authenticated principal resolved live from an opaque Bearer session and current database grants.
 */
public record AuthenticatedActor(
        UUID accountId,
        String login,
        String displayName,
        ActorRole role,
        UUID homeCampusId,
        Set<UUID> authorizedCampusIds,
        UUID sessionId,
        Instant sessionExpiresAt) {

    public AuthenticatedActor {
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(login, "login must not be null");
        Objects.requireNonNull(displayName, "displayName must not be null");
        Objects.requireNonNull(role, "role must not be null");
        Objects.requireNonNull(homeCampusId, "homeCampusId must not be null");
        authorizedCampusIds =
                authorizedCampusIds == null ? Set.of() : Set.copyOf(authorizedCampusIds);
        Objects.requireNonNull(sessionId, "sessionId must not be null");
        Objects.requireNonNull(sessionExpiresAt, "sessionExpiresAt must not be null");
    }

    public boolean isDutyAdmin() {
        return role == ActorRole.DUTY_ADMIN;
    }

    public boolean isStudentStaff() {
        return role == ActorRole.STUDENT_STAFF;
    }

    public boolean isResponder() {
        return role == ActorRole.RESPONDER;
    }

    public boolean hasCampusGrant(UUID campusId) {
        return campusId != null && isDutyAdmin() && authorizedCampusIds.contains(campusId);
    }
}
