import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  fetchCampuses,
  fetchMe,
  signIn,
  signOut,
  type ActorProfile,
  type CampusSummary,
  type SignInRequest,
} from '@/api/auth'
import { ApiError, configureHttpAuth } from '@/api/http'

const STORAGE_TOKEN_KEY = 'campuswatch.web.access_token'
export const ALL_CAMPUSES_SCOPE = 'ALL'

function readStoredToken(): string | null {
  try {
    return typeof localStorage !== 'undefined' ? localStorage.getItem(STORAGE_TOKEN_KEY) : null
  } catch {
    return null
  }
}

function writeStoredToken(token: string | null): void {
  try {
    if (typeof localStorage === 'undefined') {
      return
    }
    if (token) {
      localStorage.setItem(STORAGE_TOKEN_KEY, token)
    } else {
      localStorage.removeItem(STORAGE_TOKEN_KEY)
    }
  } catch {
    // Ignore storage quota or sandbox restrictions
  }
}

export const useAuthStore = defineStore('auth', () => {
  const accessToken = ref<string | null>(readStoredToken())
  const actor = ref<ActorProfile | null>(null)
  const managedCampuses = ref<CampusSummary[]>([])
  const selectedCampusId = ref<string>(ALL_CAMPUSES_SCOPE)
  const initialized = ref(false)
  const loading = ref(false)
  const authError = ref<string | null>(null)

  const isAuthenticated = computed(() => Boolean(accessToken.value && actor.value))
  const isDutyAdmin = computed(() => actor.value?.role === 'DUTY_ADMIN')
  const availableCampuses = computed<CampusSummary[]>(() =>
    managedCampuses.value.length > 0
      ? managedCampuses.value
      : (actor.value?.authorizedCampuses ?? []),
  )
  const activeCampus = computed<CampusSummary | null>(() => {
    if (selectedCampusId.value === ALL_CAMPUSES_SCOPE) {
      return null
    }
    return availableCampuses.value.find((c) => c.id === selectedCampusId.value) ?? null
  })

  function syncDefaultSelectedCampus(campuses: CampusSummary[]) {
    if (campuses.length === 1) {
      selectedCampusId.value = campuses[0]!.id
      return
    }
    if (
      selectedCampusId.value !== ALL_CAMPUSES_SCOPE &&
      !campuses.some((c) => c.id === selectedCampusId.value)
    ) {
      selectedCampusId.value = ALL_CAMPUSES_SCOPE
    }
  }

  function clearSession(reason?: string) {
    accessToken.value = null
    actor.value = null
    managedCampuses.value = []
    selectedCampusId.value = ALL_CAMPUSES_SCOPE
    writeStoredToken(null)
    authError.value = reason ?? null
  }

  function wireHttpAuth() {
    configureHttpAuth({
      getAccessToken: () => accessToken.value,
      onUnauthorized: (error) => {
        if (accessToken.value) {
          clearSession(error.message || '会话已失效或账号已禁用，请重新登录')
        }
      },
    })
  }

  async function loadManagedCampusesIfAdmin(profile: ActorProfile) {
    if (profile.role !== 'DUTY_ADMIN') {
      managedCampuses.value = []
      selectedCampusId.value = ALL_CAMPUSES_SCOPE
      return
    }
    const response = await fetchCampuses('MANAGED')
    managedCampuses.value = response.items
    syncDefaultSelectedCampus(response.items)
  }

  async function hydrateSession(): Promise<void> {
    wireHttpAuth()
    if (!accessToken.value) {
      initialized.value = true
      return
    }
    loading.value = true
    authError.value = null
    try {
      const profile = await fetchMe()
      actor.value = profile
      await loadManagedCampusesIfAdmin(profile)
    } catch (error) {
      const message =
        error instanceof ApiError
          ? error.message
          : error instanceof Error
            ? error.message
            : '会话校验失败，请重新登录'
      clearSession(message)
    } finally {
      loading.value = false
      initialized.value = true
    }
  }

  async function login(payload: SignInRequest): Promise<ActorProfile> {
    wireHttpAuth()
    loading.value = true
    authError.value = null
    try {
      const session = await signIn(payload)
      accessToken.value = session.accessToken
      writeStoredToken(session.accessToken)
      actor.value = session.actor
      await loadManagedCampusesIfAdmin(session.actor)
      initialized.value = true
      return session.actor
    } catch (error) {
      const message =
        error instanceof ApiError
          ? error.message
          : error instanceof Error
            ? error.message
            : '登录失败，请检查账号和密码'
      authError.value = message
      throw error
    } finally {
      loading.value = false
    }
  }

  async function logout(): Promise<void> {
    loading.value = true
    try {
      if (accessToken.value) {
        await signOut()
      }
    } catch {
      // Logout is repeatable; clear local session even if server already invalidated the token
    } finally {
      clearSession()
      loading.value = false
    }
  }

  function selectCampus(campusId: string) {
    if (campusId === ALL_CAMPUSES_SCOPE && availableCampuses.value.length > 1) {
      selectedCampusId.value = ALL_CAMPUSES_SCOPE
      return
    }
    if (availableCampuses.value.some((c) => c.id === campusId)) {
      selectedCampusId.value = campusId
    }
  }

  return {
    accessToken,
    actor,
    managedCampuses,
    selectedCampusId,
    initialized,
    loading,
    authError,
    isAuthenticated,
    isDutyAdmin,
    availableCampuses,
    activeCampus,
    wireHttpAuth,
    hydrateSession,
    login,
    logout,
    selectCampus,
    clearSession,
  }
})
