<script lang="ts" setup>
import type { UploadedReportFile } from '@/api/report-model'
import type { MobileTaskDetail, MobileTaskFeedbackKind } from '@/api/task-model'
import { onLoad } from '@dcloudio/uni-app'
import { computed, ref } from 'vue'
import { useToast } from 'wot-design-uni/components/wd-toast'
import {
  fetchMobileTaskDetail,
  submitMobileTaskFeedback,
  uploadMobileFeedbackAttachment,
} from '@/api/task'
import {
  canResponderSubmitFeedback,
  deriveFeedbackKindLabel,
  deriveReviewResultBadge,
  deriveTaskStatusBadge,
  findLatestRejectionReason,
  generateMobileTaskIdempotencyKey,
  validateTaskFeedbackForm,
} from '@/api/task-model'
import { useMobileAuthStore } from '@/store/auth'

defineOptions({
  name: 'MobileTaskDetail',
})

definePage({
  style: {
    navigationStyle: 'default',
    navigationBarTitleText: '协同任务详情与反馈',
  },
})

const toast = useToast()
const authStore = useMobileAuthStore()

const taskId = ref('')
const detail = ref<MobileTaskDetail | null>(null)
const loading = ref(false)
const errorMessage = ref<string | null>(null)

// Feedback form state
const feedbackKind = ref<MobileTaskFeedbackKind>('PROGRESS')
const feedbackContent = ref('')
const uploadedFiles = ref<UploadedReportFile[]>([])
const uploading = ref(false)
const submitting = ref(false)

const statusBadge = computed(() =>
  detail.value ? deriveTaskStatusBadge(detail.value.status) : null,
)

const canSubmit = computed(() => (detail.value ? canResponderSubmitFeedback(detail.value) : false))

