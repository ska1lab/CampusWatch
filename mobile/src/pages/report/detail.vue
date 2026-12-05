<script lang="ts" setup>
import type { MobileAssistantRunDetail } from '@/api/assistant-model'
import type {
  ReportDetailResponse,
  ReportProgressResponse,
  UploadedReportFile,
} from '@/api/report-model'
import { onLoad } from '@dcloudio/uni-app'
import { computed, ref } from 'vue'
import { useToast } from 'wot-design-uni/components/wd-toast'
import { runMobileReportFollowUp } from '@/api/assistant'
import { formatMissingFactsDraftReply } from '@/api/assistant-model'
import {
  addMobileReportSupplement,
  fetchMobileReportDetail,
  fetchMobileReportProgress,
  uploadMobileReportAttachment,
} from '@/api/report'
import {
  canAddSupplement,
  deriveReviewStatusBadge,
  deriveRiskBadge,
  generateMobileIdempotencyKey,
  resolvePhaseLabel,
  validateSupplementForm,
} from '@/api/report-model'
import { useMobileAuthStore } from '@/store/auth'

defineOptions({
  name: 'MobileReportDetail',
})

definePage({
  style: {
    navigationStyle: 'default',
    navigationBarTitleText: '本人上报进度与补充',
  },
})

const toast = useToast()
const authStore = useMobileAuthStore()

const reportId = ref('')
const detail = ref<ReportDetailResponse | null>(null)
const progress = ref<ReportProgressResponse | null>(null)
const loading = ref(false)
const errorMessage = ref<string | null>(null)

const supplementContent = ref('')
const supplementFiles = ref<UploadedReportFile[]>([])
const uploading = ref(false)
const submittingSupplement = ref(false)
const runningFollowUp = ref(false)
const followUpPreview = ref('')
const followUpRun = ref<MobileAssistantRunDetail | null>(null)

const reviewBadge = computed(() =>
  detail.value ? deriveReviewStatusBadge(detail.value.reviewStatus) : null,
)
const riskBadge = computed(() =>
  progress.value?.linkedIncident
    ? deriveRiskBadge(progress.value.linkedIncident.currentRisk)
    : null,
)
const allowSupplement = computed(() =>
  detail.value ? canAddSupplement(detail.value.reviewStatus) : false,
)

async function loadData() {
  if (!authStore.accessToken || !reportId.value) {
    errorMessage.value = '缺少有效会话或上报标识'
    return
  }
  loading.value = true
  errorMessage.value = null
  try {
    const [fetchedDetail, fetchedProgress] = await Promise.all([
      fetchMobileReportDetail(authStore.accessToken, reportId.value),
      fetchMobileReportProgress(authStore.accessToken, reportId.value),
    ])
    detail.value = fetchedDetail
    progress.value = fetchedProgress
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '加载上报进度失败'
    toast.error(errorMessage.value)
  }
  finally {
    loading.value = false
  }
}

function handleChooseSupplementPhoto() {
  if (!authStore.accessToken) {
    return
  }
  uni.chooseImage({
    count: 1,
    sizeType: ['compressed', 'original'],
    success: async (chooseRes) => {
      const filePath = Array.isArray(chooseRes.tempFilePaths)
        ? chooseRes.tempFilePaths[0]
        : chooseRes.tempFilePaths
      if (!filePath || !authStore.accessToken) {
        return
      }
      uploading.value = true
      try {
        const uploaded = await uploadMobileReportAttachment(authStore.accessToken, filePath)
        supplementFiles.value = [...supplementFiles.value, uploaded]
        toast.success(`已上传补交照片：${uploaded.originalFilename}`)
      }
      catch (err) {
        toast.error(err instanceof Error ? err.message : '上传补交照片失败')
      }
      finally {
        uploading.value = false
      }
    },
  })
}

function removeSupplementFile(fileId: string) {
  supplementFiles.value = supplementFiles.value.filter(f => f.fileId !== fileId)
}

async function handleSubmitSupplement() {
  if (!authStore.accessToken || !detail.value || !allowSupplement.value) {
    return
  }
  const validationError = validateSupplementForm({
    content: supplementContent.value,
    attachmentIds: supplementFiles.value.map(f => f.fileId),
  })
  if (validationError) {
    toast.warning(validationError)
    return
  }
  submittingSupplement.value = true
  try {
    await addMobileReportSupplement(
      authStore.accessToken,
      detail.value.reportId,
      {
        content: supplementContent.value,
        attachmentIds: supplementFiles.value.map(f => f.fileId),
      },
      generateMobileIdempotencyKey('mobile-sup'),
    )
    supplementContent.value = ''
    supplementFiles.value = []
    toast.success('补充材料已追加（原上报记录与提交时间保持不变）')
    await loadData()
  }
  catch (err) {
    toast.error(err instanceof Error ? err.message : '提交补充材料失败')
  }
  finally {
    submittingSupplement.value = false
  }
}

