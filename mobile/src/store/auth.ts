import type { ActorProfile, CampusSummary, SignInRequest } from '@/api/auth-model'
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import {
  fetchCurrentActorProfile,
  fetchMobileCampuses,
  MobileApiError,
  revokeCurrentMobileSession,
  signInWithMockAccount,
} from '@/api/auth'
import {
  isCrossCampusSelection,
  resolveMobileRolePortal,
} from '@/api/auth-model'

const STORAGE_TOKEN_KEY = 'campuswatch.mobile.access_token'

function readStoredToken(): string | null {
  try {
    const raw = uni.getStorageSync(STORAGE_TOKEN_KEY)
    return typeof raw === 'string' && raw.trim() ? raw.trim() : null
  }
  catch {
    return null
  }
}

function saveStoredToken(token: string | null): void {
  try {
    if (token) {
      uni.setStorageSync(STORAGE_TOKEN_KEY, token)
    }
    else {
      uni.removeStorageSync(STORAGE_TOKEN_KEY)
    }
  }
  catch {
    // Ignore storage errors in restricted environments
  }
}

export const useMobileAuthStore = defineStore('mobile-auth', () => {
  const accessToken = ref<string | null>(readStoredToken())
  const actor = ref<ActorProfile | null>(null)
  const reportingCampuses = ref<CampusSummary[]>([])
  const selectedReportingCampusId = ref<string | null>(null)
  const loading = ref(false)
  const authError = ref<string | null>(null)

  const isAuthenticated = computed(() => Boolean(accessToken.value && actor.value))
  const portal = computed(() => resolveMobileRolePortal(actor.value))
  const selectedReportingCampus = computed<CampusSummary | null>(() => {
    if (!selectedReportingCampusId.value) {
      return null
    }
    return reportingCampuses.value.find(c => c.id === selectedReportingCampusId.value) ?? null
  })
  const isCrossCampusReport = computed(() =>
    isCrossCampusSelection(actor.value, selectedReportingCampusId.value),
  )

  function clearSession(reason?: string) {
    accessToken.value = null
    actor.value = null
    reportingCampuses.value = []
    selectedReportingCampusId.value = null
    saveStoredToken(null)
    authError.value = reason ?? null
  }

  async function loadReportingCampusesIfStudent(profile: ActorProfile, token: string) {
    if (profile.role !== 'STUDENT_STAFF') {
      reportingCampuses.value = []
      selectedReportingCampusId.value = null
      return
    }
    const response = await fetchMobileCampuses(token, 'REPORTING')
    reportingCampuses.value = response.items
    if (
      !selectedReportingCampusId.value
      || !response.items.some(item => item.id === selectedReportingCampusId.value)
    ) {
      selectedReportingCampusId.value = profile.homeCampus.id
    }
  }

  async function hydrateSession(): Promise<void> {
    if (!accessToken.value) {
      return
    }
    loading.value = true
    authError.value = null
    try {
      const profile = await fetchCurrentActorProfile(accessToken.value)
      actor.value = profile
      await loadReportingCampusesIfStudent(profile, accessToken.value)
    }
    catch (err) {
      const message = err instanceof Error ? err.message : '会话已失效，请重新登录'
      clearSession(message)
    }
    finally {
      loading.value = false
    }
  }

  async function login(payload: SignInRequest): Promise<ActorProfile> {
    loading.value = true
    authError.value = null
    try {
      const session = await signInWithMockAccount(payload)
      accessToken.value = session.accessToken
      saveStoredToken(session.accessToken)
      actor.value = session.actor
      await loadReportingCampusesIfStudent(session.actor, session.accessToken)
      return session.actor
    }
    catch (err) {
      const message = err instanceof Error ? err.message : '登录失败，请重试'
      authError.value = message
      throw err
    }
    finally {
      loading.value = false
    }
  }

  async function refreshMe(): Promise<ActorProfile | null> {
    if (!accessToken.value) {
      return null
    }
    loading.value = true
    authError.value = null
    try {
      const profile = await fetchCurrentActorProfile(accessToken.value)
      actor.value = profile
      await loadReportingCampusesIfStudent(profile, accessToken.value)
      return profile
    }
    catch (err) {
      if (err instanceof MobileApiError && err.statusCode === 401) {
        clearSession(err.message)
      }
      else {
        authError.value = err instanceof Error ? err.message : '刷新身份失败'
      }
      throw err
    }
    finally {
      loading.value = false
    }
  }

  async function logout(): Promise<void> {
    loading.value = true
    try {
      if (accessToken.value) {
        await revokeCurrentMobileSession(accessToken.value)
      }
    }
    catch {
      // Logout is repeatable; always clear local state
    }
    finally {
      clearSession()
      loading.value = false
    }
  }

  function selectReportingCampus(campusId: string) {
    if (reportingCampuses.value.some(c => c.id === campusId)) {
      selectedReportingCampusId.value = campusId
    }
  }

  return {
    accessToken,
    actor,
    reportingCampuses,
    selectedReportingCampusId,
    selectedReportingCampus,
    isCrossCampusReport,
    loading,
    authError,
    isAuthenticated,
    portal,
    hydrateSession,
    login,
    refreshMe,
    logout,
    selectReportingCampus,
    clearSession,
  }
})
