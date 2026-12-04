import { http } from '@/api/http'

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

export interface MockAccountPreset {
  login: string
  label: string
  role: ActorRole
  scopeHint: string
}

export const DEMO_PASSWORD = 'campuswatch-demo'

export const MOCK_ACCOUNT_PRESETS: MockAccountPreset[] = [
  {
    login: 'admin.all',
    label: '张明（双校区管理员）',
    role: 'DUTY_ADMIN',
    scopeHint: '东校区 + 西校区',
  },
  {
    login: 'admin.east',
    label: '李华（东校区管理员）',
    role: 'DUTY_ADMIN',
    scopeHint: '仅东校区',
  },
  {
    login: 'admin.west',
    label: '王芳（西校区管理员）',
    role: 'DUTY_ADMIN',
    scopeHint: '仅西校区',
  },
  {
    login: 'student.east1',
    label: '陈晨（东校区师生）',
    role: 'STUDENT_STAFF',
    scopeHint: '移动端入口（演示 Web 越权拦截）',
  },
  {
    login: 'responder.east1',
    label: '赵强（东校区处置员）',
    role: 'RESPONDER',
    scopeHint: '移动端入口（演示 Web 越权拦截）',
  },
]

export async function signIn(payload: SignInRequest): Promise<SignInResponse> {
  const response = await http.post<SignInResponse>('/api/v1/auth/sessions', payload)
  return response.data
}

export async function signOut(): Promise<void> {
  await http.delete('/api/v1/auth/sessions/current')
}

export async function fetchMe(): Promise<ActorProfile> {
  const response = await http.get<ActorProfile>('/api/v1/auth/me')
  return response.data
}

export async function fetchCampuses(
  scope?: 'MANAGED' | 'REPORTING',
): Promise<CampusListResponse> {
  const response = await http.get<CampusListResponse>('/api/v1/campuses', {
    params: scope ? { scope } : undefined,
  })
  return response.data
}
