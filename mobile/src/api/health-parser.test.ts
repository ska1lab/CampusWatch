import { describe, expect, it } from 'vitest'
import { buildHealthUrl, parseHealthResponse } from './health-parser'

describe('health-parser', () => {
  it('builds health url with default and custom base url', () => {
    expect(buildHealthUrl()).toBe('http://localhost:8080/api/v1/health')
    expect(buildHealthUrl('  ')).toBe('http://localhost:8080/api/v1/health')
    expect(buildHealthUrl('https://api.campuswatch.edu///')).toBe('https://api.campuswatch.edu/api/v1/health')
  })

  it('parses a valid /api/v1/health response', () => {
    const parsed = parseHealthResponse({
      status: 'UP',
      service: 'campuswatch-backend',
      timestamp: '2026-12-03T12:00:00Z',
      database: 'UP',
    })
    expect(parsed).toEqual({
      status: 'UP',
      service: 'campuswatch-backend',
      timestamp: '2026-12-03T12:00:00Z',
      database: 'UP',
    })
  })

  it('throws on invalid payload', () => {
    expect(() => parseHealthResponse(null)).toThrow('Invalid health response payload')
    expect(() => parseHealthResponse({ status: 'UNKNOWN' })).toThrow('does not match /api/v1/health contract')
  })
})