const rejectionNotice = computed(() =>
  detail.value && detail.value.status === 'IN_PROGRESS'
    ? findLatestRejectionReason(detail.value)
    : null,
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

function handleChooseAttachment() {
  if (!authStore.accessToken) {
    toast.error('请先登录处置人员账号')
    return
  }
  uni.chooseImage({
    count: 1,
    success: async (res) => {
      const path = Array.isArray(res.tempFilePaths) ? res.tempFilePaths[0] : ''
      if (!path) {
        return
      }
      uploading.value = true
      try {
        const uploaded = await uploadMobileFeedbackAttachment(authStore.accessToken!, path)
        uploadedFiles.value.push(uploaded)
        toast.success(`已上传：${uploaded.originalFilename}`)
      }
      catch (err) {
        toast.error(err instanceof Error ? err.message : '上传现场附件失败')
      }
      finally {
        uploading.value = false
      }
    },
  })
}

function removeUploadedFile(index: number) {
  uploadedFiles.value.splice(index, 1)
}

async function handleSubmitFeedback() {
  if (!authStore.accessToken || !detail.value) {
    return
  }
  const input = {
    kind: feedbackKind.value,
    content: feedbackContent.value,
    expectedTaskVersion: detail.value.version,
    attachmentIds: uploadedFiles.value.map(f => f.fileId),
  }
  const validationError = validateTaskFeedbackForm(input)
  if (validationError) {
    toast.warning(validationError)
    return
  }
  submitting.value = true
  errorMessage.value = null
  try {
    const res = await submitMobileTaskFeedback(
      authStore.accessToken,
      detail.value.taskId,
      input,
      generateMobileTaskIdempotencyKey('mobile-fb'),
    )
    detail.value = res.task
    feedbackContent.value = ''
    uploadedFiles.value = []
    toast.success(
      input.kind === 'FINAL_RESULT'
        ? '最终结果已提交，等待管理员验收'
        : '阶段进度反馈已记录',
    )
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '提交任务反馈失败'
    toast.error(errorMessage.value)
  }
  finally {
    submitting.value = false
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
      <wd-notice-bar
        v-if="rejectionNotice"
        type="warning"
        :text="`管理员退回补充：${rejectionNotice}`"
        custom-class="!mb-3 !rounded-lg"
      />

      <wd-notice-bar
        v-else-if="detail.status === 'SUBMITTED'"
        type="info"
        text="已提交最终结果，当前处于待验收状态，请等待值班管理员审核。"
        custom-class="!mb-3 !rounded-lg"
      />

      <wd-notice-bar
        v-else-if="detail.status === 'CANCELLED'"
        type="danger"
        :text="
          detail.requirementWaived
            ? `任务已撤销且对应必办事项已豁免：${detail.requirementWaiverReason || ''}`
            : '该协同任务已被管理员撤销。'
        "
        custom-class="!mb-3 !rounded-lg"
      />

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
          <wd-cell title="任务版本" :value="`v${detail.version}（负责轮次 ${detail.assignmentVersion}）`" />
          <wd-cell title="派发管理员" :value="detail.dispatchedByName" />
          <wd-cell title="派发时间（UTC）" :value="detail.dispatchedAt" />
        </wd-cell-group>

        <template #footer>
          <wd-button block plain size="small" :loading="loading" @click="loadDetail">
            刷新最新任务与验收状态
          </wd-button>
        </template>
      </wd-card>

      <!-- Responder Feedback Form -->
      <wd-card v-if="canSubmit" custom-class="!mx-0 !mb-4">
        <template #title>
          <text class="text-base font-bold text-slate-900">提交处置进度或最终结果</text>
        </template>

        <view class="flex flex-col gap-3">
          <wd-radio-group v-model="feedbackKind" inline shape="button">
            <wd-radio value="PROGRESS">
              阶段进度
            </wd-radio>
            <wd-radio value="FINAL_RESULT">
              最终结果（待验收）
            </wd-radio>
          </wd-radio-group>

          <wd-textarea
            v-model="feedbackContent"
            placeholder="请填写现场处置进展、实测情况或完成结果说明..."
            :maxlength="4000"
            show-word-limit
            auto-height
          />

          <view class="flex flex-wrap items-center gap-2">
            <wd-button
              size="small"
              plain
              type="primary"
              :loading="uploading"
              @click="handleChooseAttachment"
            >
              上传现场照片（FEEDBACK_ATTACHMENT）
            </wd-button>
          </view>

          <view v-if="uploadedFiles.length > 0" class="flex flex-wrap gap-2">
            <wd-tag
              v-for="(f, idx) in uploadedFiles"
              :key="f.fileId"
              type="primary"
              plain
              round
              closable
              @close="removeUploadedFile(idx)"
            >
              {{ f.originalFilename }}
            </wd-tag>
          </view>
        </view>

        <template #footer>
          <wd-button
            block
            type="primary"
            :loading="submitting"
            @click="handleSubmitFeedback"
          >
            {{ feedbackKind === 'FINAL_RESULT' ? '提交最终结果等待验收' : '提交阶段进度反馈' }}
          </wd-button>
        </template>
      </wd-card>

      <!-- Feedback & Review History -->
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <text class="text-base font-bold text-slate-900">
            我的反馈与管理员验收记录（{{ detail.feedbacks.length }}）
          </text>
        </template>

        <view v-if="detail.feedbacks.length === 0" class="py-3 text-center text-xs text-slate-500">
          暂无反馈记录，请在上方提交阶段进度或最终结果。
        </view>

        <view v-else class="flex flex-col gap-3">
          <view
            v-for="fb in detail.feedbacks"
            :key="fb.feedbackId"
            class="rounded-lg border border-slate-200 bg-white p-3 text-xs"
          >
            <view class="flex items-center justify-between gap-2">
              <wd-tag :type="fb.kind === 'FINAL_RESULT' ? 'primary' : 'default'" round>
                {{ deriveFeedbackKindLabel(fb.kind) }}
              </wd-tag>
              <text class="text-slate-400">{{ fb.submittedAt }}</text>
            </view>

            <view class="mt-2 text-sm text-slate-800">
              {{ fb.content }}
            </view>

            <view class="mt-1 text-slate-500">
              提交人：{{ fb.authorName }} · 轮次 {{ fb.assignmentVersion }} · v{{ fb.taskVersion }}
            </view>

            <view v-if="fb.attachments.length > 0" class="mt-2 flex flex-wrap gap-1.5">
              <wd-tag
                v-for="att in fb.attachments"
                :key="att.fileId"
                type="primary"
                plain
                round
              >
                附件：{{ att.originalFilename }}
              </wd-tag>
            </view>

            <view v-if="fb.review" class="mt-2 rounded bg-slate-50 p-2">
              <view class="flex items-center justify-between gap-2">
                <wd-tag :type="deriveReviewResultBadge(fb.review.result).tagType" round>
                  {{ deriveReviewResultBadge(fb.review.result).label }}
                </wd-tag>
                <text class="text-slate-400">{{ fb.review.reviewedAt }}</text>
              </view>
              <view class="mt-1 text-slate-700">
                审核人：{{ fb.review.adminName }}
                <text v-if="fb.review.reason"> · {{ fb.review.reason }}</text>
              </view>
            </view>
          </view>
        </view>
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
