package com.campuswatch.module.identity.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.PasswordHasher;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.framework.web.security.SessionAuthenticator;
import com.campuswatch.module.identity.config.AuthSessionProperties;
import com.campuswatch.module.identity.controller.vo.ActorProfileResponse;
import com.campuswatch.module.identity.controller.vo.CampusSummaryVO;
import com.campuswatch.module.identity.controller.vo.SignInRequest;
import com.campuswatch.module.identity.controller.vo.SignInResponse;
import com.campuswatch.module.identity.dal.AccountMapper;
import com.campuswatch.module.identity.dal.AdminCampusGrantMapper;
import com.campuswatch.module.identity.dal.AuthSessionMapper;
import com.campuswatch.module.identity.dal.CampusMapper;
import com.campuswatch.module.identity.dal.dataobject.AccountDO;
import com.campuswatch.module.identity.dal.dataobject.AuthSessionDO;
import com.campuswatch.module.identity.dal.dataobject.CampusDO;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages mock-account sign-in, opaque Bearer session issuance, live verification, and revocation.
 */
@Service
public class AuthSessionService implements SessionAuthenticator {

    private final AccountMapper accountMapper;
    private final CampusMapper campusMapper;
    private final AdminCampusGrantMapper adminCampusGrantMapper;
    private final AuthSessionMapper authSessionMapper;
    private final AuthSessionProperties properties;
    private final Clock clock;

    public AuthSessionService(
            AccountMapper accountMapper,
            CampusMapper campusMapper,
            AdminCampusGrantMapper adminCampusGrantMapper,
            AuthSessionMapper authSessionMapper,
            AuthSessionProperties properties,
            Clock clock) {
        this.accountMapper = accountMapper;
        this.campusMapper = campusMapper;
        this.adminCampusGrantMapper = adminCampusGrantMapper;
        this.authSessionMapper = authSessionMapper;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public SignInResponse signIn(SignInRequest request) {
        String normalizedLogin = request.login().trim();
        AccountDO account = accountMapper.selectByLogin(normalizedLogin);
        if (account == null || !PasswordHasher.matches(request.password(), account.getPasswordHash())) {
            throw BizException.invalidCredentials("账号或密码错误");
        }
        if (!Boolean.TRUE.equals(account.getActive())) {
            throw BizException.accountDisabled("当前模拟账号已被停用，无法登录");
        }

        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.sessionTtl());
        String rawToken = TokenDigester.generateOpaqueToken();
        String tokenDigest = TokenDigester.sha256Hex(rawToken);
        UUID sessionId = UUID.randomUUID();

        AuthSessionDO session = new AuthSessionDO();
        session.setId(sessionId);
        session.setAccountId(account.getId());
        session.setTokenDigest(tokenDigest);
        session.setCreatedAt(now);
        session.setExpiresAt(expiresAt);
        session.setRevokedAt(null);
        authSessionMapper.insert(session);

        ActorProfileResponse profile = buildActorProfile(account, expiresAt);
        String expiresAtIso = formatUtc(expiresAt);
        return new SignInResponse(sessionId, "Bearer", rawToken, expiresAtIso, profile);
    }

    @Override
    public Optional<AuthenticatedActor> authenticate(String rawBearerToken) {
        if (rawBearerToken == null || rawBearerToken.isBlank()) {
            return Optional.empty();
        }
        String tokenDigest = TokenDigester.sha256Hex(rawBearerToken.trim());
        AuthSessionDO session = authSessionMapper.selectByTokenDigest(tokenDigest);
        if (session == null || session.getRevokedAt() != null) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        if (!now.isBefore(session.getExpiresAt())) {
            return Optional.empty();
        }

        AccountDO account = accountMapper.selectById(session.getAccountId());
        if (account == null || !Boolean.TRUE.equals(account.getActive())) {
            return Optional.empty();
        }

        ActorRole role = ActorRole.valueOf(account.getRole());
        Set<UUID> authorizedCampusIds =
                role == ActorRole.DUTY_ADMIN
                        ? Set.copyOf(adminCampusGrantMapper.selectCampusIdsByAdminId(account.getId()))
                        : Set.of();

        return Optional.of(
                new AuthenticatedActor(
                        account.getId(),
                        account.getLogin(),
                        account.getDisplayName(),
                        role,
                        account.getHomeCampusId(),
                        authorizedCampusIds,
                        session.getId(),
                        session.getExpiresAt()));
    }

    @Transactional
    public void revokeCurrentSession(Optional<String> rawBearerToken) {
        String token =
                rawBearerToken
                        .filter(s -> !s.isBlank())
                        .orElseThrow(() -> BizException.unauthenticated("缺少有效的 Bearer 登录令牌"));
        String tokenDigest = TokenDigester.sha256Hex(token.trim());
        AuthSessionDO session = authSessionMapper.selectByTokenDigest(tokenDigest);
        if (session == null) {
            throw BizException.unauthenticated("会话不存在或令牌无效");
        }
        if (session.getRevokedAt() == null) {
            authSessionMapper.revokeIfActive(session.getId(), clock.instant());
        }
    }

    public ActorProfileResponse getCurrentProfile(AuthenticatedActor actor) {
        AccountDO account = accountMapper.selectById(actor.accountId());
        if (account == null || !Boolean.TRUE.equals(account.getActive())) {
            throw BizException.unauthenticated("账号已禁用或不存在，请重新登录");
        }
        return buildActorProfile(account, actor.sessionExpiresAt());
    }

    private ActorProfileResponse buildActorProfile(AccountDO account, Instant sessionExpiresAt) {
        ActorRole role = ActorRole.valueOf(account.getRole());
        CampusDO homeCampus = campusMapper.selectById(account.getHomeCampusId());
        if (homeCampus == null) {
            throw new IllegalStateException("Home campus not found for account " + account.getLogin());
        }
        List<CampusSummaryVO> authorizedCampuses =
                role == ActorRole.DUTY_ADMIN
                        ? campusMapper.selectAuthorizedByAdminId(account.getId()).stream()
                                .map(CampusDirectoryService::toSummary)
                                .toList()
                        : List.of();
        return new ActorProfileResponse(
                account.getId(),
                account.getLogin(),
                account.getDisplayName(),
                role,
                CampusDirectoryService.toSummary(homeCampus),
                authorizedCampuses,
                PortalEntryRegistry.entriesFor(role),
                formatUtc(sessionExpiresAt));
    }

    private static String formatUtc(Instant instant) {
        return DateTimeFormatter.ISO_INSTANT.format(instant);
    }
}
