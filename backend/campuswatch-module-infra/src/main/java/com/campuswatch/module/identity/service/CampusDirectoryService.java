package com.campuswatch.module.identity.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.identity.controller.vo.CampusListResponse;
import com.campuswatch.module.identity.controller.vo.CampusResponderListResponse;
import com.campuswatch.module.identity.controller.vo.CampusResponderVO;
import com.campuswatch.module.identity.controller.vo.CampusSummaryVO;
import com.campuswatch.module.identity.dal.AccountMapper;
import com.campuswatch.module.identity.dal.CampusMapper;
import com.campuswatch.module.identity.dal.dataobject.AccountDO;
import com.campuswatch.module.identity.dal.dataobject.CampusDO;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Resolves campus lists and eligible campus responders according to caller role and campus grants.
 */
@Service
public class CampusDirectoryService {

    public static final String SCOPE_MANAGED = "MANAGED";
    public static final String SCOPE_REPORTING = "REPORTING";
    public static final String SCOPE_HOME = "HOME";

    private final CampusMapper campusMapper;
    private final AccountMapper accountMapper;

    public CampusDirectoryService(CampusMapper campusMapper, AccountMapper accountMapper) {
        this.campusMapper = campusMapper;
        this.accountMapper = accountMapper;
    }

    public record AccountEligibilitySnapshot(
            UUID accountId,
            String login,
            String displayName,
            String role,
            UUID homeCampusId,
            boolean active) {}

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

    public CampusResponderListResponse listCampusResponders(
            AuthenticatedActor actor, UUID campusId) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        if (!actor.isDutyAdmin()) {
            throw BizException.forbidden("仅值班管理员可查询校区合格处置人员目录");
        }
        CampusDO campus = campusMapper.selectById(campusId);
        if (campus == null) {
            throw BizException.notFound("校区不存在");
        }
        if (!actor.hasCampusGrant(campusId)) {
            throw BizException.forbidden("当前管理员未获该校区的管理授权");
        }
        List<CampusResponderVO> items = findEligibleRespondersForCampus(campusId);
        return new CampusResponderListResponse(
                campus.getId(),
                campus.getCode(),
                campus.getName(),
                campus.getDirectoryVersion() == null ? 1L : campus.getDirectoryVersion(),
                items);
    }

    public List<CampusResponderVO> findEligibleRespondersForCampus(UUID campusId) {
        if (campusId == null) {
            return List.of();
        }
        return accountMapper
                .selectActiveRecipients(List.of(campusId), List.of(ActorRole.RESPONDER.name()))
                .stream()
                .map(
                        acc ->
                                new CampusResponderVO(
                                        acc.getId(),
                                        acc.getLogin(),
                                        acc.getDisplayName(),
                                        acc.getHomeCampusId(),
                                        Boolean.TRUE.equals(acc.getActive())))
                .toList();
    }

    public Optional<AccountEligibilitySnapshot> findAccountEligibility(UUID accountId) {
        if (accountId == null) {
            return Optional.empty();
        }
        AccountDO acc = accountMapper.selectById(accountId);
        if (acc == null) {
            return Optional.empty();
        }
        return Optional.of(
                new AccountEligibilitySnapshot(
                        acc.getId(),
                        acc.getLogin(),
                        acc.getDisplayName(),
                        acc.getRole(),
                        acc.getHomeCampusId(),
                        Boolean.TRUE.equals(acc.getActive())));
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
