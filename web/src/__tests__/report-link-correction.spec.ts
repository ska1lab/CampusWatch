import { createPinia, setActivePinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { http } from '@/api/http'
import type { ReportDetailResponse } from '@/api/incidents'
import ReportLinkCorrection from '@/components/ReportLinkCorrection.vue'

describe('report link correction history', () => {
  afterEach(() => vi.restoreAllMocks())

  it('loads every page of authorized history', async () => {
    setActivePinia(createPinia())
    const report: ReportDetailResponse = {
      reportId: 'report', reporterId: 'reporter', reporterName: '师生', occurredCampusId: 'east',
      occurredCampusCode: 'EAST', occurredCampusName: '东校区', location: '东门', description: '积水',
      observedAt: null, submittedAt: '2026-12-05T00:00:00Z', sourceDelivery: null,
      reviewStatus: 'ACCEPTED', reviewReason: null, reviewedBy: null, reviewedByName: null,
      reviewedAt: null, attachments: [], supplements: [], version: 2,
      currentLink: { linkId: 'link', incidentId: 'incident', incidentCampusId: 'east',
        incidentPhase: 'ACCEPTED', currentRisk: null, linkedAt: null, reason: null },
    }
    const historyItem = (index: number) => ({
      linkId: `link-${index}`, incidentId: `incident-${index}`, campusId: 'east',
      validFrom: '2026-12-05T00:00:00Z', validTo: null, operatorId: 'admin', reason: `理由 ${index}`,
    })
    const get = vi.spyOn(http, 'get').mockImplementation(async (url, config) => {
      if (url.endsWith('/link-history')) {
        const params: unknown = config?.params
        const page = typeof params === 'object' && params !== null && 'page' in params
          && typeof params.page === 'number' ? params.page : 1
        return { data: { reportId: 'report', page, size: 100, total: 101,
          items: page === 1 ? Array.from({ length: 100 }, (_, i) => historyItem(i)) : [historyItem(100)] } }
      }
      return { data: { page: 1, size: 100, total: 0, items: [] } }
    })

    const wrapper = mount(ReportLinkCorrection, { props: { report } })
    await flushPromises()

    expect(wrapper.text()).toContain('理由 0')
    expect(wrapper.text()).toContain('理由 100')
    expect(get).toHaveBeenCalledWith('/api/v1/reports/report/link-history', { params: { page: 2, size: 100 } })
  })
})
