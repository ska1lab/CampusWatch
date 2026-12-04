import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { ActorProfile, CampusSummary, SignInResponse } from '@/api/auth'
import { ApiError, http, resetHttpAuth } from '@/api/http'
import App from '@/App.vue'
import { routes } from '@/router'
import { ALL_CAMPUSES_SCOPE, useAuthStore } from '@/stores/auth'

const EAST_CAMPUS: CampusSummary = {
  id: '11111111-1111-4111-8111-000000000001',
  code: 'EAST',
  name: '东校区',
  timeZone: 'Asia/Shanghai',
  directoryVersion: 1,
}

const WEST_CAMPUS: CampusSummary = {
  id: '11111111-1111-4111-8111-000000000002',
  code: 'WEST',
  name: '西校区',
  timeZone: 'Asia/Shanghai',
  directoryVersion: 1,
}

function makeProfile(overrides: Partial<ActorProfile> = {}): ActorProfile {
  return {
    accountId: '22222222-2222-4222-8222-000000000001',
    login: 'admin.all',
    displayName: '张明（双校区值班管理员）',
    role: 'DUTY_ADMIN',
    homeCampus: EAST_CAMPUS,
    authorizedCampuses: [EAST_CAMPUS, WEST_CAMPUS],
    entries: [
      { code: 'WEB_WORKBENCH', label: '值班工作台', platform: 'WEB', path: '/' },
      { code: 'WEB_NOTICES', label: '预警与通知', platform: 'WEB', path: '/notices' },
    ],
    sessionExpiresAt: '2026-12-05T12:00:00Z',
    ...overrides,
  }
}

function makeSignInResponse(profile: ActorProfile, token = 'cw_test_token'): SignInResponse {
  return {
    sessionId: '33333333-3333-4333-8333-000000000001',
    tokenType: 'Bearer',
    accessToken: token,
    expiresAt: profile.sessionExpiresAt,
    actor: profile,
  }
}

async function mountApp(path: string, pinia = createPinia()) {
  setActivePinia(pinia)
  const router = createRouter({
    history: createMemoryHistory(),
    routes,
  })
  await router.push(path)
  await router.isReady()

  const wrapper = mount(App, {
    global: {
      plugins: [pinia, router],
    },
  })
  await flushPromises()
  return { wrapper, router, pinia }
}

