<script lang="ts" setup>
import type { ReportListItem, UploadedReportFile } from '@/api/report-model'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { computed, ref } from 'vue'
import { useToast } from 'wot-design-uni/components/wd-toast'
import {
  createMobileReport,
  fetchMobileMyReports,
  uploadMobileReportAttachment,
} from '@/api/report'
import {
  deriveReviewStatusBadge,
  generateMobileIdempotencyKey,
  parseWarningEntryQuery,
  validateCreateReportForm,
} from '@/api/report-model'
import { useMobileAuthStore } from '@/store/auth'

defineOptions({
  name: 'MobileReportIndex',
})

definePage({
  style: {
    navigationStyle: 'default',
    navigationBarTitleText: '安全现场上报',
  },
})

const toast = useToast()
const authStore = useMobileAuthStore()

const selectedCampusId = ref<string>('')
const locationInput = ref('')
const descriptionInput = ref('')
const sourceDeliveryId = ref<string | null>(null)
const sourceTitle = ref<string | null>(null)
const uploadedFiles = ref<UploadedReportFile[]>([])

const submitting = ref(false)
const uploading = ref(false)
const loadingList = ref(false)
const myReports = ref<ReportListItem[]>([])
const errorMessage = ref<string | null>(null)
const pendingIdempotencyKey = ref<string | null>(null)

const isStudentStaff = computed(() => authStore.actor?.role === 'STUDENT_STAFF')
const campusOptions = computed(() => {
  if (authStore.reportingCampuses.length > 0) {
    return authStore.reportingCampuses
  }
  return authStore.actor ? [authStore.actor.homeCampus] : []
})
const isCrossCampus = computed(() => {
  if (!authStore.actor || !selectedCampusId.value) {
    return false
  }
  return selectedCampusId.value !== authStore.actor.homeCampus.id
})

function ensureCampusSelected(preferredCampusId?: string | null) {
  if (preferredCampusId && campusOptions.value.some(c => c.id === preferredCampusId)) {
    selectedCampusId.value = preferredCampusId
    return
  }
  if (!selectedCampusId.value) {
    selectedCampusId.value
      = authStore.selectedReportingCampusId
        ?? authStore.actor?.homeCampus.id
        ?? campusOptions.value[0]?.id
        ?? ''
  }
}

function clearSourceWarning() {
  sourceDeliveryId.value = null
  sourceTitle.value = null
}

function handleChoosePhoto() {
  if (!authStore.accessToken) {
    toast.warning('请先登录师生模拟账号')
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
        uploadedFiles.value = [...uploadedFiles.value, uploaded]
        toast.success(`已上传附件：${uploaded.originalFilename}`)
      }
      catch (err) {
        toast.error(err instanceof Error ? err.message : '附件上传失败')
      }
      finally {
        uploading.value = false
      }
    },
  })
}

function removeUploadedFile(fileId: string) {
  uploadedFiles.value = uploadedFiles.value.filter(f => f.fileId !== fileId)
}

async function handleSubmitReport() {
  if (!authStore.accessToken || !isStudentStaff.value) {
    toast.warning('仅师生账号可提交现场上报')
    return
  }
  errorMessage.value = null
  const validationError = validateCreateReportForm({
    occurredCampusId: selectedCampusId.value,
    location: locationInput.value,
    description: descriptionInput.value,
    sourceDeliveryId: sourceDeliveryId.value,
    attachmentIds: uploadedFiles.value.map(f => f.fileId),
  })
  if (validationError) {
    errorMessage.value = validationError
    toast.warning(validationError)
    return
  }

  submitting.value = true
  try {
    const idempotencyKey
      = pendingIdempotencyKey.value ?? generateMobileIdempotencyKey('mobile-report')
    pendingIdempotencyKey.value = idempotencyKey

    const created = await createMobileReport(
      authStore.accessToken,
      {
        occurredCampusId: selectedCampusId.value,
        location: locationInput.value,
        description: descriptionInput.value,
        sourceDeliveryId: sourceDeliveryId.value,
        attachmentIds: uploadedFiles.value.map(f => f.fileId),
      },
      idempotencyKey,
    )
    toast.success('现场上报已提交，进入管理员审核队列')
    locationInput.value = ''
    descriptionInput.value = ''
    uploadedFiles.value = []
    pendingIdempotencyKey.value = null
    clearSourceWarning()
    await loadMyReports()
    uni.navigateTo({
      url: `/pages/report/detail?reportId=${encodeURIComponent(created.reportId)}`,
    })
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '提交上报失败'
    toast.error(errorMessage.value)
  }
  finally {
    submitting.value = false
  }
}

async function loadMyReports() {
  if (!authStore.accessToken || !isStudentStaff.value) {
    myReports.value = []
    return
  }
  loadingList.value = true
  try {
    const res = await fetchMobileMyReports(authStore.accessToken, 1, 20)
    myReports.value = res.items
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '加载我的上报记录失败'
  }
  finally {
    loadingList.value = false
  }
}

function openReportDetail(reportId: string) {
  uni.navigateTo({
    url: `/pages/report/detail?reportId=${encodeURIComponent(reportId)}`,
  })
}

