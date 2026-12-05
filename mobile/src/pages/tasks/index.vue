<script lang="ts" setup>
import type { MobileTaskStatus, MobileTaskSummary } from '@/api/task-model'
import { computed, onMounted, ref } from 'vue'
import { useToast } from 'wot-design-uni/components/wd-toast'
import { fetchMobileMyTasks } from '@/api/task'
import { buildTaskDetailUrl, deriveTaskStatusBadge } from '@/api/task-model'
import { useMobileAuthStore } from '@/store/auth'

defineOptions({
  name: 'MobileMyTasks',
})

definePage({
  style: {
    navigationStyle: 'default',
    navigationBarTitleText: '我的处置任务',
  },
})

const toast = useToast()
const authStore = useMobileAuthStore()

const statusFilter = ref<MobileTaskStatus | 'ALL'>('ALL')
const tasks = ref<MobileTaskSummary[]>([])
const total = ref(0)
const loading = ref(false)
const errorMessage = ref<string | null>(null)

const STATUS_TABS: Array<{ value: MobileTaskStatus | 'ALL', label: string }> = [
  { value: 'ALL', label: '全部' },
  { value: 'ASSIGNED', label: '已派发' },
  { value: 'IN_PROGRESS', label: '执行中' },
  { value: 'SUBMITTED', label: '待验收' },
  { value: 'ACCEPTED', label: '已通过' },
]

const isResponder = computed(() => authStore.actor?.role === 'RESPONDER')

async function loadTasks() {
  if (!authStore.accessToken) {
    errorMessage.value = '请先使用处置人员账号登录'
    return
  }
  if (!isResponder.value) {
    errorMessage.value = '当前入口仅限处置人员查询本人名下的协同处置任务'
    return
  }
  loading.value = true
  errorMessage.value = null
  try {
    const res = await fetchMobileMyTasks(authStore.accessToken, {
      status: statusFilter.value,
      page: 1,
      size: 50,
    })
    tasks.value = res.items
    total.value = res.total
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '加载本人协同任务失败'
    toast.error(errorMessage.value)
  }
  finally {
    loading.value = false
  }
}

function selectFilter(nextStatus: MobileTaskStatus | 'ALL') {
  statusFilter.value = nextStatus
  void loadTasks()
}

function openTaskDetail(taskId: string) {
  uni.navigateTo({
    url: buildTaskDetailUrl(taskId),
  })
}

onMounted(() => {
  void loadTasks()
})
</script>

<template>
  <view class="min-h-screen box-border bg-slate-50 px-4 py-4 pb-20">
    <wd-toast />

    <wd-card custom-class="!mx-0 !mb-4">
      <template #title>
        <view class="flex items-center justify-between gap-2">
          <text class="text-base font-bold text-slate-900">本人正式处置任务</text>
          <wd-tag type="primary" round>
            共 {{ total }} 项
          </wd-tag>
        </view>
      </template>

      <view class="mb-3 text-xs text-slate-500">
        仅展示经管理员人工确认后正式派发给本人的协同任务（未确认草案不会推送至此）。
      </view>

      <view class="flex flex-wrap gap-2">
        <wd-tag
          v-for="tab in STATUS_TABS"
          :key="tab.value"
          :type="statusFilter === tab.value ? 'primary' : 'default'"
          :plain="statusFilter !== tab.value"
          round
          @click="selectFilter(tab.value)"
        >
          {{ tab.label }}
        </wd-tag>
      </view>

      <template #footer>
        <wd-button block plain size="small" :loading="loading" @click="loadTasks">
          {{ loading ? '刷新中...' : '刷新本人任务' }}
        </wd-button>
      </template>
    </wd-card>

    <view v-if="errorMessage" class="mb-3 rounded-lg bg-red-50 p-3 text-xs text-red-700">
      {{ errorMessage }}
    </view>

    <template v-if="tasks.length > 0">
      <wd-card
        v-for="task in tasks"
        :key="task.taskId"
        custom-class="!mx-0 !mb-3"
      >
        <template #title>
          <view class="flex items-center justify-between gap-2">
            <text class="text-sm font-bold text-slate-900">{{ task.title }}</text>
            <wd-tag :type="deriveTaskStatusBadge(task.status).tagType" round>
              {{ deriveTaskStatusBadge(task.status).label }}
            </wd-tag>
          </view>
        </template>

        <wd-cell-group border>
          <wd-cell
            title="发生校区"
            :value="`${task.campusName} · ${task.incidentLocationSummary || '现场处置'}`"
          />
          <wd-cell title="事项性质">
            <wd-tag :type="task.required ? 'warning' : 'default'" plain round>
              {{ task.required ? '必办事项' : '可选事项' }}
            </wd-tag>
          </wd-cell>
          <wd-cell title="完成要求" :value="task.acceptanceCriteria" />
          <wd-cell title="派发时间（UTC）" :value="task.dispatchedAt" />
        </wd-cell-group>

        <template #footer>
          <wd-button block type="primary" size="small" @click="openTaskDetail(task.taskId)">
            查看任务详情与执行依据
          </wd-button>
        </template>
      </wd-card>
    </template>

    <wd-status-tip
      v-else-if="!loading && !errorMessage"
      image="content"
      tip="当前暂无派发给本人的正式协同任务"
    />
  </view>
</template>
