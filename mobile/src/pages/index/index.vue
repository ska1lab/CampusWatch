<script lang="ts" setup>
import type { MobileMockAccountPreset } from '@/api/auth-model'
import type { HealthResponse } from '@/api/health'
import { computed, onMounted, ref } from 'vue'
import { useToast } from 'wot-design-uni/components/wd-toast'
import { MOBILE_DEMO_PASSWORD, MOBILE_MOCK_PRESETS } from '@/api/auth-model'
import { fetchHealth, getHealthUrl } from '@/api/health'
import { buildReportEntryUrl } from '@/api/report-model'
import { useMobileAuthStore } from '@/store/auth'

defineOptions({
  name: 'Home',
})

definePage({
  type: 'home',
  style: {
    navigationStyle: 'default',
    navigationBarTitleText: 'CampusWatch',
  },
})

const toast = useToast()
const authStore = useMobileAuthStore()

const loginInput = ref('student.east1')
const passwordInput = ref(MOBILE_DEMO_PASSWORD)

const health = ref<HealthResponse | null>(null)
const healthLoading = ref(false)
const healthError = ref<string | null>(null)
const healthUrl = getHealthUrl()

const statusLabel = computed(() => {
  if (healthLoading.value)
    return 'CHECKING'
  return health.value?.status ?? 'OFFLINE'
})

const healthTagType = computed<'success' | 'warning' | 'danger' | 'primary'>(() => {
  if (healthLoading.value)
    return 'primary'
  if (!health.value)
    return 'danger'
  return health.value.status === 'UP' ? 'success' : 'warning'
})

function applyPreset(preset: MobileMockAccountPreset) {
  loginInput.value = preset.login
  passwordInput.value = MOBILE_DEMO_PASSWORD
}

async function handleLogin() {
  const login = loginInput.value.trim()
  if (!login || !passwordInput.value) {
    toast.warning('请填写模拟账号登录名与密码')
    return
  }
  try {
    const profile = await authStore.login({
      login,
      password: passwordInput.value,
    })
    toast.success(`已登录：${profile.displayName}`)
  }
  catch (err) {
    toast.error(err instanceof Error ? err.message : '登录失败')
  }
}

async function handleLogout() {
  await authStore.logout()
  toast.info('会话已注销')
}

function handleEntryClick(label: string, code?: string, path?: string) {
  if (code === 'MOBILE_REPORT_CREATE' || path === '/pages/report/index') {
    uni.navigateTo({
      url: buildReportEntryUrl({
        campusId: authStore.selectedReportingCampusId,
      }),
    })
    return
  }
  if (code === 'MOBILE_INBOX' || path === '/pages/inbox/index') {
    uni.navigateTo({
      url: '/pages/inbox/index',
    })
    return
  }
  if (code === 'MOBILE_KNOWLEDGE_QA' || path === '/pages/knowledge/index') {
    uni.navigateTo({
      url: '/pages/knowledge/index',
    })
    return
  }
  if (code === 'MOBILE_MY_TASKS' || path === '/pages/tasks/index') {
    uni.navigateTo({
      url: '/pages/tasks/index',
    })
    return
  }
  toast.info(`${label}入口已按当前角色开放（业务流程将在后续切片接入）`)
}

async function loadHealth() {
  healthLoading.value = true
  healthError.value = null
  try {
    health.value = await fetchHealth()
  }
  catch (err) {
    health.value = null
    healthError.value = err instanceof Error ? err.message : 'Unable to reach backend'
  }
  finally {
    healthLoading.value = false
  }
}

onMounted(() => {
  void authStore.hydrateSession()
  void loadHealth()
})
</script>

