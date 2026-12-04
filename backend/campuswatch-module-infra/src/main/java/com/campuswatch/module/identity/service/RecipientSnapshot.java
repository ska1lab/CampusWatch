package com.campuswatch.module.identity.service;

import com.campuswatch.framework.common.security.ActorRole;
import java.util.UUID;

/**
 * Pure service-layer projection of a deduplicated active recipient account.
 * Keeps cross-domain callers (such as assistance and notice) decoupled from identity DAL classes.
 */
public record RecipientSnapshot(
        UUID accountId,
        String login,
        String displayName,
        ActorRole role,
        UUID homeCampusId) {}
