import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import App from '../App.vue'

describe('App', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('renders backend health payload from /api/v1/health', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(
        JSON.stringify({
          status: 'UP',
          service: 'campuswatch-backend',
          timestamp: '2026-11-30T15:00:00Z',
          database: 'UP',
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      ),
    )

    const wrapper = mount(App)
    await flushPromises()

    expect(wrapper.text()).toContain('CampusWatch')
    expect(wrapper.text()).toContain('UP')
    expect(wrapper.text()).toContain('campuswatch-backend')
    expect(wrapper.text()).toContain('2026-11-30T15:00:00Z')
  })

  it('renders offline error state when backend is unreachable', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new Error('Network error'))

    const wrapper = mount(App)
    await flushPromises()

    expect(wrapper.text()).toContain('OFFLINE')
    expect(wrapper.text()).toContain('Network error')
  })
})
