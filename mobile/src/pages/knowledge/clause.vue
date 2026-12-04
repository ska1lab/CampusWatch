<script lang="ts" setup>
import type { KnowledgeClauseDetail } from '@/api/knowledge-model'
import { onLoad } from '@dcloudio/uni-app'
import { computed, ref } from 'vue'
import { useToast } from 'wot-design-uni/components/wd-toast'
import { fetchMobileClauseDetail, getMobileFileDownloadUrl } from '@/api/knowledge'
import {
  formatScopeBadge,
  isClauseApplicableToCampus,
} from '@/api/knowledge-model'
import { useMobileAuthStore } from '@/store/auth'

defineOptions({
  name: 'MobileKnowledgeClause',
})

definePage({
  style: {
    navigationStyle: 'default',
    navigationBarTitleText: '条款原文与出处',
  },
})

const toast = useToast()
const authStore = useMobileAuthStore()

const clauseVersionId = ref('')
const checkCampusId = ref<string | null>(null)
const detail = ref<KnowledgeClauseDetail | null>(null)
const loading = ref(false)
const errorMessage = ref<string | null>(null)

const appliesToHomeCampus = computed(() => {
  if (!detail.value || !authStore.actor) {
    return false
  }
  const targetCampusId = checkCampusId.value ?? authStore.actor.homeCampus.id
  return isClauseApplicableToCampus(
    detail.value.version.scopeType,
    detail.value.version.campuses,
    targetCampusId,
  )
})

const originalFileUrl = computed(() =>
  detail.value ? getMobileFileDownloadUrl(detail.value.version.fileId) : '',
)

async function loadDetail(id: string) {
  if (!authStore.accessToken || !id) {
    errorMessage.value = '缺少有效会话或条款标识'
    return
  }
  clauseVersionId.value = id
  loading.value = true
  errorMessage.value = null
  try {
    detail.value = await fetchMobileClauseDetail(authStore.accessToken, id)
  }
  catch (err) {
    detail.value = null
    errorMessage.value = err instanceof Error ? err.message : '加载条款原文失败'
    toast.error(errorMessage.value)
  }
  finally {
    loading.value = false
  }
}

function handleCopyDownloadUrl() {
  if (!originalFileUrl.value) {
    return
  }
  uni.setClipboardData({
    data: originalFileUrl.value,
    success: () => {
      toast.success('已复制受控文件下载地址（需携 Bearer 令牌）')
    },
  })
}

onLoad((query) => {
  const id = typeof query?.clauseVersionId === 'string' ? query.clauseVersionId : ''
  checkCampusId.value = typeof query?.campusId === 'string' ? query.campusId : null
  if (id) {
    void loadDetail(id)
  }
  else {
    errorMessage.value = '未指定条款版本 ID'
  }
})
</script>

<template>
  <view class="min-h-screen box-border bg-slate-50 px-4 py-4 pb-12">
    <wd-toast />

    <view v-if="loading" class="py-12 text-center text-xs text-slate-500">
      正在加载条款原文与文档版本...
    </view>

    <wd-card v-else-if="errorMessage" custom-class="!mx-0">
      <template #title>
        <text class="text-base font-bold text-red-700">无法打开条款</text>
      </template>
      <view class="text-xs text-red-600">
        {{ errorMessage }}
      </view>
    </wd-card>

    <template v-else-if="detail">
      <!-- 条款正文与定位卡片 -->
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex flex-wrap items-center justify-between gap-2">
            <text class="text-base font-bold text-slate-900">{{ detail.clauseTitle }}</text>
            <wd-tag :type="appliesToHomeCampus ? 'success' : 'warning'" round>
              {{ appliesToHomeCampus ? '适用于所选校区' : '仅限标注校区' }}
            </wd-tag>
          </view>
        </template>

        <view class="mb-3 flex flex-wrap gap-1.5">
          <wd-tag type="primary" round>
            {{ detail.clauseKey }}
          </wd-tag>
          <wd-tag type="default" plain round>
            v{{ detail.version.edition }}
          </wd-tag>
          <wd-tag type="warning" plain round>
            {{ formatScopeBadge(detail.version.scopeType, detail.version.campuses) }}
          </wd-tag>
        </view>

        <view class="mb-2 text-xs font-medium text-slate-500">
          位置定位：{{ detail.locator }}
        </view>

        <view class="rounded-lg bg-slate-100 p-3 text-sm leading-relaxed text-slate-900 whitespace-pre-wrap">
          {{ detail.originalText }}
        </view>

        <template #footer>
          <view class="flex gap-2">
            <wd-button
              v-if="detail.prevClause"
              plain
              type="primary"
              custom-class="flex-1"
              @click="loadDetail(detail.prevClause.clauseVersionId)"
            >
              上一条（{{ detail.prevClause.clauseKey }}）
            </wd-button>
            <wd-button
              v-if="detail.nextClause"
              plain
              type="primary"
              custom-class="flex-1"
              @click="loadDetail(detail.nextClause.clauseVersionId)"
            >
              下一条（{{ detail.nextClause.clauseKey }}）
            </wd-button>
          </view>
        </template>
      </wd-card>

      <!-- 文档出处与版本元数据 -->
      <wd-card custom-class="!mx-0">
        <template #title>
          <text class="text-sm font-bold text-slate-900">文档版本与公开出处</text>
        </template>

        <wd-cell-group border>
          <wd-cell title="文档标题" :value="detail.source.title" />
          <wd-cell title="发布单位" :value="detail.source.publisher" />
          <wd-cell title="公开来源" :value="detail.source.publicOrigin" />
          <wd-cell title="生效版本号" :value="`v${detail.version.edition}（${detail.version.status}）`" />
          <wd-cell
            title="适用校区"
            :value="formatScopeBadge(detail.version.scopeType, detail.version.campuses)"
          />
          <wd-cell title="生效时间" :value="detail.validFrom" />
          <wd-cell title="失效时间" :value="detail.validUntil ?? '长期有效'" />
          <wd-cell title="关联文件" :value="detail.version.originalFilename" />
        </wd-cell-group>

        <template #footer>
          <wd-button block plain type="primary" @click="handleCopyDownloadUrl">
            复制原文件授权下载链接
          </wd-button>
        </template>
      </wd-card>
    </template>
  </view>
</template>
