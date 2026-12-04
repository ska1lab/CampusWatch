<script lang="ts" setup>
import type { MobileQaPreset, QaAnswerDetail, QaCitationItem } from '@/api/qa-model'
import { onShow } from '@dcloudio/uni-app'
import { computed, ref } from 'vue'
import { useToast } from 'wot-design-uni/components/wd-toast'
import { askMobileQa, fetchMobileQaAnswer } from '@/api/qa'
import {
  buildQaClauseDetailUrl,
  formatQaStatusMeta,
  generateMobileQaIdempotencyKey,
  MOBILE_QA_PRESETS,
} from '@/api/qa-model'
import { useMobileAuthStore } from '@/store/auth'

defineOptions({
  name: 'MobileKnowledgeQa',
})

definePage({
  style: {
    navigationStyle: 'default',
    navigationBarTitleText: '带来源制度问答',
  },
})

const toast = useToast()
const authStore = useMobileAuthStore()

const selectedCampusId = ref<string | null>(null)
const omitCampus = ref(false)
const questionInput = ref('东门地下通道暴雨积水该如何处置？暴雨预警颜色能直接替代事件风险等级吗？')
const locationInput = ref('')
const preferStreaming = ref(true)
const asking = ref(false)
const streamingPreview = ref('')
const activeAnswerId = ref('')
const recoverInput = ref('')
const recovering = ref(false)
const activeAnswer = ref<QaAnswerDetail | null>(null)
const lastTransport = ref<string>('')
const recoveredBanner = ref<string | null>(null)
const errorMessage = ref<string | null>(null)

// Follow-up state for NEEDS_CLARIFICATION
const followUpCampusId = ref<string | null>(null)
const followUpLocation = ref('')
const followUpNote = ref('')
const submittingFollowUp = ref(false)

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

const statusMeta = computed(() =>
  activeAnswer.value ? formatQaStatusMeta(activeAnswer.value.status) : null,
)

function ensureDefaultCampus() {
  if (!authStore.actor) {
    selectedCampusId.value = null
    return
  }
  if (!selectedCampusId.value || !campusOptions.value.some(c => c.id === selectedCampusId.value)) {
    selectedCampusId.value = authStore.actor.homeCampus.id
  }
  if (!followUpCampusId.value) {
    followUpCampusId.value = authStore.actor.homeCampus.id
  }
}

function applyPreset(preset: MobileQaPreset) {
  questionInput.value = preset.question
  omitCampus.value = preset.omitCampus
  locationInput.value = ''
  toast.info(`已载入样本：${preset.label}`)
}

function selectCampus(campusId: string) {
  omitCampus.value = false
  selectedCampusId.value = campusId
}

function selectOmitCampus() {
  omitCampus.value = true
}

async function submitQuestion() {
  if (!authStore.accessToken) {
    toast.warning('请先登录模拟账号')
    return
  }
  const question = questionInput.value.trim()
  if (!question) {
    toast.warning('请输入要咨询的问题')
    return
  }

  asking.value = true
  errorMessage.value = null
  recoveredBanner.value = null
  streamingPreview.value = ''
  activeAnswer.value = null

  const supplementFacts: Record<string, string> = {}
  if (locationInput.value.trim()) {
    supplementFacts.location = locationInput.value.trim()
  }

  try {
    const result = await askMobileQa(
      authStore.accessToken,
      {
        question,
        campusId: omitCampus.value ? null : selectedCampusId.value,
        contextType: 'GENERAL',
        supplementFacts: Object.keys(supplementFacts).length > 0 ? supplementFacts : undefined,
        topK: 6,
      },
      {
        idempotencyKey: generateMobileQaIdempotencyKey('m-qa'),
        preferStreaming: preferStreaming.value,
        onAnswerId: (id) => {
          activeAnswerId.value = id
          recoverInput.value = id
        },
        onPreviewUpdate: (text) => {
          streamingPreview.value = text
        },
      },
    )

    activeAnswer.value = result.answer
    activeAnswerId.value = result.answer.answerId
    recoverInput.value = result.answer.answerId
    lastTransport.value = result.transport
    if (result.recoveredAfterDisconnect) {
      recoveredBanner.value = `流式连接中断，已通过 GET 查回同一回答（${result.answer.answerId}）。`
    }
    if (result.answer.status === 'NEEDS_CLARIFICATION') {
      followUpCampusId.value = selectedCampusId.value ?? campusOptions.value[0]?.id ?? null
      followUpLocation.value = ''
      followUpNote.value = ''
    }
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '问答请求失败'
    toast.error(errorMessage.value)
  }
  finally {
    asking.value = false
  }
}

