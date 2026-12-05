<script lang="ts" setup>
import type { InboxListItem, InboxStatusFilter } from '@/api/inbox-model'
import { onShow } from '@dcloudio/uni-app'
import { computed, ref } from 'vue'
import { useToast } from 'wot-design-uni/components/wd-toast'
import { fetchMobileInbox } from '@/api/inbox'
import {
  deriveReceiptBadge,
  resolveDeliveryKindLabel,
  resolveNoticeKindLabel,
} from '@/api/inbox-model'
import { useMobileAuthStore } from '@/store/auth'

defineOptions({
  name: 'MobileInbox',
})

definePage({
  style: {
    navigationStyle: 'default',
    navigationBarTitleText: '个人消息中心',
  },
})

const FILTER_TABS: Array<{ name: InboxStatusFilter; title: string }> = [
  { name: 'ALL', title: '全部' },
  { name: 'UNREAD', title: '未读' },
  { name: 'NEEDS_ACK', title: '待确认' },
  { name: 'ACKNOWLEDGED', title: '已收悉' },
]

const toast = useToast()
const authStore = useMobileAuthStore()

const activeFilter = ref<InboxStatusFilter>('ALL')
const items = ref<InboxListItem[]>([])
const unreadCount = ref(0)
const pendingAckCount = ref(0)
const loading = ref(false)
const errorMessage = ref<string | null>(null)

const hasToken = computed(() => Boolean(authStore.accessToken))

async function loadInbox() {
  if (!authStore.accessToken) {
    items.value = []
    unreadCount.value = 0
    pendingAckCount.value = 0
    return
  }
  loading.value = true
  errorMessage.value = null
  try {
    const response = await fetchMobileInbox(authStore.accessToken, activeFilter.value, 1, 50)
    items.value = response.items
    unreadCount.value = response.unreadCount
    pendingAckCount.value = response.pendingAckCount
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '加载消息列表失败'
    toast.error(errorMessage.value)
  }
  finally {
    loading.value = false
  }
}

function handleTabChange(event: { name?: string | number }) {
  const next = String(event.name ?? 'ALL') as InboxStatusFilter
  activeFilter.value = next
  void loadInbox()
}

function openDetail(deliveryId: string) {
  uni.navigateTo({
    url: `/pages/inbox/detail?deliveryId=${encodeURIComponent(deliveryId)}`,
  })
}

function goHome() {
  uni.switchTab({
    url: '/pages/index/index',
  })
}

onShow(() => {
  void loadInbox()
})
</script>

<template>
  <view class="min-h-screen box-border bg-slate-50 px-4 py-4 pb-20">
    <wd-toast />

    <wd-card v-if="!hasToken" custom-class="!mx-0 !mb-4">
      <template #title>
        <text class="text-base font-bold text-slate-900">请先登录模拟账号</text>
      </template>
      <view class="mb-3 text-xs text-slate-600">
        登录后可查看定向投递给本人的暴雨预警与校园通知，并分别记录已读与收悉回执。
      </view>
      <template #footer>
        <wd-button block type="primary" @click="goHome">
          返回首页登录
        </wd-button>
      </template>
    </wd-card>

    <template v-else>
      <wd-card custom-class="!mx-0 !mb-3">
        <template #title>
          <view class="flex items-center justify-between">
            <text class="text-base font-bold text-slate-900">收件概览</text>
            <wd-tag type="primary" round>
              {{ authStore.actor?.displayName ?? '已登录' }}
            </wd-tag>
          </view>
        </template>

        <view class="flex gap-2">
          <wd-tag type="danger" plain round>
            未读 {{ unreadCount }}
          </wd-tag>
          <wd-tag type="warning" plain round>
            待确认收悉 {{ pendingAckCount }}
          </wd-tag>
        </view>

        <template #footer>
          <wd-button block plain size="small" type="primary" :loading="loading" @click="loadInbox">
            {{ loading ? '正在刷新...' : '刷新收件箱' }}
          </wd-button>
        </template>
      </wd-card>

      <view class="mb-3 overflow-hidden rounded-lg bg-white">
        <wd-tabs v-model="activeFilter" @change="handleTabChange">
          <wd-tab
            v-for="tab in FILTER_TABS"
            :key="tab.name"
            :name="tab.name"
            :title="tab.title"
          />
        </wd-tabs>
      </view>

      <view v-if="errorMessage" class="mb-3 rounded-lg bg-red-50 p-3 text-xs text-red-700">
        {{ errorMessage }}
      </view>

      <wd-status-tip
        v-if="!loading && items.length === 0"
        image="content"
        tip="当前筛选条件下暂无定向通知"
      />

      <wd-card
        v-for="item in items"
        :key="item.deliveryId"
        custom-class="!mx-0 !mb-3"
        @click="openDetail(item.deliveryId)"
      >
        <template #title>
          <view class="flex items-center justify-between gap-2">
            <text class="truncate text-sm font-bold text-slate-900">{{ item.title }}</text>
            <wd-tag :type="deriveReceiptBadge(item).tagType" round>
              {{ deriveReceiptBadge(item).label }}
            </wd-tag>
          </view>
        </template>

        <view class="mb-2 text-xs leading-relaxed text-slate-600">
          {{ item.bodyPreview }}
        </view>

        <view class="flex flex-wrap items-center gap-2 text-xs text-slate-500">
          <wd-tag :type="item.noticeKind === 'WARNING' ? 'danger' : 'default'" plain>
            {{ resolveNoticeKindLabel(item.noticeKind) }}
          </wd-tag>
          <wd-tag v-if="item.deliveryKind !== 'INITIAL'" type="warning" plain>
            {{ resolveDeliveryKindLabel(item.deliveryKind) }}
          </wd-tag>
          <text>{{ item.campusName }}</text>
          <text>·</text>
          <text>{{ item.publishedByName }}</text>
        </view>

        <template #footer>
          <view class="flex items-center justify-between">
            <text class="text-xs text-slate-400">第 {{ item.seq }} 版 · {{ item.publishedAt }}</text>
            <wd-button size="small" type="primary" plain @click.stop="openDetail(item.deliveryId)">
              查看正文
            </wd-button>
          </view>
        </template>
      </wd-card>
    </template>
  </view>
</template>