describe('Web auth store & campus scope UI (S01)', () => {
  beforeEach(() => {
    localStorage.clear()
    resetHttpAuth()
    setActivePinia(createPinia())
  })

  afterEach(() => {
    localStorage.clear()
    resetHttpAuth()
    vi.restoreAllMocks()
  })

  it('dual-campus admin sees both EAST and WEST campuses and can switch scope', async () => {
    const dualProfile = makeProfile()
    vi.spyOn(http, 'post').mockResolvedValue({ data: makeSignInResponse(dualProfile, 'cw_dual') })
    vi.spyOn(http, 'get').mockImplementation(async (url: string) => {
      if (url === '/api/v1/campuses') {
        return { data: { scope: 'MANAGED', items: [EAST_CAMPUS, WEST_CAMPUS] } }
      }
      return {
        data: {
          status: 'UP',
          service: 'campuswatch-backend',
          timestamp: '2026-12-04T12:00:00Z',
          database: 'UP',
        },
      }
    })

    const pinia = createPinia()
    const authStore = useAuthStore(pinia)
    await authStore.login({ login: 'admin.all', password: 'campuswatch-demo' })

    expect(authStore.isDutyAdmin).toBe(true)
    expect(authStore.availableCampuses).toHaveLength(2)
    expect(authStore.selectedCampusId).toBe(ALL_CAMPUSES_SCOPE)

    authStore.selectCampus(WEST_CAMPUS.id)
    expect(authStore.activeCampus?.code).toBe('WEST')

    const { wrapper } = await mountApp('/', pinia)
    expect(wrapper.text()).toContain('东校区')
    expect(wrapper.text()).toContain('西校区')
    expect(wrapper.text()).toContain('已授权管理校区（2）')
  })

  it('single-campus admin sees only their granted campus and cannot select unauthorized campus', async () => {
    const eastOnlyProfile = makeProfile({
      login: 'admin.east',
      displayName: '李华（东校区值班管理员）',
      authorizedCampuses: [EAST_CAMPUS],
    })
    vi.spyOn(http, 'post').mockResolvedValue({
      data: makeSignInResponse(eastOnlyProfile, 'cw_east'),
    })
    vi.spyOn(http, 'get').mockImplementation(async (url: string) => {
      if (url === '/api/v1/campuses') {
        return { data: { scope: 'MANAGED', items: [EAST_CAMPUS] } }
      }
      return {
        data: {
          status: 'UP',
          service: 'campuswatch-backend',
          timestamp: '2026-12-04T12:00:00Z',
          database: 'UP',
        },
      }
    })

    const pinia = createPinia()
    const authStore = useAuthStore(pinia)
    await authStore.login({ login: 'admin.east', password: 'campuswatch-demo' })

    expect(authStore.availableCampuses).toHaveLength(1)
    expect(authStore.selectedCampusId).toBe(EAST_CAMPUS.id)

    // Attempting to switch to unauthorized WEST campus is ignored
    authStore.selectCampus(WEST_CAMPUS.id)
    expect(authStore.selectedCampusId).toBe(EAST_CAMPUS.id)

    const { wrapper } = await mountApp('/', pinia)
    expect(wrapper.text()).toContain('东校区')
    expect(wrapper.text()).not.toContain('西校区（WEST')
  })

  it('shows Web console access restriction for STUDENT_STAFF role and skips managed campuses query', async () => {
    const studentProfile = makeProfile({
      login: 'student.east1',
      displayName: '陈晨（东校区学生）',
      role: 'STUDENT_STAFF',
      authorizedCampuses: [],
      entries: [
        {
          code: 'MOBILE_REPORT_CREATE',
          label: '安全上报',
          platform: 'MOBILE',
          path: '/pages/report/index',
        },
      ],
    })

    vi.spyOn(http, 'post').mockResolvedValue({
      data: makeSignInResponse(studentProfile, 'cw_student'),
    })
    const getSpy = vi.spyOn(http, 'get').mockResolvedValue({
      data: {
        status: 'UP',
        service: 'campuswatch-backend',
        timestamp: '2026-12-04T12:00:00Z',
        database: 'UP',
      },
    })

    const pinia = createPinia()
    const authStore = useAuthStore(pinia)
    await authStore.login({ login: 'student.east1', password: 'campuswatch-demo' })

    expect(authStore.isDutyAdmin).toBe(false)
    expect(getSpy).not.toHaveBeenCalledWith('/api/v1/campuses', expect.anything())

    const { wrapper } = await mountApp('/', pinia)
    expect(wrapper.text()).toContain('Web 管理工作台仅限值班管理员访问')
    expect(wrapper.text()).toContain('安全上报')
  })

  it('revokes session on logout and clears stored token on 401 hydrate failure', async () => {
    const deleteSpy = vi.spyOn(http, 'delete').mockResolvedValue({ status: 204 })
    vi.spyOn(http, 'post').mockResolvedValue({
      data: makeSignInResponse(makeProfile(), 'cw_logout_token'),
    })
    vi.spyOn(http, 'get').mockImplementation(async (url: string) => {
      if (url === '/api/v1/campuses') {
        return { data: { scope: 'MANAGED', items: [EAST_CAMPUS, WEST_CAMPUS] } }
      }
      throw new ApiError('会话已失效或账号已禁用，请重新登录', {
        status: 401,
        code: 'UNAUTHENTICATED',
      })
    })

    const authStore = useAuthStore()
    await authStore.login({ login: 'admin.all', password: 'campuswatch-demo' })
    expect(authStore.isAuthenticated).toBe(true)

    await authStore.logout()
    expect(deleteSpy).toHaveBeenCalledWith('/api/v1/auth/sessions/current')
    expect(authStore.isAuthenticated).toBe(false)
    expect(authStore.accessToken).toBeNull()

    // Simulate expired/disabled token hydrated on reload -> 401 clears session
    localStorage.setItem('campuswatch.web.access_token', 'cw_revoked_token')
    const freshPinia = createPinia()
    const reloadedStore = useAuthStore(freshPinia)
    await reloadedStore.hydrateSession()
    expect(reloadedStore.isAuthenticated).toBe(false)
    expect(reloadedStore.accessToken).toBeNull()
    expect(reloadedStore.authError).toContain('会话已失效')
  })

  it('validates login form and allows signing in from /login', async () => {
    const dualProfile = makeProfile()
    const postSpy = vi
      .spyOn(http, 'post')
      .mockResolvedValue({ data: makeSignInResponse(dualProfile, 'cw_login_view') })
    vi.spyOn(http, 'get').mockImplementation(async (url: string) => {
      if (url === '/api/v1/campuses') {
        return { data: { scope: 'MANAGED', items: [EAST_CAMPUS, WEST_CAMPUS] } }
      }
      return {
        data: {
          status: 'UP',
          service: 'campuswatch-backend',
          timestamp: '2026-12-04T12:00:00Z',
          database: 'UP',
        },
      }
    })

    const { wrapper, router } = await mountApp('/login')
    await wrapper.find('#login-account').setValue('')
    await wrapper.find('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('请输入模拟账号登录名')

    await wrapper.find('#login-account').setValue('admin.all')
    await wrapper.find('#login-password').setValue('campuswatch-demo')
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(postSpy).toHaveBeenCalledWith('/api/v1/auth/sessions', {
      login: 'admin.all',
      password: 'campuswatch-demo',
    })
    expect(router.currentRoute.value.path).toBe('/')
  })
})
