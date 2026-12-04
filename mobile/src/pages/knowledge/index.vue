<script lang="ts" setup>
import type { KnowledgeSearchHit, KnowledgeSourceItem } from '@/api/knowledge-model'
import { onShow } from '@dcloudio/uni-app'
import { computed, ref } from 'vue'
import { useToast } from 'wot-design-uni/components/wd-toast'
import {
  fetchMobileKnowledgeSources,
  searchMobileKnowledge,
} from '@/api/knowledge'
import {
  formatScopeBadge,
  formatScorePercent,
  QUICK_SEARCH_PRESETS,
} from '@/api/knowledge-model'
import { useMobileAuthStore } from '@/store/auth'

defineOptions({
  name: 'MobileKnowledge',
})

definePage({
  style: {
    navigationStyle: 'default',
    navigationBarTitleText: '公开安全预案与条款',
  },
})

const toast = useToast()
const authStore = useMobileAuthStore()

const selectedCampusId = ref<string | null>(null)
const queryInput = ref('')
const loadingSources = ref(false)
const searching = ref(false)
const sources = ref<KnowledgeSourceItem[]>([])
const searchHits = ref<KnowledgeSearchHit[]>([])
const lastSearchedQuery = ref('')
const errorMessage = ref<string | null>(null)

const hasToken = computed(() => Boolean(authStore.accessToken))

const campusOptions = computed(() => {
  if (!authStore.actor) {
    return []
  }
  if (authStore.actor.role === 'STUDENT_STAFF' && authStore.reportingCampuses.length > 0) {
    return authStore.reportingCampuses
  }
  if (authStore.actor.role === 'DUTY_ADMIN' && authStore.actor.authorizedCampuses.length > 0) {
    return authStore.actor.authorizedCampuses
  }
  return [authStore.actor.homeCampus]
})

const currentCampusName = computed(() => {
  const matched = campusOptions.value.find(c => c.id === selectedCampusId.value)
  return matched?.name ?? authStore.actor?.homeCampus.name ?? '当前校区'
})

function ensureDefaultCampus() {
  if (!authStore.actor) {
    selectedCampusId.value = null
    return
  }
  if (!selectedCampusId.value || !campusOptions.value.some(c => c.id === selectedCampusId.value)) {
    selectedCampusId.value = authStore.actor.homeCampus.id
  }
}

async function loadSources() {
  if (!authStore.accessToken) {
    sources.value = []
    return
  }
  loadingSources.value = true
  errorMessage.value = null
  try {
    const resp = await fetchMobileKnowledgeSources(authStore.accessToken, selectedCampusId.value)
    sources.value = resp.items
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '加载公开知识目录失败'
    toast.error(errorMessage.value)
  }
  finally {
    loadingSources.value = false
  }
}

async function runSearch(customQuery?: string) {
  if (!authStore.accessToken) {
    toast.warning('请先登录模拟账号')
    return
  }
  const keyword = (customQuery ?? queryInput.value).trim()
  if (!keyword) {
    toast.warning('请输入检索关键词')
    return
  }
  queryInput.value = keyword
  searching.value = true
  errorMessage.value = null
  try {
    const resp = await searchMobileKnowledge(authStore.accessToken, keyword, selectedCampusId.value)
    searchHits.value = resp.items
    lastSearchedQuery.value = resp.query
    if (resp.items.length === 0) {
      toast.info(`${currentCampusName.value}暂无匹配的有效条款`)
    }
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '检索条款失败'
    toast.error(errorMessage.value)
  }
  finally {
    searching.value = false
  }
}

function handleSelectCampus(campusId: string) {
  selectedCampusId.value = campusId
  void loadSources()
  if (lastSearchedQuery.value) {
    void runSearch(lastSearchedQuery.value)
  }
}

function openClause(clauseVersionId: string) {
  const campusParam = selectedCampusId.value ? `&campusId=${encodeURIComponent(selectedCampusId.value)}` : ''
  uni.navigateTo({
    url: `/pages/knowledge/clause?clauseVersionId=${encodeURIComponent(clauseVersionId)}${campusParam}`,
  })
}

function openQaAssistant() {
  uni.navigateTo({
    url: '/pages/knowledge/qa',
  })
}

function goHome() {
  uni.switchTab({
    url: '/pages/index/index',
  })
}

onShow(() => {
  ensureDefaultCampus()
  void loadSources()
})
</script>

