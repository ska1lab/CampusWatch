<script lang="ts" setup>
import type { InboxDetailResponse } from '@/api/inbox-model'
import { onLoad } from '@dcloudio/uni-app'
import { computed, ref } from 'vue'
import { useToast } from 'wot-design-uni/components/wd-toast'
import {
  acknowledgeMobileInboxDelivery,
  fetchMobileInboxDetail,
  markMobileInboxRead,
} from '@/api/inbox'
import {
  applyAckReceipt,
  applyReadReceipt,
  canSubmitAcknowledgement,
  deriveReceiptBadge,
  resolveDeliveryKindLabel,
  resolveNoticeKindLabel,
} from '@/api/inbox-model'
import { buildReportEntryUrl } from '@/api/report-model'
import { useMobileAuthStore } from '@/store/auth'

defineOptions({
  name: 'MobileInboxDetail',
})

definePage({
  style: {
    navigationStyle: 'default',
    navigationBarTitleText: '通知正文与回执',
  },
})

const toast = useToast()
const authStore = useMobileAuthStore()

const deliveryId = ref<string>('')
const detail = ref<InboxDetailResponse | null>(null)
const loading = ref(false)
const acking = ref(false)
const errorMessage = ref<string | null>(null)

const badge = computed(() =>
  detail.value
    ? deriveReceiptBadge(detail.value)
    : null,
)
const showAckButton = computed(() => canSubmitAcknowledgement(detail.value))
const showReportFromWarning = computed(
  () => authStore.actor?.role === 'STUDENT_STAFF' && detail.value?.noticeKind === 'WARNING',
)

function handleReportFromWarning() {
  if (!detail.value) {
    return
  }
  uni.navigateTo({
    url: buildReportEntryUrl({
      sourceDeliveryId: detail.value.deliveryId,
      sourceTitle: detail.value.title,
      campusId: detail.value.campusAtPublish,
    }),
  })
}

async function loadAndMarkRead() {
  if (!authStore.accessToken || !deliveryId.value) {
    errorMessage.value = '缺少有效登录会话或通知标识'
    return
  }
  loading.value = true
  errorMessage.value = null
  try {
    // 1. Fetch pure read-only detail to display the notice body
    const fetched = await fetchMobileInboxDetail(authStore.accessToken, deliveryId.value)
    detail.value = fetched

    // 2. Once displayed, mark READ ONLY (acknowledgedAt stays untouched!)
    if (!fetched.readAt) {
      const readReceipt = await markMobileInboxRead(authStore.accessToken, deliveryId.value)
      detail.value = applyReadReceipt(fetched, readReceipt)
    }
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '加载通知详情失败'
    toast.error(errorMessage.value)
  }
  finally {
    loading.value = false
  }
}

async function handleAcknowledge() {
  if (!authStore.accessToken || !detail.value || !showAckButton.value) {
    return
  }
  acking.value = true
  try {
    const ackReceipt = await acknowledgeMobileInboxDelivery(
      authStore.accessToken,
      detail.value.deliveryId,
    )
    detail.value = applyAckReceipt(detail.value, ackReceipt)
    toast.success('已确认收悉，首次确认时间已回传管理员')
  }
  catch (err) {
    toast.error(err instanceof Error ? err.message : '确认收悉失败')
  }
  finally {
    acking.value = false
  }
}

onLoad((query) => {
  const id = typeof query?.deliveryId === 'string' ? query.deliveryId : ''
  deliveryId.value = id
  void loadAndMarkRead()
})
</script>

<template>
  <view class="min-h-screen box-border bg-slate-50 px-4 py-4 pb-20">
    <wd-toast />

    <view v-if="errorMessage" class="mb-3 rounded-lg bg-red-50 p-3 text-xs text-red-700">
      {{ errorMessage }}
    </view>

    <wd-card v-if="detail" custom-class="!mx-0 !mb-4">
      <template #title>
        <view class="flex items-center justify-between gap-2">
          <text class="text-base font-bold text-slate-900">{{ detail.title }}</text>
          <wd-tag v-if="badge" :type="badge.tagType" round>
            {{ badge.label }}
          </wd-tag>
        </view>
      </template>

      <view class="mb-3 flex flex-wrap gap-2">
        <wd-tag :type="detail.noticeKind === 'WARNING' ? 'danger' : 'primary'" plain round>
          {{ resolveNoticeKindLabel(detail.noticeKind) }}
        </wd-tag>
        <wd-tag type="default" plain round>
          第 {{ detail.seq }} 次投递 · {{ resolveDeliveryKindLabel(detail.deliveryKind) }}
        </wd-tag>
        <wd-tag v-if="detail.needsAck" type="warning" plain round>
          要求主动确认收悉
        </wd-tag>
      </view>

      <view class="mb-4 whitespace-pre-wrap rounded-lg bg-slate-50 p-3 text-sm leading-relaxed text-slate-800">
        {{ detail.body }}
      </view>

      <wd-cell-group border>
        <wd-cell title="发布人" :value="detail.publishedByName" />
        <wd-cell title="适用校区" :value="detail.campusName" />
        <wd-cell title="发布时间（UTC）" :value="detail.publishedAt" />
        <wd-cell title="已读回执（打开正文）" :value="detail.readAt || '记录中...'" />
        <wd-cell
          v-if="detail.needsAck"
          title="收悉回执（主动确认）"
          :value="detail.acknowledgedAt || '尚未确认'"
        />
      </wd-cell-group>

      <template #footer>
        <view class="flex flex-col gap-2">
          <wd-button
            v-if="showAckButton"
            block
            type="primary"
            :loading="acking"
            @click="handleAcknowledge"
          >
            {{ acking ? '正在提交确认...' : '我已阅知，确认收悉' }}
          </wd-button>
          <wd-button
            v-else-if="detail.needsAck && detail.acknowledgedAt"
            block
            type="success"
            plain
            disabled
          >
            已完成收悉确认
          </wd-button>
          <wd-button
            v-if="showReportFromWarning"
            block
            type="warning"
            plain
            @click="handleReportFromWarning"
          >
            基于此预警上报现场情况
          </wd-button>
          <wd-button block plain size="small" :loading="loading" @click="loadAndMarkRead">
            刷新最新回执状态
          </wd-button>
        </view>
      </template>
    </wd-card>

    <wd-status-tip
      v-else-if="!loading"
      image="content"
      tip="未找到该通知详情"
    />
  </view>
</template>
