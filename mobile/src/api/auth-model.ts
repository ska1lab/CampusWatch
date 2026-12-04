export type ActorRole = 'STUDENT_STAFF' | 'DUTY_ADMIN' | 'RESPONDER'
export type CampusScope = 'MANAGED' | 'REPORTING' | 'HOME'

export interface CampusSummary {
  id: string
  code: string
  name: string
  timeZone: string
  directoryVersion: number
}

export interface PortalEntry {
  code: string
  label: string
  platform: 'WEB' | 'MOBILE'
  path: string
}

export interface ActorProfile {
  accountId: string
  login: string
  displayName: string
  role: ActorRole
  homeCampus: CampusSummary
  authorizedCampuses: CampusSummary[]
  entries: PortalEntry[]
  sessionExpiresAt: string
}

export interface SignInRequest {
  login: string
  password: string
}

export interface SignInResponse {
  sessionId: string
  tokenType: 'Bearer'
  accessToken: string
  expiresAt: string
  actor: ActorProfile
}

export interface CampusListResponse {
  scope: CampusScope
  items: CampusSummary[]
}

export interface ParsedApiError {
  code: string
  message: string
  traceId?: string
  statusCode?: number
}

export type MobilePortalMode = 'GUEST' | 'STUDENT_PORTAL' | 'RESPONDER_PORTAL' | 'ADMIN_HINT'

export interface MobileRolePortalModel {
  mode: MobilePortalMode
  roleLabel: string
  canSubmitReport: boolean
  canViewMyTasks: boolean
  primaryEntry: PortalEntry | null
  entries: PortalEntry[]
}

export interface MobileMockAccountPreset {
  login: string
  label: string
  role: ActorRole
  hint: string
}

const DEFAULT_API_BASE_URL = 'http://localhost:8080'

export const MOBILE_DEMO_PASSWORD = 'campuswatch-demo'

export const MOBILE_MOCK_PRESETS: MobileMockAccountPreset[] = [
  {
    login: 'student.east1',
    label: '陈晨（东校区师生）',
    role: 'STUDENT_STAFF',
    hint: '可进入安全上报并选择跨校区地点',
  },
  {
    login: 'student.west1',
    label: '周宇（西校区师生）',
    role: 'STUDENT_STAFF',
    hint: '西校区师生上报入口',
  },
  {
    login: 'responder.east1',
    label: '赵强（东校区处置员）',
    role: 'RESPONDER',
    hint: '仅进入本人协同任务入口',
  },
  {
    login: 'admin.east',
    label: '李华（东校区管理员）',
    role: 'DUTY_ADMIN',
    hint: '提示前往 Web 工作台',
  },
]

const VALID_ROLES = new Set<ActorRole>(['STUDENT_STAFF', 'DUTY_ADMIN', 'RESPONDER'])
const VALID_SCOPES = new Set<CampusScope>(['MANAGED', 'REPORTING', 'HOME'])

export function buildApiUrl(path: string, baseUrl?: string): string {
  const normalizedBase = (baseUrl?.trim() || DEFAULT_API_BASE_URL).replace(/\/+$/, '')
  const normalizedPath = path.startsWith('/') ? path : `/${path}`
  return `${normalizedBase}${normalizedPath}`
}

export function buildAuthHeaders(token?: string | null): Record<string, string> {
  const headers: Record<string, string> = {
    'Accept': 'application/json',
    'Content-Type': 'application/json',
  }
  const trimmed = token?.trim()
  if (trimmed) {
    headers.Authorization = `Bearer ${trimmed}`
  }
  return headers
}

export function parseApiError(raw: unknown, statusCode?: number): ParsedApiError {
  if (raw && typeof raw === 'object') {
    const data = raw as Record<string, unknown>
    const code = typeof data.code === 'string' && data.code ? data.code : 'REQUEST_ERROR'
    const message
      = typeof data.message === 'string' && data.message
        ? data.message
        : statusCode
          ? `请求失败（HTTP ${statusCode}）`
          : '网络请求失败'
    const traceId = typeof data.traceId === 'string' ? data.traceId : undefined
    return { code, message, traceId, statusCode }
  }
  return {
    code: statusCode === 401 ? 'UNAUTHENTICATED' : 'REQUEST_ERROR',
    message: statusCode ? `请求失败（HTTP ${statusCode}）` : '无法连接后端服务',
    statusCode,
  }
}

export function parseCampusSummary(raw: unknown): CampusSummary {
  if (!raw || typeof raw !== 'object') {
    throw new Error('Invalid CampusSummary payload')
  }
  const data = raw as Record<string, unknown>
  if (
    typeof data.id !== 'string'
    || typeof data.code !== 'string'
    || typeof data.name !== 'string'
    || typeof data.timeZone !== 'string'
    || typeof data.directoryVersion !== 'number'
  ) {
    throw new Error('CampusSummary does not match /api/v1/campuses contract')
  }
  return {
    id: data.id,
    code: data.code,
    name: data.name,
    timeZone: data.timeZone,
    directoryVersion: data.directoryVersion,
  }
}

