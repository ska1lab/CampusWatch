<script lang="ts" setup>
import type { MobileTaskDetail } from '@/api/task-model'
import { onLoad } from '@dcloudio/uni-app'
import { computed, ref } from 'vue'
import { useToast } from 'wot-design-uni/components/wd-toast'
import { fetchMobileTaskDetail } from '@/api/task'
import { deriveTaskStatusBadge } from '@/api/task-model'
import { useMobileAuthStore } from '@/store/auth'

defineOptions({
  name: 'MobileTaskDetail',
})

definePage({
  style: {
    navigationStyle: 'default',
    navigationBarTitleText: '协同任务详情',
  },
})

const toast = useToast()
const authStore = useMobileAuthStore()

const taskId = ref('')
const detail = ref<MobileTaskDetail | null>(null)
const loading = ref(false)
const errorMessage = ref<string | null>(null)

const statusBadge = computed(() =>
  detail.value ? deriveTaskStatusBadge(detail.value.status) : null,
)

async function loadDetail() {
  if (!authStore.accessToken || !taskId.value) {
    errorMessage.value = '缺少有效会话或任务标识'
    return
  }
  loading.value = true
  errorMessage.value = null
  try {
    detail.value = await fetchMobileTaskDetail(authStore.accessToken, taskId.value)
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '加载协同任务详情失败'
    toast.error(errorMessage.value)
  }
  finally {
    loading.value = false
  }
}

onLoad((query) => {
  taskId.value = typeof query?.taskId === 'string' ? query.taskId : ''
  void loadDetail()
})
</script>

<template>
  <view class="min-h-screen box-border bg-slate-50 px-4 py-4 pb-20">
    <wd-toast />

    <view v-if="errorMessage" class="mb-3 rounded-lg bg-red-50 p-3 text-xs text-red-700">
      {{ errorMessage }}
    </view>

    <template v-if="detail">
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex items-center justify-between gap-2">
            <text class="text-base font-bold text-slate-900">{{ detail.title }}</text>
            <wd-tag v-if="statusBadge" :type="statusBadge.tagType" round>
              {{ statusBadge.label }}
            </wd-tag>
          </view>
        </template>

        <wd-cell-group border>
          <wd-cell title="负责人" :value="detail.currentAssigneeName" />
          <wd-cell title="事项性质">
            <wd-tag :type="detail.required ? 'warning' : 'default'" round>
              {{ detail.required ? '必办事项' : '可选事项' }}
            </wd-tag>
          </wd-cell>
          <wd-cell title="事项说明" :value="detail.requirementDescription" />
          <wd-cell title="完成与验收标准" :value="detail.acceptanceCriteria" />
          <wd-cell title="派发管理员" :value="detail.dispatchedByName" />
          <wd-cell title="派发时间（UTC）" :value="detail.dispatchedAt" />
        </wd-cell-group>

        <template #footer>
          <wd-button block plain size="small" :loading="loading" @click="loadDetail">
            刷新最新任务状态
          </wd-button>
        </template>
      </wd-card>

      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <text class="text-base font-bold text-slate-900">关联事件必要摘要</text>
        </template>

        <wd-cell-group border>
          <wd-cell title="发生校区" :value="detail.incidentSummary.campusName" />
          <wd-cell title="现场地点" :value="detail.incidentSummary.locationSummary || '见任务要求'" />
          <wd-cell title="事件阶段" :value="detail.incidentSummary.phase" />
          <wd-cell title="风险等级" :value="detail.incidentSummary.currentRisk || '未定级'" />
          <wd-cell
            v-if="detail.incidentSummary.primaryWarningTitle"
            title="关联主预警"
            :value="detail.incidentSummary.primaryWarningTitle"
          />
        </wd-cell-group>

        <view v-if="detail.attachments.length > 0" class="mt-3 flex flex-wrap gap-2">
          <wd-tag
            v-for="att in detail.attachments"
            :key="att.fileId"
            type="primary"
            plain
            round
          >
            现场附件：{{ att.originalFilename }}
          </wd-tag>
        </view>
      </wd-card>

      <wd-card v-if="detail.basisCitations.length > 0" custom-class="!mx-0">
        <template #title>
          <text class="text-base font-bold text-slate-900">派发依据条款快照</text>
        </template>

        <view class="flex flex-col gap-2">
          <view
            v-for="cit in detail.basisCitations"
            :key="cit.clauseVersionId"
            class="rounded-lg border border-slate-200 p-3 text-xs"
          >
            <view class="font-medium text-slate-900">
              《{{ cit.sourceTitle }}》v{{ cit.edition }} · {{ cit.locator }}
            </view>
            <view class="mt-1 text-slate-600">
              {{ cit.supportedStatement }}
            </view>
          </view>
        </view>
      </wd-card>
    </template>

    <wd-status-tip
      v-else-if="!loading"
      image="content"
      tip="未找到该协同任务或无权查看"
    />
  </view>
</template>
