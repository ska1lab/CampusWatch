package com.campuswatch.module.identity.controller.vo;

import java.util.UUID;

public record SignInResponse(
        UUID sessionId,
        String tokenType,
        String accessToken,
        String expiresAt,
        ActorProfileResponse actor) {}
