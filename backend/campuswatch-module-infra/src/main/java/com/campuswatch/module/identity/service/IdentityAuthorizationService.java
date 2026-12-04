package com.campuswatch.module.identity.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.identity.dal.AccountMapper;
import com.campuswatch.module.identity.dal.dataobject.AccountDO;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Shared identity domain application service for RBAC, campus grant guards, and audience resolution.
 */
@Service
public class IdentityAuthorizationService {

    private final AccountMapper accountMapper;

    public IdentityAuthorizationService(AccountMapper accountMapper) {
        this.accountMapper = accountMapper;
    }

    public void requireRole(AuthenticatedActor actor, ActorRole... allowedRoles) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        boolean matched = Arrays.asList(allowedRoles).contains(actor.role());
        if (!matched) {
            throw BizException.forbidden("当前账号角色无权执行此操作");
        }
    }

    public void requireAdminCampusGrant(AuthenticatedActor actor, UUID campusId) {
        requireRole(actor, ActorRole.DUTY_ADMIN);
        if (campusId == null || !actor.hasCampusGrant(campusId)) {
            throw BizException.forbidden("当前管理员未获该校区的管理授权");
        }
    }

    /**
     * Resolves deduplicated active recipient accounts matching the intersection of campuses and roles.
     */
    public List<AccountDO> resolveRecipients(Set<UUID> campusIds, Set<ActorRole> roles) {
        if (campusIds == null || campusIds.isEmpty() || roles == null || roles.isEmpty()) {
            return List.of();
        }
        List<String> roleNames = roles.stream().map(Enum::name).toList();
        return accountMapper.selectActiveRecipients(campusIds, roleNames);
    }

    /**
     * Resolves deduplicated active recipients as DAL-free service snapshots.
     */
    public List<RecipientSnapshot> resolveRecipientSnapshots(
            Set<UUID> campusIds, Set<ActorRole> roles) {
        return resolveRecipients(campusIds, roles).stream()
                .map(
                        acc ->
                                new RecipientSnapshot(
                                        acc.getId(),
                                        acc.getLogin(),
                                        acc.getDisplayName(),
                                        ActorRole.valueOf(acc.getRole()),
                                        acc.getHomeCampusId()))
                .toList();
    }

    public void requireAllAdminCampusGrants(AuthenticatedActor actor, Set<UUID> campusIds) {
        requireRole(actor, ActorRole.DUTY_ADMIN);
        if (campusIds == null || campusIds.isEmpty()) {
            throw BizException.validationError("请至少选择一个目标校区");
        }
        for (UUID campusId : campusIds) {
            if (campusId == null || !actor.hasCampusGrant(campusId)) {
                throw BizException.forbidden("当前管理员未获所选校区的管理授权");
            }
        }
    }
}
