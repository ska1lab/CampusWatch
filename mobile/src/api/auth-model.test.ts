import type { ActorProfile } from './auth-model'
import { describe, expect, it } from 'vitest'
import {
  buildApiUrl,
  buildAuthHeaders,
  isCrossCampusSelection,
  isSessionExpired,
  parseActorProfile,
  parseApiError,
  parseCampusListResponse,
  parseSignInResponse,
  resolveMobileRolePortal,
} from './auth-model'

const EAST_CAMPUS = {
  id: '11111111-1111-4111-8111-000000000001',
  code: 'EAST',
  name: '东校区',
  timeZone: 'Asia/Shanghai',
  directoryVersion: 1,
}

const WEST_CAMPUS = {
  id: '11111111-1111-4111-8111-000000000002',
  code: 'WEST',
  name: '西校区',
  timeZone: 'Asia/Shanghai',
  directoryVersion: 1,
}

function makeStudentProfile(): ActorProfile {
  return {
    accountId: '22222222-2222-4222-8222-000000000004',
    login: 'student.east1',
    displayName: '陈晨（东校区学生）',
    role: 'STUDENT_STAFF',
    homeCampus: EAST_CAMPUS,
    authorizedCampuses: [],
    entries: [
      { code: 'MOBILE_REPORT_CREATE', label: '安全上报', platform: 'MOBILE', path: '/pages/report/index' },
      { code: 'MOBILE_INBOX', label: '消息中心', platform: 'MOBILE', path: '/pages/inbox/index' },
    ],
    sessionExpiresAt: '2026-12-05T12:00:00Z',
  }
}

function makeResponderProfile(): ActorProfile {
  return {
    accountId: '22222222-2222-4222-8222-000000000007',
    login: 'responder.east1',
    displayName: '赵强（东校区处置员）',
    role: 'RESPONDER',
    homeCampus: EAST_CAMPUS,
    authorizedCampuses: [],
    entries: [
      { code: 'MOBILE_MY_TASKS', label: '我的处置任务', platform: 'MOBILE', path: '/pages/tasks/index' },
      { code: 'MOBILE_INBOX', label: '消息中心', platform: 'MOBILE', path: '/pages/inbox/index' },
    ],
    sessionExpiresAt: '2026-12-05T12:00:00Z',
  }
}

describe('auth-model pure TS contract & role portal logic', () => {
  it('builds API URLs and Bearer authorization headers cleanly', () => {
    expect(buildApiUrl('/api/v1/auth/me', 'http://127.0.0.1:8080/')).toBe('http://127.0.0.1:8080/api/v1/auth/me')
    expect(buildApiUrl('api/v1/campuses')).toBe('http://localhost:8080/api/v1/campuses')

    expect(buildAuthHeaders('cw_token_123')).toEqual({
      'Accept': 'application/json',
      'Content-Type': 'application/json',
      'Authorization': 'Bearer cw_token_123',
    })
    expect(buildAuthHeaders(null).Authorization).toBeUndefined()
  })

  it('parses frozen SignInResponse, ActorProfile, and CampusListResponse payloads', () => {
    const signIn = parseSignInResponse({
      sessionId: '33333333-3333-4333-8333-000000000001',
      tokenType: 'Bearer',
      accessToken: 'cw_opaque_123',
      expiresAt: '2026-12-05T12:00:00Z',
      actor: makeStudentProfile(),
    })
    expect(signIn.accessToken).toBe('cw_opaque_123')
    expect(signIn.actor.role).toBe('STUDENT_STAFF')

    const campuses = parseCampusListResponse({
      scope: 'REPORTING',
      items: [EAST_CAMPUS, WEST_CAMPUS],
    })
    expect(campuses.scope).toBe('REPORTING')
    expect(campuses.items.map(c => c.code)).toEqual(['EAST', 'WEST'])

    expect(() => parseActorProfile({ role: 'UNKNOWN' })).toThrow()
    expect(() => parseCampusListResponse({ scope: 'INVALID', items: [] })).toThrow()
  })

  it('routes STUDENT_STAFF to report portal and RESPONDER to task portal without cross-role overlap', () => {
    const studentPortal = resolveMobileRolePortal(makeStudentProfile())
    expect(studentPortal.mode).toBe('STUDENT_PORTAL')
    expect(studentPortal.canSubmitReport).toBe(true)
    expect(studentPortal.canViewMyTasks).toBe(false)
    expect(studentPortal.primaryEntry?.code).toBe('MOBILE_REPORT_CREATE')

    const responderPortal = resolveMobileRolePortal(makeResponderProfile())
    expect(responderPortal.mode).toBe('RESPONDER_PORTAL')
    expect(responderPortal.canSubmitReport).toBe(false)
    expect(responderPortal.canViewMyTasks).toBe(true)
    expect(responderPortal.primaryEntry?.code).toBe('MOBILE_MY_TASKS')

    const guestPortal = resolveMobileRolePortal(null)
    expect(guestPortal.mode).toBe('GUEST')
    expect(guestPortal.canSubmitReport).toBe(false)
    expect(guestPortal.canViewMyTasks).toBe(false)
  })

  it('detects cross-campus reporting selection and session expiration deterministically', () => {
    const student = makeStudentProfile()
    expect(isCrossCampusSelection(student, EAST_CAMPUS.id)).toBe(false)
    expect(isCrossCampusSelection(student, WEST_CAMPUS.id)).toBe(true)
    expect(isCrossCampusSelection(makeResponderProfile(), WEST_CAMPUS.id)).toBe(false)

    const beforeExpiry = Date.parse('2026-12-05T11:59:59Z')
    const atExpiry = Date.parse('2026-12-05T12:00:00Z')
    expect(isSessionExpired('2026-12-05T12:00:00Z', beforeExpiry)).toBe(false)
    expect(isSessionExpired('2026-12-05T12:00:00Z', atExpiry)).toBe(true)
  })

  it('normalizes backend error envelopes', () => {
    const parsed = parseApiError(
      { code: 'UNAUTHENTICATED', message: '会话已失效', traceId: 'trace-1' },
      401,
    )
    expect(parsed).toEqual({
      code: 'UNAUTHENTICATED',
      message: '会话已失效',
      traceId: 'trace-1',
      statusCode: 401,
    })
  })
})