async function handleAskFollowUp() {
  if (!authStore.accessToken || !detail.value) {
    return
  }
  runningFollowUp.value = true
  followUpPreview.value = ''
  try {
    const res = await runMobileReportFollowUp(
      authStore.accessToken,
      {
        reportId: detail.value.reportId,
        instruction: '请针对我本人这份上报指出影响判断的缺失现场事实',
        parentRunId: followUpRun.value?.runId ?? null,
      },
      {
        idempotencyKey: generateMobileIdempotencyKey('mobile-followup'),
        onPreviewUpdate: (text) => {
          followUpPreview.value = text
        },
      },
    )
    followUpRun.value = res.run
    if (res.run.missingFacts.length > 0) {
      toast.info(`智能体提示补充 ${res.run.missingFacts.length} 项现场事实`)
    }
    else {
      toast.success('当前上报事实较完整')
    }
  }
  catch (err) {
    toast.error(err instanceof Error ? err.message : '发起智能体追问失败')
  }
  finally {
    runningFollowUp.value = false
  }
}

function handlePrefillFollowUpReply() {
  if (!followUpRun.value || followUpRun.value.missingFacts.length === 0) {
    return
  }
  const template = formatMissingFactsDraftReply(followUpRun.value.missingFacts)
  supplementContent.value = supplementContent.value.trim()
    ? `${supplementContent.value.trim()}\n${template}`
    : template
}

onLoad((query) => {
  reportId.value = typeof query?.reportId === 'string' ? query.reportId : ''
  void loadData()
})
</script>

