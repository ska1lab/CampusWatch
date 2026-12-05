package com.campuswatch.module.identity.controller.vo;

import java.util.UUID;

public record CampusResponderVO(
        UUID accountId, String login, String displayName, UUID homeCampusId, boolean active) {}
