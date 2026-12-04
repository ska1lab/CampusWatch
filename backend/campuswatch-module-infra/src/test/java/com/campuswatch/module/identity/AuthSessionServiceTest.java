package com.campuswatch.module.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.PasswordHasher;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.module.identity.config.AuthSessionProperties;
import com.campuswatch.module.identity.controller.vo.SignInRequest;
import com.campuswatch.module.identity.controller.vo.SignInResponse;
import com.campuswatch.module.identity.dal.AccountMapper;
import com.campuswatch.module.identity.dal.AdminCampusGrantMapper;
import com.campuswatch.module.identity.dal.AuthSessionMapper;
import com.campuswatch.module.identity.dal.CampusMapper;
import com.campuswatch.module.identity.dal.dataobject.AccountDO;
import com.campuswatch.module.identity.dal.dataobject.AuthSessionDO;
import com.campuswatch.module.identity.dal.dataobject.CampusDO;
import com.campuswatch.module.identity.service.AuthSessionService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AuthSessionServiceTest {

    private static final String FIXTURE_PASSWORD_HASH =
            "$pbkdf2-sha256$10000$63772d64656d6f2d73616c742d303031$9f4ba72e2f149926a913c4d6b21775ee3b85f1fb79db141f61fadb8e93393547";

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID WEST_ID = UUID.fromString("11111111-1111-4111-8111-000000000002");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000001");

    private AccountMapper accountMapper;
    private CampusMapper campusMapper;
    private AdminCampusGrantMapper adminCampusGrantMapper;
    private AuthSessionMapper authSessionMapper;
    private MutableClock clock;
    private AuthSessionService service;

    @BeforeEach
    void setUp() {
        accountMapper = mock(AccountMapper.class);
        campusMapper = mock(CampusMapper.class);
        adminCampusGrantMapper = mock(AdminCampusGrantMapper.class);
        authSessionMapper = mock(AuthSessionMapper.class);
        clock = new MutableClock(Instant.parse("2026-12-04T08:00:00Z"));
        service =
                new AuthSessionService(
                        accountMapper,
                        campusMapper,
                        adminCampusGrantMapper,
                        authSessionMapper,
                        new AuthSessionProperties(Duration.ofHours(2)),
                        clock);
    }

    @Test
    void seededFixtureHashMatchesDemoPassword() {
        assertThat(PasswordHasher.matches("campuswatch-demo", FIXTURE_PASSWORD_HASH)).isTrue();
    }

    @Test
    void signInIssuesOpaqueTokenStoresOnlyDigestAndReturnsAuthorizedCampuses() {
        AccountDO admin = activeAccount(ADMIN_ID, "admin.all", "DUTY_ADMIN", EAST_ID);
        CampusDO east = campus(EAST_ID, "EAST", "东校区");
        CampusDO west = campus(WEST_ID, "WEST", "西校区");

        when(accountMapper.selectByLogin("admin.all")).thenReturn(admin);
        when(campusMapper.selectById(EAST_ID)).thenReturn(east);
        when(campusMapper.selectAuthorizedByAdminId(ADMIN_ID)).thenReturn(List.of(east, west));

        SignInResponse response = service.signIn(new SignInRequest("admin.all", "campuswatch-demo"));

        ArgumentCaptor<AuthSessionDO> captor = ArgumentCaptor.forClass(AuthSessionDO.class);
        verify(authSessionMapper).insert(captor.capture());
        AuthSessionDO persisted = captor.getValue();

        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.accessToken()).startsWith("cw_");
        assertThat(response.expiresAt()).isEqualTo("2026-12-04T10:00:00Z");
        assertThat(persisted.getTokenDigest())
                .isEqualTo(TokenDigester.sha256Hex(response.accessToken()))
                .isNotEqualTo(response.accessToken());
        assertThat(persisted.getExpiresAt()).isEqualTo(Instant.parse("2026-12-04T10:00:00Z"));
        assertThat(response.actor().authorizedCampuses()).hasSize(2);
        assertThat(response.actor().entries()).extracting("code").contains("WEB_WORKBENCH");
    }

    @Test
    void signInRejectsWrongPasswordWith401AndDisabledAccountWith403() {
        AccountDO disabled = activeAccount(ADMIN_ID, "student.disabled", "STUDENT_STAFF", EAST_ID);
        disabled.setActive(false);
        when(accountMapper.selectByLogin("student.disabled")).thenReturn(disabled);

        assertThatThrownBy(() -> service.signIn(new SignInRequest("student.disabled", "wrong")))
                .isInstanceOf(BizException.class)
                .satisfies(
                        ex -> {
                            BizException biz = (BizException) ex;
                            assertThat(biz.getHttpStatus()).isEqualTo(401);
                            assertThat(biz.getCode()).isEqualTo(ErrorCode.INVALID_CREDENTIALS);
                        });

        assertThatThrownBy(
                        () -> service.signIn(new SignInRequest("student.disabled", "campuswatch-demo")))
                .isInstanceOf(BizException.class)
                .satisfies(
                        ex -> {
                            BizException biz = (BizException) ex;
                            assertThat(biz.getHttpStatus()).isEqualTo(403);
                            assertThat(biz.getCode()).isEqualTo(ErrorCode.ACCOUNT_DISABLED);
                        });
    }

    @Test
    void authenticateHonorsMockClockExpirationRevocationAndAccountDeactivation() {
        String rawToken = "cw_test_token_123";
        String digest = TokenDigester.sha256Hex(rawToken);
        AuthSessionDO session = new AuthSessionDO();
        session.setId(UUID.randomUUID());
        session.setAccountId(ADMIN_ID);
        session.setTokenDigest(digest);
        session.setCreatedAt(Instant.parse("2026-12-04T08:00:00Z"));
        session.setExpiresAt(Instant.parse("2026-12-04T10:00:00Z"));

        AccountDO admin = activeAccount(ADMIN_ID, "admin.all", "DUTY_ADMIN", EAST_ID);
        when(authSessionMapper.selectByTokenDigest(digest)).thenReturn(session);
        when(accountMapper.selectById(ADMIN_ID)).thenReturn(admin);
        when(adminCampusGrantMapper.selectCampusIdsByAdminId(ADMIN_ID))
                .thenReturn(List.of(EAST_ID, WEST_ID));

        // 1. Before expiry -> valid
        clock.setInstant(Instant.parse("2026-12-04T09:59:59Z"));
        Optional<AuthenticatedActor> valid = service.authenticate(rawToken);
        assertThat(valid).isPresent();
        assertThat(valid.get().role()).isEqualTo(ActorRole.DUTY_ADMIN);
        assertThat(valid.get().authorizedCampusIds()).containsExactlyInAnyOrder(EAST_ID, WEST_ID);

        // 2. At exact expiry -> invalid
        clock.setInstant(Instant.parse("2026-12-04T10:00:00Z"));
        assertThat(service.authenticate(rawToken)).isEmpty();

        // 3. Before expiry but account disabled -> invalid
        clock.setInstant(Instant.parse("2026-12-04T09:00:00Z"));
        admin.setActive(false);
        assertThat(service.authenticate(rawToken)).isEmpty();

        // 4. Account active again, but session revoked -> invalid
        admin.setActive(true);
        session.setRevokedAt(Instant.parse("2026-12-04T08:30:00Z"));
        assertThat(service.authenticate(rawToken)).isEmpty();
    }

    @Test
    void revokeCurrentSessionIsRepeatableAndRejectsUnknownToken() {
        String rawToken = "cw_logout_token";
        String digest = TokenDigester.sha256Hex(rawToken);
        UUID sessionId = UUID.randomUUID();
        AuthSessionDO session = new AuthSessionDO();
        session.setId(sessionId);
        session.setAccountId(ADMIN_ID);
        session.setTokenDigest(digest);
        session.setExpiresAt(Instant.parse("2026-12-04T10:00:00Z"));

        when(authSessionMapper.selectByTokenDigest(digest)).thenReturn(session);

        // First revoke writes revoked_at
        service.revokeCurrentSession(Optional.of(rawToken));
        verify(authSessionMapper).revokeIfActive(sessionId, clock.instant());

        // Second revoke on already-revoked session is idempotent no-op
        session.setRevokedAt(clock.instant());
        clock.setInstant(Instant.parse("2026-12-04T08:05:00Z"));
        service.revokeCurrentSession(Optional.of(rawToken));
        verify(authSessionMapper, never())
                .revokeIfActive(sessionId, Instant.parse("2026-12-04T08:05:00Z"));

        // Unknown token throws 401
        assertThatThrownBy(() -> service.revokeCurrentSession(Optional.of("cw_unknown")))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getHttpStatus()).isEqualTo(401));
    }

    private static AccountDO activeAccount(UUID id, String login, String role, UUID homeCampusId) {
        AccountDO account = new AccountDO();
        account.setId(id);
        account.setLogin(login);
        account.setDisplayName(login);
        account.setPasswordHash(FIXTURE_PASSWORD_HASH);
        account.setRole(role);
        account.setHomeCampusId(homeCampusId);
        account.setActive(true);
        return account;
    }

    private static CampusDO campus(UUID id, String code, String name) {
        CampusDO campus = new CampusDO();
        campus.setId(id);
        campus.setCode(code);
        campus.setName(name);
        campus.setTimeZone("Asia/Shanghai");
        campus.setDirectoryVersion(1L);
        return campus;
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void setInstant(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