export function parsePortalEntry(raw: unknown): PortalEntry {
  if (!raw || typeof raw !== 'object') {
    throw new Error('Invalid PortalEntry payload')
  }
  const data = raw as Record<string, unknown>
  if (
    typeof data.code !== 'string'
    || typeof data.label !== 'string'
    || (data.platform !== 'WEB' && data.platform !== 'MOBILE')
    || typeof data.path !== 'string'
  ) {
    throw new Error('PortalEntry does not match /api/v1/auth/me contract')
  }
  return {
    code: data.code,
    label: data.label,
    platform: data.platform,
    path: data.path,
  }
}

export function parseActorProfile(raw: unknown): ActorProfile {
  if (!raw || typeof raw !== 'object') {
    throw new Error('Invalid ActorProfile payload')
  }
  const data = raw as Record<string, unknown>
  if (
    typeof data.accountId !== 'string'
    || typeof data.login !== 'string'
    || typeof data.displayName !== 'string'
    || typeof data.role !== 'string'
    || !VALID_ROLES.has(data.role as ActorRole)
    || !Array.isArray(data.authorizedCampuses)
    || !Array.isArray(data.entries)
    || typeof data.sessionExpiresAt !== 'string'
  ) {
    throw new Error('ActorProfile does not match /api/v1/auth/me contract')
  }
  return {
    accountId: data.accountId,
    login: data.login,
    displayName: data.displayName,
    role: data.role as ActorRole,
    homeCampus: parseCampusSummary(data.homeCampus),
    authorizedCampuses: data.authorizedCampuses.map(parseCampusSummary),
    entries: data.entries.map(parsePortalEntry),
    sessionExpiresAt: data.sessionExpiresAt,
  }
}

export function parseSignInResponse(raw: unknown): SignInResponse {
  if (!raw || typeof raw !== 'object') {
    throw new Error('Invalid SignInResponse payload')
  }
  const data = raw as Record<string, unknown>
  if (
    typeof data.sessionId !== 'string'
    || data.tokenType !== 'Bearer'
    || typeof data.accessToken !== 'string'
    || typeof data.expiresAt !== 'string'
  ) {
    throw new Error('SignInResponse does not match /api/v1/auth/sessions contract')
  }
  return {
    sessionId: data.sessionId,
    tokenType: 'Bearer',
    accessToken: data.accessToken,
    expiresAt: data.expiresAt,
    actor: parseActorProfile(data.actor),
  }
}

export function parseCampusListResponse(raw: unknown): CampusListResponse {
  if (!raw || typeof raw !== 'object') {
    throw new Error('Invalid CampusListResponse payload')
  }
  const data = raw as Record<string, unknown>
  if (
    typeof data.scope !== 'string'
    || !VALID_SCOPES.has(data.scope as CampusScope)
    || !Array.isArray(data.items)
  ) {
    throw new Error('CampusListResponse does not match /api/v1/campuses contract')
  }
  return {
    scope: data.scope as CampusScope,
    items: data.items.map(parseCampusSummary),
  }
}

export function resolveRoleLabel(role?: ActorRole | null): string {
  switch (role) {
    case 'STUDENT_STAFF':
      return '师生用户'
    case 'RESPONDER':
      return '处置人员'
    case 'DUTY_ADMIN':
      return '值班管理员'
    default:
      return '未登录'
  }
}

export function resolveMobileRolePortal(actor: ActorProfile | null): MobileRolePortalModel {
  if (!actor) {
    return {
      mode: 'GUEST',
      roleLabel: '未登录',
      canSubmitReport: false,
      canViewMyTasks: false,
      primaryEntry: null,
      entries: [],
    }
  }

  if (actor.role === 'STUDENT_STAFF') {
    const mobileEntries = actor.entries.filter(item => item.platform === 'MOBILE')
    const primaryEntry
      = mobileEntries.find(item => item.code === 'MOBILE_REPORT_CREATE') ?? mobileEntries[0] ?? null
    return {
      mode: 'STUDENT_PORTAL',
      roleLabel: resolveRoleLabel(actor.role),
      canSubmitReport: true,
      canViewMyTasks: false,
      primaryEntry,
      entries: mobileEntries,
    }
  }

  if (actor.role === 'RESPONDER') {
    const mobileEntries = actor.entries.filter(item => item.platform === 'MOBILE')
    const primaryEntry
      = mobileEntries.find(item => item.code === 'MOBILE_MY_TASKS') ?? mobileEntries[0] ?? null
    return {
      mode: 'RESPONDER_PORTAL',
      roleLabel: resolveRoleLabel(actor.role),
      canSubmitReport: false,
      canViewMyTasks: true,
      primaryEntry,
      entries: mobileEntries,
    }
  }

  return {
    mode: 'ADMIN_HINT',
    roleLabel: resolveRoleLabel(actor.role),
    canSubmitReport: false,
    canViewMyTasks: false,
    primaryEntry: null,
    entries: actor.entries,
  }
}

export function isCrossCampusSelection(
  actor: ActorProfile | null,
  selectedCampusId: string | null,
): boolean {
  if (!actor || actor.role !== 'STUDENT_STAFF' || !selectedCampusId) {
    return false
  }
  return selectedCampusId !== actor.homeCampus.id
}

export function isSessionExpired(expiresAtIso: string, nowMs = Date.now()): boolean {
  const parsed = Date.parse(expiresAtIso)
  if (Number.isNaN(parsed)) {
    return true
  }
  return nowMs >= parsed
}