async function submitFollowUp() {
  if (!authStore.accessToken || !activeAnswer.value) {
    return
  }
  submittingFollowUp.value = true
  errorMessage.value = null
  recoveredBanner.value = null

  const supplementFacts: Record<string, string> = {}
  if (followUpLocation.value.trim()) {
    supplementFacts.location = followUpLocation.value.trim()
  }
  const note = followUpNote.value.trim()
  const text
    = note
      || [
        followUpCampusId.value ? '已补充发生校区' : '',
        followUpLocation.value.trim() ? `地点：${followUpLocation.value.trim()}` : '',
      ]
        .filter(Boolean)
        .join('，')
      || '已补充必要事实，请重新匹配有效条款。'

  try {
    const result = await askMobileQa(
      authStore.accessToken,
      {
        question: text,
        campusId: followUpCampusId.value,
        contextType: 'GENERAL',
        parentAnswerId: activeAnswer.value.answerId,
        supplementFacts: Object.keys(supplementFacts).length > 0 ? supplementFacts : undefined,
        topK: 6,
      },
      {
        idempotencyKey: generateMobileQaIdempotencyKey('m-qa-fu'),
        preferStreaming: preferStreaming.value,
        onAnswerId: (id) => {
          activeAnswerId.value = id
          recoverInput.value = id
        },
        onPreviewUpdate: (preview) => {
          streamingPreview.value = preview
        },
      },
    )
    activeAnswer.value = result.answer
    activeAnswerId.value = result.answer.answerId
    recoverInput.value = result.answer.answerId
    lastTransport.value = result.transport
    toast.success('已按补充事实重新检索有效条款')
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '补充事实续问失败'
    toast.error(errorMessage.value)
  }
  finally {
    submittingFollowUp.value = false
  }
}

async function recoverById() {
  if (!authStore.accessToken) {
    toast.warning('请先登录模拟账号')
    return
  }
  const targetId = recoverInput.value.trim()
  if (!targetId) {
    toast.warning('请输入要回查的 answerId')
    return
  }
  recovering.value = true
  errorMessage.value = null
  try {
    const detail = await fetchMobileQaAnswer(authStore.accessToken, targetId)
    activeAnswer.value = detail
    activeAnswerId.value = detail.answerId
    recoveredBanner.value = `已通过 GET 恢复回答记录：${detail.answerId}`
    toast.success('已恢复同一回答')
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '回查回答失败'
    toast.error(errorMessage.value)
  }
  finally {
    recovering.value = false
  }
}

function openCitationClause(cit: QaCitationItem) {
  const campusParam = activeAnswer.value?.campusId ?? selectedCampusId.value
  uni.navigateTo({
    url: buildQaClauseDetailUrl(cit.clauseVersionId, campusParam),
  })
}

function citationsForClaim(citationIds: string[]): QaCitationItem[] {
  if (!activeAnswer.value) {
    return []
  }
  const idSet = new Set(citationIds)
  return activeAnswer.value.citations.filter(c => idSet.has(c.citationId))
}

function goHome() {
  uni.switchTab({
    url: '/pages/index/index',
  })
}

