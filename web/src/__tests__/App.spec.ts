import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import App from '../App.vue'
import { ApiError, http, resetHttpAuth } from '@/api/http'
import { routes } from '@/router'

async function mountAppAt(path = '/') {
  const pinia = createPinia()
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

describe('App', () => {
  afterEach(() => {
    localStorage.clear()
    resetHttpAuth()
    vi.restoreAllMocks()
  })

  it('renders AppLayout and backend health payload from /api/v1/health', async () => {
    vi.spyOn(http, 'get').mockResolvedValue({
      data: {
        status: 'UP',
        service: 'campuswatch-backend',
        timestamp: '2026-11-30T15:00:00Z',
        database: 'UP',
      },
    })

    const { wrapper } = await mountAppAt('/')

    expect(wrapper.text()).toContain('CampusWatch')
    expect(wrapper.text()).toContain('System Overview')
    expect(wrapper.text()).toContain('UP')
    expect(wrapper.text()).toContain('campuswatch-backend')
    expect(wrapper.text()).toContain('2026-11-30T15:00:00Z')
  })

  it('renders offline error state when backend is unreachable', async () => {
    vi.spyOn(http, 'get').mockRejectedValue(new ApiError('Network error'))

    const { wrapper } = await mountAppAt('/')

    expect(wrapper.text()).toContain('OFFLINE')
    expect(wrapper.text()).toContain('Backend Unreachable')
    expect(wrapper.text()).toContain('Network error')
  })

  it('navigates between overview and environment views inside AppLayout', async () => {
    vi.spyOn(http, 'get').mockResolvedValue({
      data: {
        status: 'UP',
        service: 'campuswatch-backend',
        timestamp: '2026-11-30T15:00:00Z',
        database: 'UP',
      },
    })

    const { wrapper, router } = await mountAppAt('/')
    await router.push('/environment')
    await flushPromises()

    expect(wrapper.text()).toContain('Client Configuration')
    expect(wrapper.text()).toContain('Authorization: Bearer <token>')
  })
})
