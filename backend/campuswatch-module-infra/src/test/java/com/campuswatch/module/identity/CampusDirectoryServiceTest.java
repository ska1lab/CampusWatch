package com.campuswatch.module.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.identity.controller.vo.CampusListResponse;
import com.campuswatch.module.identity.controller.vo.CampusResponderListResponse;
import com.campuswatch.module.identity.dal.AccountMapper;
import com.campuswatch.module.identity.dal.CampusMapper;
import com.campuswatch.module.identity.dal.dataobject.AccountDO;
import com.campuswatch.module.identity.dal.dataobject.CampusDO;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CampusDirectoryServiceTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID WEST_ID = UUID.fromString("11111111-1111-4111-8111-000000000002");

    private CampusMapper campusMapper;
    private AccountMapper accountMapper;
    private CampusDirectoryService service;

    @BeforeEach
    void setUp() {
        campusMapper = mock(CampusMapper.class);
        accountMapper = mock(AccountMapper.class);
        service = new CampusDirectoryService(campusMapper, accountMapper);
    }

    @Test
    void dualCampusAdminSeesBothWhileSingleCampusAdminSeesOnlyGrantedCampus() {
        CampusDO east = campus(EAST_ID, "EAST", "东校区");
        CampusDO west = campus(WEST_ID, "WEST", "西校区");

        UUID dualAdminId = UUID.randomUUID();
        AuthenticatedActor dualAdmin =
                actor(dualAdminId, ActorRole.DUTY_ADMIN, EAST_ID, Set.of(EAST_ID, WEST_ID));
        when(campusMapper.selectAuthorizedByAdminId(dualAdminId)).thenReturn(List.of(east, west));

        CampusListResponse dualRes = service.listCampuses(dualAdmin, null);
        assertThat(dualRes.scope()).isEqualTo("MANAGED");
        assertThat(dualRes.items()).extracting("code").containsExactly("EAST", "WEST");

        UUID singleAdminId = UUID.randomUUID();
        AuthenticatedActor singleAdmin =
                actor(singleAdminId, ActorRole.DUTY_ADMIN, EAST_ID, Set.of(EAST_ID));
        when(campusMapper.selectAuthorizedByAdminId(singleAdminId)).thenReturn(List.of(east));

        CampusListResponse singleRes = service.listCampuses(singleAdmin, "MANAGED");
        assertThat(singleRes.scope()).isEqualTo("MANAGED");
        assertThat(singleRes.items()).extracting("code").containsExactly("EAST");
    }

    @Test
    void studentCanSelectOtherCampusForReportingButIsRejectedFromManagedScope() {
        CampusDO east = campus(EAST_ID, "EAST", "东校区");
        CampusDO west = campus(WEST_ID, "WEST", "西校区");
        when(campusMapper.selectAllOrdered()).thenReturn(List.of(east, west));

        AuthenticatedActor student =
                actor(UUID.randomUUID(), ActorRole.STUDENT_STAFF, EAST_ID, Set.of());

        CampusListResponse res = service.listCampuses(student, null);
        assertThat(res.scope()).isEqualTo("REPORTING");
        assertThat(res.items()).extracting("code").containsExactly("EAST", "WEST");

        assertThatThrownBy(() -> service.listCampuses(student, "MANAGED"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getHttpStatus()).isEqualTo(403));
    }

    @Test
    void responderGetsHomeCampusByDefaultAndIsRejectedFromManagedAndReportingScopes() {
        CampusDO east = campus(EAST_ID, "EAST", "东校区");
        when(campusMapper.selectById(EAST_ID)).thenReturn(east);

        AuthenticatedActor responder =
                actor(UUID.randomUUID(), ActorRole.RESPONDER, EAST_ID, Set.of());

        CampusListResponse res = service.listCampuses(responder, null);
        assertThat(res.scope()).isEqualTo("HOME");
        assertThat(res.items()).extracting("code").containsExactly("EAST");

        assertThatThrownBy(() -> service.listCampuses(responder, "MANAGED"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getHttpStatus()).isEqualTo(403));

        assertThatThrownBy(() -> service.listCampuses(responder, "REPORTING"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getHttpStatus()).isEqualTo(403));
    }

    @Test
    void invalidScopeReturns422ValidationError() {
        AuthenticatedActor student =
                actor(UUID.randomUUID(), ActorRole.STUDENT_STAFF, EAST_ID, Set.of());

        assertThatThrownBy(() -> service.listCampuses(student, "ALL"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getHttpStatus()).isEqualTo(422));
    }

    @Test
    void adminListsEligibleRespondersForGrantedCampusAndIsBlockedFromUnauthorizedCampus() {
        CampusDO east = campus(EAST_ID, "EAST", "东校区");
        CampusDO west = campus(WEST_ID, "WEST", "西校区");
        when(campusMapper.selectById(EAST_ID)).thenReturn(east);
        when(campusMapper.selectById(WEST_ID)).thenReturn(west);

        AccountDO r1 = new AccountDO();
        r1.setId(UUID.randomUUID());
        r1.setLogin("responder.east1");
        r1.setDisplayName("赵强");
        r1.setRole("RESPONDER");
        r1.setHomeCampusId(EAST_ID);
        r1.setActive(true);
        when(accountMapper.selectActiveRecipients(List.of(EAST_ID), List.of("RESPONDER")))
                .thenReturn(List.of(r1));

        AuthenticatedActor eastAdmin =
                actor(UUID.randomUUID(), ActorRole.DUTY_ADMIN, EAST_ID, Set.of(EAST_ID));
        CampusResponderListResponse resp = service.listCampusResponders(eastAdmin, EAST_ID);
        assertThat(resp.campusCode()).isEqualTo("EAST");
        assertThat(resp.items()).hasSize(1);
        assertThat(resp.items().get(0).login()).isEqualTo("responder.east1");

        assertThatThrownBy(() -> service.listCampusResponders(eastAdmin, WEST_ID))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getHttpStatus()).isEqualTo(403));

        AuthenticatedActor responder =
                actor(UUID.randomUUID(), ActorRole.RESPONDER, EAST_ID, Set.of());
        assertThatThrownBy(() -> service.listCampusResponders(responder, EAST_ID))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getHttpStatus()).isEqualTo(403));
    }

    private static AuthenticatedActor actor(
            UUID accountId, ActorRole role, UUID homeCampusId, Set<UUID> grants) {
        return new AuthenticatedActor(
                accountId,
                role.name().toLowerCase(),
                role.name(),
                role,
                homeCampusId,
                grants,
                UUID.randomUUID(),
                Instant.parse("2026-12-05T00:00:00Z"));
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
}