<template>
  <view class="min-h-screen box-border bg-slate-50 px-4 py-4 pb-20">
    <wd-toast />

    <view v-if="errorMessage" class="mb-3 rounded-lg bg-red-50 p-3 text-xs text-red-700">
      {{ errorMessage }}
    </view>

    <template v-if="detail && progress">
      <!-- 本人进度摘要卡片（与其他上报人严格隔离） -->
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex items-center justify-between gap-2">
            <text class="text-base font-bold text-slate-900">本人进度摘要</text>
            <wd-tag v-if="reviewBadge" :type="reviewBadge.tagType" round>
              {{ reviewBadge.label }}
            </wd-tag>
          </view>
        </template>

        <view class="mb-3 rounded-lg bg-slate-50 p-3 text-sm text-slate-800">
          {{ progress.statusSummary }}
        </view>

        <wd-cell-group border>
          <wd-cell title="发生校区" :value="progress.occurredCampusName" />
          <wd-cell title="发生地点" :value="progress.location" />
          <wd-cell title="原提交时间（UTC）" :value="progress.submittedAt" />
          <wd-cell v-if="progress.reviewReason" title="审核说明" :value="progress.reviewReason" />
          <template v-if="progress.linkedIncident">
            <wd-cell title="当前事件校区" :value="progress.linkedIncident.campusName" />
            <wd-cell title="当前事件编号" :value="progress.linkedIncident.incidentId" />
            <wd-cell
              title="关联事件阶段"
              :value="resolvePhaseLabel(progress.linkedIncident.phase)"
            />
            <wd-cell title="事件风险等级">
              <wd-tag v-if="riskBadge" :type="riskBadge.tagType" round>
                {{ riskBadge.label }}
              </wd-tag>
            </wd-cell>
            <wd-cell
              v-if="progress.linkedIncident.primaryWarningTitle"
              title="关联主预警"
              :value="progress.linkedIncident.primaryWarningTitle"
            />
          </template>
        </wd-cell-group>

        <template #footer>
          <wd-button block plain size="small" :loading="loading" @click="loadData">
            刷新最新进度
          </wd-button>
        </template>
      </wd-card>

      <!-- 原始上报与历次补充 -->
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <text class="text-base font-bold text-slate-900">原始上报与补充记录</text>
        </template>

        <view class="mb-3 whitespace-pre-wrap rounded-lg bg-slate-50 p-3 text-sm text-slate-800">
          {{ detail.description }}
        </view>

        <view v-if="detail.sourceDelivery" class="mb-3 text-xs text-slate-500">
          来源预警：{{ detail.sourceDelivery.title }}（第 {{ detail.sourceDelivery.seq }} 次投递）
        </view>

        <view v-if="detail.attachments.length > 0" class="mb-3 flex flex-wrap gap-2">
          <wd-tag
            v-for="att in detail.attachments"
            :key="att.fileId"
            type="primary"
            plain
            round
          >
            初报附件：{{ att.originalFilename }}
          </wd-tag>
        </view>

        <view v-if="detail.supplements.length > 0" class="flex flex-col gap-2">
          <view class="text-xs font-medium text-slate-600">
            已追加补充（{{ detail.supplements.length }} 次）：
          </view>
          <view
            v-for="sup in detail.supplements"
            :key="sup.supplementId"
            class="rounded-lg border border-slate-200 p-3 text-xs text-slate-700"
          >
            <view class="mb-1 text-slate-400">
              {{ sup.createdAt }}
            </view>
            <view v-if="sup.content" class="whitespace-pre-wrap">
              {{ sup.content }}
            </view>
            <view v-if="sup.attachments.length > 0" class="mt-2 flex flex-wrap gap-1">
              <wd-tag
                v-for="att in sup.attachments"
                :key="att.fileId"
                type="success"
                plain
                round
              >
                {{ att.originalFilename }}
              </wd-tag>
            </view>
          </view>
        </view>
      </wd-card>

      <!-- 智能体针对本人上报的缺失事实追问（严格隔离其他上报人材料） -->
      <wd-card v-if="allowSupplement" custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex items-center justify-between gap-2">
            <text class="text-base font-bold text-slate-900">智能体缺失事实核对</text>
            <wd-tag type="primary" plain round>
              仅本人上报
            </wd-tag>
          </view>
        </template>

        <view class="mb-3 text-xs text-slate-500">
          智能体仅基于您本人提交的上报与补充材料检查影响处置判断的缺失事实，不会访问其他上报人的资料。
        </view>

        <view
          v-if="runningFollowUp && followUpPreview"
          class="mb-3 whitespace-pre-wrap rounded-lg bg-slate-50 p-3 text-xs text-slate-700"
        >
          {{ followUpPreview }}
        </view>

        <template v-else-if="followUpRun">
          <view class="mb-3 whitespace-pre-wrap rounded-lg bg-slate-50 p-3 text-xs text-slate-800">
            {{ followUpRun.summaryText }}
          </view>
          <view v-if="followUpRun.missingFacts.length > 0" class="mb-3 flex flex-col gap-2">
            <view
              v-for="mf in followUpRun.missingFacts"
              :key="mf.field"
              class="rounded-lg border border-amber-200 bg-amber-50 p-2.5 text-xs text-amber-900"
            >
              <view class="font-medium">
                {{ mf.label }}{{ mf.required ? '（建议必填）' : '（可选）' }}
              </view>
              <view class="mt-0.5 text-amber-800">
                {{ mf.prompt }}
              </view>
            </view>
          </view>
        </template>

        <template #footer>
          <view class="flex gap-2">
            <wd-button
              type="primary"
              plain
              size="small"
              custom-class="flex-1"
              :loading="runningFollowUp"
              @click="handleAskFollowUp"
            >
              {{ runningFollowUp ? '核对中...' : '检查待补充事实' }}
            </wd-button>
            <wd-button
              v-if="followUpRun && followUpRun.missingFacts.length > 0"
              type="warning"
              size="small"
              @click="handlePrefillFollowUpReply"
            >
              填入补充模板
            </wd-button>
          </view>
        </template>
      </wd-card>

      <!-- 追加补充说明或后补照片 -->
      <wd-card v-if="allowSupplement" custom-class="!mx-0">
        <template #title>
          <view class="flex items-center justify-between">
            <text class="text-base font-bold text-slate-900">补充信息 / 补交照片</text>
            <wd-tag v-if="detail.reviewStatus === 'NEEDS_INFO'" type="warning" round>
              提交后自动重回待审
            </wd-tag>
          </view>
        </template>

        <wd-cell-group border>
          <wd-textarea
            v-model="supplementContent"
            label="补充说明"
            label-width="76px"
            :maxlength="4000"
            show-word-limit
            placeholder="回应管理员追问或补充现场新变化（也可仅上传照片）"
          />
        </wd-cell-group>

        <view class="mt-3 flex flex-col gap-2">
          <view class="flex items-center justify-between">
            <text class="text-xs text-slate-600">补交现场照片（可选）</text>
            <wd-button
              size="small"
              plain
              type="primary"
              :loading="uploading"
              @click="handleChooseSupplementPhoto"
            >
              {{ uploading ? '上传中...' : '选择照片' }}
            </wd-button>
          </view>

          <view v-if="supplementFiles.length > 0" class="flex flex-wrap gap-2">
            <wd-tag
              v-for="file in supplementFiles"
              :key="file.fileId"
              type="success"
              closable
              round
              @close="removeSupplementFile(file.fileId)"
            >
              {{ file.originalFilename }}
            </wd-tag>
          </view>
        </view>

        <template #footer>
          <wd-button
            block
            type="primary"
            :loading="submittingSupplement"
            @click="handleSubmitSupplement"
          >
            {{ submittingSupplement ? '正在提交补充...' : '追加提交补充材料' }}
          </wd-button>
        </template>
      </wd-card>
    </template>

    <wd-status-tip
      v-else-if="!loading"
      image="content"
      tip="未找到该上报记录或无权查看"
    />
  </view>
</template>