onShow(() => {
  ensureDefaultCampus()
})
</script>

<template>
  <view class="min-h-screen box-border bg-slate-50 px-4 py-4 pb-16">
    <wd-toast />

    <!-- 未登录提示 -->
    <wd-card v-if="!hasToken" custom-class="!mx-0 !mb-4">
      <template #title>
        <text class="text-base font-bold text-slate-900">请先登录模拟账号</text>
      </template>
      <view class="mb-3 text-xs text-slate-600">
        带来源制度问答按当前身份与适用校区过滤现行有效条款，支持分块流式输出、断流回查与 JSON 兜底。
      </view>
      <template #footer>
        <wd-button block type="primary" @click="goHome">
          返回首页登录
        </wd-button>
      </template>
    </wd-card>

    <template v-else>
      <!-- 提问表单卡片 -->
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex items-center justify-between">
            <text class="text-sm font-bold text-slate-900">带来源制度问答（S05）</text>
            <wd-tag :type="preferStreaming ? 'primary' : 'warning'" round>
              {{ preferStreaming ? '分块流式 SSE' : 'JSON 兜底' }}
            </wd-tag>
          </view>
        </template>

        <view class="mb-2 text-xs font-medium text-slate-700">
          适用校区范围
        </view>
        <view class="mb-3 flex flex-wrap gap-2">
          <wd-tag
            v-for="campus in campusOptions"
            :key="campus.id"
            :type="!omitCampus && selectedCampusId === campus.id ? 'primary' : 'default'"
            :plain="omitCampus || selectedCampusId !== campus.id"
            round
            @click="selectCampus(campus.id)"
          >
            {{ campus.name }}（{{ campus.code }}）
          </wd-tag>
          <wd-tag
            :type="omitCampus ? 'warning' : 'default'"
            :plain="!omitCampus"
            round
            @click="selectOmitCampus"
          >
            不指定校区（测追问）
          </wd-tag>
        </view>

        <view class="mb-2 text-xs font-medium text-slate-700">
          快捷场景（R雨 / R火）
        </view>
        <view class="mb-3 flex flex-wrap gap-2">
          <wd-tag
            v-for="preset in MOBILE_QA_PRESETS"
            :key="preset.key"
            type="success"
            plain
            round
            @click="applyPreset(preset)"
          >
            {{ preset.label }}
          </wd-tag>
        </view>

        <wd-textarea
          v-model="questionInput"
          placeholder="输入校园防汛、消防预案或处置依据问题..."
          :maxlength="500"
          show-word-limit
          auto-height
        />

        <view class="mt-2">
          <wd-cell-group border>
            <wd-input
              v-model="locationInput"
              label="现场位置"
              label-width="72px"
              clearable
              placeholder="选填，如：东门地下通道 / 三教302"
            />
            <wd-cell title="分块流式输出（SSE）" label="关闭后走非流式 JSON 兜底">
              <wd-switch v-model="preferStreaming" size="22px" />
            </wd-cell>
          </wd-cell-group>
        </view>

        <template #footer>
          <wd-button block type="primary" :loading="asking" @click="submitQuestion">
            {{ asking ? '正在检索有效条款...' : '发起带来源问答' }}
          </wd-button>
        </template>
      </wd-card>

      <!-- 断流恢复 / 回查卡片 -->
      <wd-card custom-class="!mx-0 !mb-4">
        <template #title>
          <text class="text-sm font-bold text-slate-900">断流恢复 · 按 answerId 回查</text>
        </template>
        <wd-cell-group border>
          <wd-input
            v-model="recoverInput"
            label="回答 ID"
            label-width="64px"
            clearable
            placeholder="自动记录最近一次 answerId"
          />
        </wd-cell-group>
        <template #footer>
          <wd-button block plain type="primary" :loading="recovering" @click="recoverById">
            {{ recovering ? '回查中...' : 'GET 查回同一回答' }}
          </wd-button>
        </template>
      </wd-card>

      <view v-if="errorMessage" class="mb-3 rounded-lg bg-red-50 p-3 text-xs text-red-700">
        {{ errorMessage }}
      </view>
      <view v-if="recoveredBanner" class="mb-3 rounded-lg bg-amber-50 p-3 text-xs text-amber-800">
        {{ recoveredBanner }}
      </view>

      <!-- 流式实时预览 -->
      <wd-card v-if="asking && streamingPreview" custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex items-center justify-between">
            <text class="text-sm font-bold text-slate-900">流式预览（SSE Delta）</text>
            <wd-tag type="primary" plain round>
              接收中
            </wd-tag>
          </view>
        </template>
        <view class="whitespace-pre-wrap text-xs leading-relaxed text-slate-800">
          {{ streamingPreview }}
        </view>
      </wd-card>

      <!-- 权威问答结果卡片 -->
      <wd-card v-if="activeAnswer && statusMeta" custom-class="!mx-0 !mb-4">
        <template #title>
          <view class="flex flex-wrap items-center justify-between gap-2">
            <text class="text-sm font-bold text-slate-900">问答结果</text>
            <wd-tag :type="statusMeta.tagType" round>
              {{ statusMeta.label }}
            </wd-tag>
          </view>
        </template>

        <view class="mb-2 flex flex-wrap items-center gap-1.5 text-xs text-slate-500">
          <wd-tag v-if="lastTransport" type="default" plain round>
            {{ lastTransport }}
          </wd-tag>
          <text class="break-all">ID: {{ activeAnswer.answerId }}</text>
        </view>

        <!-- 状态差异化提示 -->
        <view
          v-if="activeAnswer.status === 'NEEDS_CLARIFICATION'"
          class="mb-3 rounded-lg bg-amber-50 p-3 text-xs text-amber-900"
        >
          缺少必要事实，系统暂不编造结论，请在下方补充后重新匹配有效条款。
        </view>
        <view
          v-else-if="activeAnswer.status === 'INSUFFICIENT_EVIDENCE'"
          class="mb-3 rounded-lg bg-slate-100 p-3 text-xs text-slate-700"
        >
          证据缺口：当前有效范围与效期内未找到适用预案条款，系统不编造处置结论。
        </view>
        <view
          v-else-if="activeAnswer.status === 'CONFLICT'"
          class="mb-3 rounded-lg bg-red-50 p-3 text-xs text-red-800"
        >
          {{ activeAnswer.conflictSummary || '检测到两份现行有效条款冲突，已并列展示各方来源，请由管理员在 Web 端登记人工采信。' }}
        </view>
        <view
          v-else-if="activeAnswer.status === 'FAILED'"
          class="mb-3 rounded-lg bg-red-50 p-3 text-xs text-red-800"
        >
          生成失败（{{ activeAnswer.errorCode || 'FAILED' }}）：{{ activeAnswer.errorMessage }}
        </view>

        <!-- 回答正文 -->
        <view
          v-if="activeAnswer.answerText"
          class="mb-3 rounded-lg bg-slate-100 p-3 text-sm leading-relaxed text-slate-900 whitespace-pre-wrap"
        >
          {{ activeAnswer.answerText }}
        </view>

        <!-- 缺事实追问区 -->
        <view
          v-if="activeAnswer.status === 'NEEDS_CLARIFICATION' && activeAnswer.missingFacts.length > 0"
          class="mt-3 rounded-lg border border-amber-200 bg-white p-3"
        >
          <view class="mb-2 text-xs font-bold text-slate-900">
            请补充必要事实
          </view>
          <view
            v-for="fact in activeAnswer.missingFacts"
            :key="fact.field"
            class="mb-2 rounded bg-amber-50 p-2 text-xs text-amber-900"
          >
            <text class="font-semibold">{{ fact.label }}：</text>
            <text>{{ fact.prompt }}</text>
          </view>

          <view
            v-if="activeAnswer.missingFacts.some(f => f.field === 'campusId')"
            class="mt-2 mb-2 flex flex-wrap gap-2"
          >
            <wd-tag
              v-for="campus in campusOptions"
              :key="campus.id"
              :type="followUpCampusId === campus.id ? 'primary' : 'default'"
              :plain="followUpCampusId !== campus.id"
              round
              @click="followUpCampusId = campus.id"
            >
              {{ campus.name }}（{{ campus.code }}）
            </wd-tag>
          </view>

          <wd-cell-group border>
            <wd-input
              v-model="followUpLocation"
              label="楼宇楼层"
              label-width="72px"
              placeholder="如：第三教学楼 3 楼 302"
            />
            <wd-input
              v-model="followUpNote"
              label="补充说明"
              label-width="72px"
              placeholder="选填现场情况"
            />
          </wd-cell-group>

          <view class="mt-3">
            <wd-button
              block
              type="primary"
              :loading="submittingFollowUp"
              @click="submitFollowUp"
            >
              提交补充事实并重新检索
            </wd-button>
          </view>
        </view>

        <!-- 逐项陈述与可打开原文的引用列表 -->
        <view v-if="activeAnswer.claims.length > 0" class="mt-3 flex flex-col gap-3">
          <view class="text-xs font-bold text-slate-700">
            逐项判断与原文依据（点击引用卡片打开条款原文）
          </view>

          <view
            v-for="claim in activeAnswer.claims"
            :key="claim.claimNo"
            class="rounded-lg border border-slate-200 bg-white p-3"
          >
            <view class="mb-2 text-xs font-semibold leading-relaxed text-slate-900">
              {{ claim.claimNo }}. {{ claim.statement }}
            </view>

            <view class="flex flex-col gap-2">
              <view
                v-for="cit in citationsForClaim(claim.citationIds)"
                :key="cit.citationId"
                class="rounded-md border border-slate-200 bg-slate-50 p-2.5"
                @click="openCitationClause(cit)"
              >
                <view class="mb-1 flex flex-wrap items-center gap-1.5">
                  <wd-tag v-if="cit.conflictSide" type="danger" round>
                    {{ cit.conflictSide }}
                  </wd-tag>
                  <wd-tag type="primary" plain round>
                    v{{ cit.edition }}
                  </wd-tag>
                  <wd-tag type="success" plain round>
                    {{ cit.clauseKey }}
                  </wd-tag>
                  <text class="text-xs font-medium text-slate-800">{{ cit.sourceTitle }}</text>
                </view>
                <view class="mb-1 text-xs text-slate-500">
                  {{ cit.locator }}（范围 {{ cit.quotedRange }}）
                </view>
                <view class="text-xs leading-relaxed text-slate-700">
                  “{{ cit.quotedText }}”
                </view>
                <view class="mt-1.5 text-right text-xs font-medium text-emerald-700">
                  打开文档版本与条款原文 →
                </view>
              </view>
            </view>
          </view>
        </view>

        <!-- 管理员已有冲突采信记录（只读展示） -->
        <view v-if="activeAnswer.resolutions.length > 0" class="mt-3 flex flex-col gap-2">
          <view class="text-xs font-bold text-slate-700">
            管理员冲突采信记录（{{ activeAnswer.resolutions.length }}）
          </view>
          <view
            v-for="res in activeAnswer.resolutions"
            :key="res.resolutionId"
            class="rounded-lg border border-emerald-200 bg-emerald-50 p-2.5 text-xs text-emerald-900"
          >
            <view class="font-semibold">
              {{ res.adminDisplayName }} · {{ res.decidedAt }}
            </view>
            <view class="mt-1 leading-relaxed">
              {{ res.reason }}
            </view>
          </view>
        </view>
      </wd-card>
    </template>
  </view>
</template>
