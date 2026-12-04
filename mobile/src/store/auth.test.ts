import { describe, expect, it, vi } from 'vitest'
import {
  fetchCurrentActorProfile,
  fetchMobileCampuses,
  MobileApiError,
  revokeCurrentMobileSession,
  signInWithMockAccount,
} from '@/api/auth'
import { useMobileAuthStore } from './auth'

vi.mock('@/api/auth', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/auth')>()
  return {
    ...actual,
    signInWithMockAccount: vi.fn(),
    revokeCurrentMobileSession: vi.fn(),
    fetchCurrentActorProfile: vi.fn(),
    fetchMobileCampuses: vi.fn(),
  }
})

const EAST = {
  id: '11111111-1111-4111-8111-000000000001',
  code: 'EAST',
  name: '东校区',
  timeZone: 'Asia/Shanghai',
  directoryVersion: 1,
}

const WEST = {
  id: '11111111-1111-4111-8111-000000000002',
  code: 'WEST',
  name: '西校区',
  timeZone: 'Asia/Shanghai',
  directoryVersion: 1,
}

describe('useMobileAuthStore', () => {
  it('student login loads reporting campuses and supports selecting cross-campus location', async () => {
    vi.mocked(signInWithMockAccount).mockResolvedValue({
      sessionId: '33333333-3333-4333-8333-000000000001',
      tokenType: 'Bearer',
      accessToken: 'cw_student_token',
      expiresAt: '2026-12-05T12:00:00Z',
      actor: {
        accountId: '22222222-2222-4222-8222-000000000004',
        login: 'student.east1',
        displayName: '陈晨（东校区学生）',
        role: 'STUDENT_STAFF',
        homeCampus: EAST,
        authorizedCampuses: [],
        entries: [
          { code: 'MOBILE_REPORT_CREATE', label: '安全上报', platform: 'MOBILE', path: '/pages/report/index' },
        ],
        sessionExpiresAt: '2026-12-05T12:00:00Z',
      },
    })
    vi.mocked(fetchMobileCampuses).mockResolvedValue({
      scope: 'REPORTING',
      items: [EAST, WEST],
    })

    const store = useMobileAuthStore()
    await store.login({ login: 'student.east1', password: 'campuswatch-demo' })

    expect(store.portal.mode).toBe('STUDENT_PORTAL')
    expect(store.reportingCampuses).toHaveLength(2)
    expect(store.selectedReportingCampusId).toBe(EAST.id)
    expect(store.isCrossCampusReport).toBe(false)

    store.selectReportingCampus(WEST.id)
    expect(store.selectedReportingCampus?.code).toBe('WEST')
    expect(store.isCrossCampusReport).toBe(true)
  })

  it('responder login enters task portal without loading reporting campuses', async () => {
    vi.mocked(signInWithMockAccount).mockResolvedValue({
      sessionId: '33333333-3333-4333-8333-000000000002',
      tokenType: 'Bearer',
      accessToken: 'cw_responder_token',
      expiresAt: '2026-12-05T12:00:00Z',
      actor: {
        accountId: '22222222-2222-4222-8222-000000000007',
        login: 'responder.east1',
        displayName: '赵强（东校区处置员）',
        role: 'RESPONDER',
        homeCampus: EAST,
        authorizedCampuses: [],
        entries: [
          { code: 'MOBILE_MY_TASKS', label: '我的处置任务', platform: 'MOBILE', path: '/pages/tasks/index' },
        ],
        sessionExpiresAt: '2026-12-05T12:00:00Z',
      },
    })

    const store = useMobileAuthStore()
    await store.login({ login: 'responder.east1', password: 'campuswatch-demo' })

    expect(store.portal.mode).toBe('RESPONDER_PORTAL')
    expect(store.portal.canViewMyTasks).toBe(true)
    expect(store.portal.canSubmitReport).toBe(false)
    expect(fetchMobileCampuses).not.toHaveBeenCalled()
  })

  it('clears local session on logout and on 401 refreshMe error', async () => {
    vi.mocked(signInWithMockAccount).mockResolvedValue({
      sessionId: '33333333-3333-4333-8333-000000000003',
      tokenType: 'Bearer',
      accessToken: 'cw_live_token',
      expiresAt: '2026-12-05T12:00:00Z',
      actor: {
        accountId: '22222222-2222-4222-8222-000000000007',
        login: 'responder.east1',
        displayName: '赵强',
        role: 'RESPONDER',
        homeCampus: EAST,
        authorizedCampuses: [],
        entries: [],
        sessionExpiresAt: '2026-12-05T12:00:00Z',
      },
    })
    vi.mocked(revokeCurrentMobileSession).mockResolvedValue(undefined)

    const store = useMobileAuthStore()
    await store.login({ login: 'responder.east1', password: 'campuswatch-demo' })
    await store.logout()

    expect(revokeCurrentMobileSession).toHaveBeenCalledWith('cw_live_token')
    expect(store.isAuthenticated).toBe(false)
    expect(uni.removeStorageSync).toHaveBeenCalledWith('campuswatch.mobile.access_token')

    // Simulate 401 after account disabled
    await store.login({ login: 'responder.east1', password: 'campuswatch-demo' })
    vi.mocked(fetchCurrentActorProfile).mockRejectedValue(
      new MobileApiError({
        code: 'UNAUTHENTICATED',
        message: '会话已失效或账号已禁用',
        statusCode: 401,
      }),
    )

    await expect(store.refreshMe()).rejects.toThrow('会话已失效或账号已禁用')
    expect(store.isAuthenticated).toBe(false)
    expect(store.authError).toContain('会话已失效')
  })
})