<template>
  <view class="min-h-screen box-border bg-slate-50 px-4 py-4 pb-12">
    <wd-toast />

    <!-- 未登录提示 -->
    <wd-card v-if="!hasToken" custom-class="!mx-0 !mb-4">
      <template #title>
        <text class="text-base font-bold text-slate-900">请先登录模拟账号</text>
      </template>
      <view class="mb-3 text-xs text-slate-600">
        公开知识检索会按当前身份与所选校区过滤已审核且索引就绪的现行有效条款。
      </view>
      <template #footer>
        <wd-button block type="primary" @click="goHome">
          返回首页登录
        </wd-button>
      </template>
    </wd-card>

    <template v-else>
      <!-- 校区适用范围选择 -->
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex items-center justify-between">
            <text class="text-sm font-bold text-slate-900">检索适用校区</text>
            <wd-tag type="primary" round>
              {{ currentCampusName }}
            </wd-tag>
          </view>
        </template>

        <view class="mb-2 flex flex-wrap gap-2">
          <wd-tag
            v-for="campus in campusOptions"
            :key="campus.id"
            :type="selectedCampusId === campus.id ? 'primary' : 'default'"
            :plain="selectedCampusId !== campus.id"
            round
            @click="handleSelectCampus(campus.id)"
          >
            {{ campus.name }}（{{ campus.code }}）
          </wd-tag>
        </view>
        <view class="text-xs text-slate-500">
          仅返回适用于所选校区且已审核启用（ACTIVE）的现行预案条款。
        </view>
      </wd-card>

      <!-- 带来源制度问答入口（S05） -->
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex items-center justify-between">
            <text class="text-sm font-bold text-slate-900">带来源制度问答（SSE / JSON 双模式）</text>
            <wd-tag type="success" round>
              S05
            </wd-tag>
          </view>
        </template>
        <view class="mb-2 text-xs text-slate-600">
          按现行有效条款生成逐项带引用的回答，缺校区时追问必要事实，条款冲突时并列展示来源，并支持断流查回。
        </view>
        <template #footer>
          <wd-button block type="success" @click="openQaAssistant">
            打开带来源制度问答 →
          </wd-button>
        </template>
      </wd-card>

      <!-- 条款搜索 -->
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <text class="text-sm font-bold text-slate-900">查找应急预案条款</text>
        </template>

        <wd-search
          v-model="queryInput"
          placeholder="搜索积水、消防、疏散、定级等关键词"
          hide-cancel
          @search="() => runSearch()"
        />

        <view class="mt-2 mb-3 flex flex-wrap gap-2">
          <wd-tag
            v-for="preset in QUICK_SEARCH_PRESETS"
            :key="preset.label"
            type="success"
            plain
            round
            @click="runSearch(preset.query)"
          >
            {{ preset.label }}
          </wd-tag>
        </view>

        <template #footer>
          <wd-button block type="primary" :loading="searching" @click="() => runSearch()">
            {{ searching ? '检索中...' : `在${currentCampusName}检索有效条款` }}
          </wd-button>
        </template>
      </wd-card>

      <view v-if="errorMessage" class="mb-3 rounded-lg bg-red-50 p-3 text-xs text-red-700">
        {{ errorMessage }}
      </view>

      <!-- 检索命中结果 -->
      <wd-card v-if="lastSearchedQuery" custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex items-center justify-between">
            <text class="text-sm font-bold text-slate-900">检索结果（{{ searchHits.length }}）</text>
            <wd-tag type="default" plain round>
              {{ currentCampusName }}
            </wd-tag>
          </view>
        </template>

        <wd-status-tip
          v-if="searchHits.length === 0"
          image="search"
          tip="未找到适用于当前校区的有效条款"
        />

        <view v-else class="flex flex-col gap-3">
          <view
            v-for="hit in searchHits"
            :key="hit.chunkId"
            class="rounded-lg border border-slate-200 bg-white p-3"
            @click="openClause(hit.clauseVersionId)"
          >
            <view class="mb-1 flex flex-wrap items-center justify-between gap-2">
              <text class="text-sm font-semibold text-slate-900">{{ hit.locator }}</text>
              <wd-tag type="success" plain round>
                匹配 {{ formatScorePercent(hit.score) }}
              </wd-tag>
            </view>

            <view class="mb-2 flex flex-wrap items-center gap-1.5">
              <wd-tag type="primary" plain round>
                v{{ hit.edition }}
              </wd-tag>
              <wd-tag type="warning" plain round>
                {{ formatScopeBadge(hit.scopeType, hit.campuses) }}
              </wd-tag>
              <text class="text-xs text-slate-500">{{ hit.sourceTitle }}</text>
            </view>

            <view class="text-xs leading-relaxed text-slate-700">
              {{ hit.snippet }}
            </view>

            <view class="mt-2 text-right text-xs font-medium text-emerald-700">
              查看条款原文与出处 →
            </view>
          </view>
        </view>
      </wd-card>

      <!-- 当前校区适用公开预案目录 -->
      <wd-card custom-class="!mx-0">
        <template #title>
          <view class="flex items-center justify-between">
            <text class="text-sm font-bold text-slate-900">
              {{ currentCampusName }}适用公开预案目录
            </text>
            <wd-tag type="primary" plain round>
              {{ sources.length }} 份资料
            </wd-tag>
          </view>
        </template>

        <wd-status-tip
          v-if="!loadingSources && sources.length === 0"
          image="content"
          tip="当前校区暂无已启用的公开预案"
        />

        <wd-cell-group v-else border>
          <wd-cell
            v-for="src in sources"
            :key="src.sourceId"
            :title="src.title"
            :label="`${src.publisher} · ${src.versions.map(v => `v${v.edition}(${v.clauseCount}条)`).join(' / ')}`"
            clickable
            @click="runSearch(src.title)"
          >
            <wd-tag
              v-if="src.versions[0]"
              type="success"
              plain
              round
            >
              {{ formatScopeBadge(src.versions[0].scopeType, src.versions[0].campuses) }}
            </wd-tag>
          </wd-cell>
        </wd-cell-group>
      </wd-card>
    </template>
  </view>
</template>
