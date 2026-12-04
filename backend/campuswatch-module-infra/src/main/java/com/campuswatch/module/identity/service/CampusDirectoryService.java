package com.campuswatch.module.identity.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.identity.controller.vo.CampusListResponse;
import com.campuswatch.module.identity.controller.vo.CampusSummaryVO;
import com.campuswatch.module.identity.dal.CampusMapper;
import com.campuswatch.module.identity.dal.dataobject.CampusDO;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Resolves campus lists according to caller role and requested scope (MANAGED / REPORTING / HOME).
 */
@Service
public class CampusDirectoryService {

    public static final String SCOPE_MANAGED = "MANAGED";
    public static final String SCOPE_REPORTING = "REPORTING";
    public static final String SCOPE_HOME = "HOME";

    private final CampusMapper campusMapper;

    public CampusDirectoryService(CampusMapper campusMapper) {
        this.campusMapper = campusMapper;
    }

    public CampusListResponse listCampuses(AuthenticatedActor actor, String rawScope) {
        String effectiveScope = resolveEffectiveScope(actor.role(), rawScope);

        return switch (effectiveScope) {
            case SCOPE_MANAGED -> {
                if (!actor.isDutyAdmin()) {
                    throw BizException.forbidden("当前角色无权查询管理校区范围");
                }
                List<CampusSummaryVO> items =
                        campusMapper.selectAuthorizedByAdminId(actor.accountId()).stream()
                                .map(CampusDirectoryService::toSummary)
                                .toList();
                yield new CampusListResponse(SCOPE_MANAGED, items);
            }
            case SCOPE_REPORTING -> {
                if (actor.isResponder()) {
                    throw BizException.forbidden("处置人员无权访问事件上报校区目录");
                }
                List<CampusSummaryVO> items =
                        campusMapper.selectAllOrdered().stream()
                                .map(CampusDirectoryService::toSummary)
                                .toList();
                yield new CampusListResponse(SCOPE_REPORTING, items);
            }
            case SCOPE_HOME -> {
                CampusDO home = campusMapper.selectById(actor.homeCampusId());
                List<CampusSummaryVO> items = home == null ? List.of() : List.of(toSummary(home));
                yield new CampusListResponse(SCOPE_HOME, items);
            }
            default -> throw BizException.validationError("不支持的校区查询范围: " + rawScope);
        };
    }

    private String resolveEffectiveScope(ActorRole role, String rawScope) {
        if (rawScope == null || rawScope.isBlank()) {
            return switch (role) {
                case DUTY_ADMIN -> SCOPE_MANAGED;
                case STUDENT_STAFF -> SCOPE_REPORTING;
                case RESPONDER -> SCOPE_HOME;
            };
        }
        String normalized = rawScope.trim().toUpperCase(Locale.ROOT);
        if (!SCOPE_MANAGED.equals(normalized) && !SCOPE_REPORTING.equals(normalized)) {
            throw BizException.validationError("scope 仅支持 MANAGED 或 REPORTING");
        }
        return normalized;
    }

    public List<CampusSnapshot> listAllCampusSnapshots() {
        return campusMapper.selectAllOrdered().stream()
                .map(
                        c ->
                                new CampusSnapshot(
                                        c.getId(),
                                        c.getCode(),
                                        c.getName(),
                                        c.getTimeZone(),
                                        c.getDirectoryVersion() == null
                                                ? 1L
                                                : c.getDirectoryVersion()))
                .toList();
    }

    public List<CampusSnapshot> findSnapshotsByIds(Set<UUID> campusIds) {
        if (campusIds == null || campusIds.isEmpty()) {
            return List.of();
        }
        return campusMapper.selectAllOrdered().stream()
                .filter(c -> campusIds.contains(c.getId()))
                .map(
                        c ->
                                new CampusSnapshot(
                                        c.getId(),
                                        c.getCode(),
                                        c.getName(),
                                        c.getTimeZone(),
                                        c.getDirectoryVersion() == null
                                                ? 1L
                                                : c.getDirectoryVersion()))
                .toList();
    }

    public static CampusSummaryVO toSummary(CampusDO campus) {
        return new CampusSummaryVO(
                campus.getId(),
                campus.getCode(),
                campus.getName(),
                campus.getTimeZone(),
                campus.getDirectoryVersion() == null ? 1L : campus.getDirectoryVersion());
    }
}