onLoad((query) => {
  const ctx = parseWarningEntryQuery(query)
  sourceDeliveryId.value = ctx.sourceDeliveryId
  sourceTitle.value = ctx.sourceTitle
  ensureCampusSelected(ctx.campusId)
})

onShow(() => {
  ensureCampusSelected(null)
  void loadMyReports()
})
</script>

<template>
  <view class="min-h-screen box-border bg-slate-50 px-4 py-4 pb-20">
    <wd-toast />

    <wd-card v-if="!authStore.isAuthenticated || !isStudentStaff" custom-class="!mx-0 !mb-4">
      <template #title>
        <text class="text-base font-bold text-slate-900">需要师生账号登录</text>
      </template>
      <view class="text-xs text-slate-600">
        请返回首页登录师生模拟账号（如 student.east1 / student.west1）后再提交安全上报。
      </view>
    </wd-card>

    <template v-else>
      <view v-if="errorMessage" class="mb-3 rounded-lg bg-red-50 p-3 text-xs text-red-700">
        {{ errorMessage }}
      </view>

      <!-- 上报表单卡片 -->
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex items-center justify-between gap-2">
            <text class="text-base font-bold text-slate-900">
              {{ sourceDeliveryId ? '基于预警提交现场上报' : '独立发起现场初报' }}
            </text>
            <wd-tag v-if="isCrossCampus" type="warning" round>
              异校区上报
            </wd-tag>
            <wd-tag v-else type="primary" round>
              照片可后补
            </wd-tag>
          </view>
        </template>

        <view
          v-if="sourceDeliveryId"
          class="mb-3 flex items-center justify-between gap-2 rounded-lg bg-amber-50 p-3 text-xs text-amber-900"
        >
          <view class="flex-1">
            来源预警：{{ sourceTitle || sourceDeliveryId }}
          </view>
          <wd-button size="small" plain type="warning" @click="clearSourceWarning">
            改为无预警初报
          </wd-button>
        </view>

        <view class="mb-2 text-xs font-medium text-slate-700">
          发生校区（支持选择异校区）：
        </view>
        <view class="mb-3 flex flex-wrap gap-2">
          <wd-tag
            v-for="campus in campusOptions"
            :key="campus.id"
            :type="selectedCampusId === campus.id ? 'primary' : 'default'"
            :plain="selectedCampusId !== campus.id"
            round
            @click="selectedCampusId = campus.id"
          >
            {{ campus.name }}（{{ campus.code }}）
          </wd-tag>
        </view>

        <wd-cell-group border>
          <wd-input
            v-model="locationInput"
            label="发生地点"
            label-width="76px"
            clearable
            placeholder="必填：如 东门地下通道北口 / 三教308走廊"
          />
          <wd-textarea
            v-model="descriptionInput"
            label="现场描述"
            label-width="76px"
            :maxlength="4000"
            show-word-limit
            placeholder="必填：描述积水深度、异味/烟雾情况或影响通行范围（无照片也可直接提交）"
          />
        </wd-cell-group>

        <view class="mt-3 flex flex-col gap-2">
          <view class="flex items-center justify-between">
            <text class="text-xs text-slate-600">现场照片附件（可选，可后续补充）</text>
            <wd-button size="small" plain type="primary" :loading="uploading" @click="handleChoosePhoto">
              {{ uploading ? '上传中...' : '添加现场照片' }}
            </wd-button>
          </view>

          <view v-if="uploadedFiles.length > 0" class="flex flex-wrap gap-2">
            <wd-tag
              v-for="file in uploadedFiles"
              :key="file.fileId"
              type="success"
              closable
              round
              @close="removeUploadedFile(file.fileId)"
            >
              {{ file.originalFilename }}
            </wd-tag>
          </view>
        </view>

        <template #footer>
          <wd-button block type="primary" :loading="submitting" @click="handleSubmitReport">
            {{ submitting ? '正在提交上报...' : '提交现场上报' }}
          </wd-button>
        </template>
      </wd-card>

      <!-- 我的上报与进度列表 -->
      <wd-card custom-class="!mx-0">
        <template #title>
          <view class="flex items-center justify-between">
            <text class="text-base font-bold text-slate-900">我的上报与本人进度</text>
            <wd-button size="small" plain :loading="loadingList" @click="loadMyReports">
              刷新
            </wd-button>
          </view>
        </template>

        <wd-status-tip
          v-if="!loadingList && myReports.length === 0"
          image="content"
          tip="您还没有提交过安全上报"
        />

        <wd-cell-group v-else border>
          <wd-cell
            v-for="item in myReports"
            :key="item.reportId"
            :title="item.location"
            :label="`${item.occurredCampusName} · ${item.submittedAt} · 补充${item.supplementCount}次`"
            is-link
            clickable
            @click="openReportDetail(item.reportId)"
          >
            <wd-tag :type="deriveReviewStatusBadge(item.reviewStatus).tagType" round>
              {{ deriveReviewStatusBadge(item.reviewStatus).label }}
            </wd-tag>
          </wd-cell>
        </wd-cell-group>
      </wd-card>
    </template>
  </view>
</template>