<template>
  <view class="min-h-screen box-border bg-slate-50 px-4 py-5 pb-24">
    <wd-toast />

    <!-- 未登录：模拟账号登录卡片 -->
    <wd-card v-if="!authStore.isAuthenticated" custom-class="!mx-0 !mb-4">
      <template #title>
        <view class="flex items-center justify-between">
          <text class="text-base font-bold text-slate-900">模拟账号登录</text>
          <wd-tag type="primary" round>
            Bearer 会话
          </wd-tag>
        </view>
      </template>

      <view v-if="authStore.authError" class="mb-3 rounded-lg bg-red-50 p-3 text-xs text-red-700">
        {{ authStore.authError }}
      </view>

      <wd-cell-group border>
        <wd-input
          v-model="loginInput"
          label="登录名"
          label-width="72px"
          clearable
          placeholder="如 student.east1 / responder.east1"
        />
        <wd-input
          v-model="passwordInput"
          label="密码"
          label-width="72px"
          show-password
          placeholder="请输入演示密码"
        />
      </wd-cell-group>

      <view class="mt-3 mb-2 text-xs text-slate-500">
        快速选择模拟身份（密码均为 {{ MOBILE_DEMO_PASSWORD }}）：
      </view>
      <view class="mb-3 flex flex-wrap gap-2">
        <wd-tag
          v-for="preset in MOBILE_MOCK_PRESETS"
          :key="preset.login"
          :type="loginInput === preset.login ? 'primary' : 'default'"
          plain
          round
          @click="applyPreset(preset)"
        >
          {{ preset.label }}
        </wd-tag>
      </view>

      <template #footer>
        <wd-button block type="primary" :loading="authStore.loading" @click="handleLogin">
          {{ authStore.loading ? '正在登录...' : '登录进入角色入口' }}
        </wd-button>
      </template>
    </wd-card>

    <!-- 师生用户入口：安全上报 + 跨校区发生地选择 -->
    <template v-else-if="authStore.portal.mode === 'STUDENT_PORTAL' && authStore.actor">
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex items-center justify-between">
            <text class="text-base font-bold text-slate-900">师生安全上报入口</text>
            <wd-tag type="success" round>
              {{ authStore.portal.roleLabel }}
            </wd-tag>
          </view>
        </template>

        <wd-cell-group border>
          <wd-cell title="当前身份" :value="authStore.actor.displayName" />
          <wd-cell title="所属校区" :value="authStore.actor.homeCampus.name" />
        </wd-cell-group>

        <view class="mt-3 mb-2 flex items-center justify-between">
          <text class="text-xs font-medium text-slate-700">选择上报事件发生校区（支持跨校区）</text>
          <wd-tag v-if="authStore.isCrossCampusReport" type="warning" round>
            异校区上报
          </wd-tag>
        </view>

        <wd-cell-group border>
          <wd-cell
            v-for="campus in authStore.reportingCampuses"
            :key="campus.id"
            :title="`${campus.name}（${campus.code}）`"
            :label="campus.id === authStore.actor.homeCampus.id ? '本人所属校区' : '异校区发生地'"
            clickable
            @click="authStore.selectReportingCampus(campus.id)"
          >
            <wd-tag
              :type="authStore.selectedReportingCampusId === campus.id ? 'primary' : 'default'"
              round
            >
              {{ authStore.selectedReportingCampusId === campus.id ? '已选地点' : '选择' }}
            </wd-tag>
          </wd-cell>
        </wd-cell-group>

        <view class="mt-3">
          <wd-cell-group border>
            <wd-cell
              v-for="entry in authStore.portal.entries"
              :key="entry.code"
              :title="entry.label"
              :label="entry.path"
              is-link
              clickable
              @click="handleEntryClick(entry.label, entry.code, entry.path)"
            />
          </wd-cell-group>
        </view>

        <template #footer>
          <view class="flex gap-2">
            <wd-button
              type="primary"
              custom-class="flex-1"
              @click="handleEntryClick(`安全上报（${authStore.selectedReportingCampus?.name ?? '待选校区'}）`, 'MOBILE_REPORT_CREATE', '/pages/report/index')"
            >
              发起安全上报
            </wd-button>
            <wd-button plain type="error" @click="handleLogout">
              退出
            </wd-button>
          </view>
        </template>
      </wd-card>
    </template>

    <!-- 处置人员入口：仅展示本人协同任务入口 -->
    <template v-else-if="authStore.portal.mode === 'RESPONDER_PORTAL' && authStore.actor">
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex items-center justify-between">
            <text class="text-base font-bold text-slate-900">处置人员任务入口</text>
            <wd-tag type="warning" round>
              {{ authStore.portal.roleLabel }}
            </wd-tag>
          </view>
        </template>

        <wd-cell-group border>
          <wd-cell title="当前身份" :value="authStore.actor.displayName" />
          <wd-cell title="所属校区" :value="authStore.actor.homeCampus.name" />
        </wd-cell-group>

        <view class="mt-3">
          <wd-cell-group border>
            <wd-cell
              v-for="entry in authStore.portal.entries"
              :key="entry.code"
              :title="entry.label"
              :label="entry.path"
              is-link
              clickable
              @click="handleEntryClick(entry.label, entry.code, entry.path)"
            />
          </wd-cell-group>
        </view>

        <template #footer>
          <view class="flex gap-2">
            <wd-button
              type="primary"
              custom-class="flex-1"
              @click="handleEntryClick('我的处置任务', 'MOBILE_MY_TASKS', '/pages/tasks/index')"
            >
              查看本人任务
            </wd-button>
            <wd-button plain type="error" @click="handleLogout">
              退出
            </wd-button>
          </view>
        </template>
      </wd-card>
    </template>

    <!-- 管理员登录移动端：明确引导至 Web 控制台并展示授权校区 -->
    <template v-else-if="authStore.actor">
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex items-center justify-between">
            <text class="text-base font-bold text-slate-900">值班管理员账号</text>
            <wd-tag type="primary" round>
              Web 工作台角色
            </wd-tag>
          </view>
        </template>

        <view class="mb-3 rounded-lg bg-amber-50 p-3 text-xs text-amber-800">
          值班管理员请使用桌面端 Web 控制台执行受理、定级与派发。当前账号获授权管理校区如下：
        </view>

        <wd-cell-group border>
          <wd-cell
            v-for="campus in authStore.actor.authorizedCampuses"
            :key="campus.id"
            :title="campus.name"
            :value="campus.code"
          />
        </wd-cell-group>

        <template #footer>
          <wd-button block plain type="error" @click="handleLogout">
            退出登录并切换移动端账号
          </wd-button>
        </template>
      </wd-card>
    </template>

    <!-- 系统健康状态卡片（保留黄金样例连通探测） -->
    <wd-card title="CampusWatch" custom-class="!mx-0">
      <template #title>
        <view class="flex items-center justify-between">
          <text class="text-base font-bold text-slate-900">后端连通状态</text>
          <wd-tag :type="healthTagType" round>
            {{ statusLabel }}
          </wd-tag>
        </view>
      </template>

      <view class="mb-3 break-all text-xs text-slate-500">
        {{ healthUrl }}
      </view>

      <wd-cell-group v-if="health" border>
        <wd-cell title="Service" :value="health.service" />
        <wd-cell title="Database" :value="health.database" />
        <wd-cell title="Timestamp" :value="health.timestamp" />
      </wd-cell-group>

      <view v-else-if="healthError" class="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red-700">
        {{ healthError }}
      </view>

      <template #footer>
        <wd-button block plain type="primary" :loading="healthLoading" @click="loadHealth">
          {{ healthLoading ? 'Checking...' : 'Refresh Status' }}
        </wd-button>
      </template>
    </wd-card>
  </view>
</template>
