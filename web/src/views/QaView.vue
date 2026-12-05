<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import {
  AlertCircleIcon,
  AlertTriangleIcon,
  BookOpenIcon,
  CheckCircle2Icon,
  FileSearchIcon,
  HelpCircleIcon,
  LogInIcon,
  MessageSquareQuoteIcon,
  RefreshCwIcon,
  ScaleIcon,
  SendIcon,
  ShieldAlertIcon,
} from '@lucide/vue'
import { ApiError } from '@/api/http'
import { fetchKnowledgeClauseDetail, type KnowledgeClauseDetailResponse } from '@/api/knowledge'
import {
  QA_BENCHMARK_PRESETS,
  askKnowledgeQaJson,
  askKnowledgeQaStream,
  createQaConflictResolution,
  fetchKnowledgeQaAnswer,
  generateQaIdempotencyKey,
  type QaAnswerResponse,
  type QaAnswerStatus,
  type QaBenchmarkPreset,
  type QaCitation,
} from '@/api/qa'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { Checkbox } from '@/components/ui/checkbox'
import {
  Empty,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import {
  Field,
  FieldDescription,
  FieldGroup,
  FieldLabel,
  FieldLegend,
  FieldSet,
} from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectLabel,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Separator } from '@/components/ui/separator'
import { Spinner } from '@/components/ui/spinner'
import { Switch } from '@/components/ui/switch'
import { Textarea } from '@/components/ui/textarea'
import { ALL_CAMPUSES_SCOPE, useAuthStore } from '@/stores/auth'

const OMIT_CAMPUS_VALUE = 'OMIT_CAMPUS'

const authStore = useAuthStore()

// Ask form state
const questionInput = ref('东门地下通道暴雨积水该如何处置？暴雨预警颜色能直接替代事件风险等级吗？')
const selectedCampusInput = ref<string>(OMIT_CAMPUS_VALUE)
const supplementLocationInput = ref('')
const useStreamingMode = ref(true)
const asking = ref(false)
const streamingPreview = ref('')
const activeAnswerId = ref<string | null>(null)
const activeAnswer = ref<QaAnswerResponse | null>(null)
const recoveredNotice = ref<string | null>(null)
const errorMessage = ref<string | null>(null)
const feedbackMessage = ref<string | null>(null)

// Follow-up clarification state
const followUpCampusId = ref<string>('')
const followUpLocation = ref('')
const followUpNote = ref('')
const submittingFollowUp = ref(false)

// Recovery lookup state
const recoverAnswerIdInput = ref('')
const recovering = ref(false)

// Clause provenance viewer state
const activeClause = ref<KnowledgeClauseDetailResponse | null>(null)
const activeHighlightRange = ref<string | null>(null)
const loadingClause = ref(false)

// Admin conflict resolution state
const selectedAdoptedClauseIds = ref<string[]>([])
const resolutionReasonInput = ref('')
const submittingResolution = ref(false)

const campusOptions = computed(() => {
  if (authStore.availableCampuses.length > 0) {
    return authStore.availableCampuses
  }
  return authStore.actor?.homeCampus ? [authStore.actor.homeCampus] : []
})

watch(
  () => authStore.selectedCampusId,
  (campusScope) => {
    if (campusScope && campusScope !== ALL_CAMPUSES_SCOPE) {
      selectedCampusInput.value = campusScope
      followUpCampusId.value = campusScope
    } else if (campusOptions.value.length === 1 && campusOptions.value[0]) {
      selectedCampusInput.value = campusOptions.value[0].id
      followUpCampusId.value = campusOptions.value[0].id
    }
  },
  { immediate: true },
)

const statusBadgeVariant = computed<'default' | 'secondary' | 'destructive' | 'outline'>(() => {
  const status = activeAnswer.value?.status
  if (status === 'ANSWERED') return 'default'
  if (status === 'CONFLICT' || status === 'FAILED') return 'destructive'
  if (status === 'NEEDS_CLARIFICATION') return 'secondary'
  return 'outline'
})

function statusLabel(status: QaAnswerStatus): string {
  switch (status) {
    case 'ANSWERED':
      return '有据回答'
    case 'NEEDS_CLARIFICATION':
      return '缺必要事实 · 待追问'
    case 'INSUFFICIENT_EVIDENCE':
      return '无适用依据 · 证据缺口'
    case 'CONFLICT':
      return '有效条款冲突 · 需人工采信'
    case 'FAILED':
      return '生成失败'
  }
}

function clearMessages() {
  errorMessage.value = null
  feedbackMessage.value = null
  recoveredNotice.value = null
}

function formatError(err: unknown, fallback: string): string {
  if (err instanceof ApiError) {
    return err.code ? `[${err.code}] ${err.message}` : err.message
  }
  return err instanceof Error ? err.message : fallback
}

function applyPreset(preset: QaBenchmarkPreset) {
  clearMessages()
  questionInput.value = preset.question
  supplementLocationInput.value = ''
  if (preset.omitCampus) {
    selectedCampusInput.value = OMIT_CAMPUS_VALUE
  } else if (
    authStore.selectedCampusId &&
    authStore.selectedCampusId !== ALL_CAMPUSES_SCOPE
  ) {
    selectedCampusInput.value = authStore.selectedCampusId
  } else if (campusOptions.value[0]) {
    selectedCampusInput.value = campusOptions.value[0].id
  }
  feedbackMessage.value = `已载入评测样本「${preset.label}」：${preset.description}`
}

function handleCampusChange(value: unknown) {
  if (typeof value === 'string') {
    selectedCampusInput.value = value
  }
}

function handleFollowUpCampusChange(value: unknown) {
  if (typeof value === 'string') {
    followUpCampusId.value = value
  }
}

function resetResolutionSelections(answer: QaAnswerResponse) {
  selectedAdoptedClauseIds.value = []
  resolutionReasonInput.value = ''
  if (answer.status === 'NEEDS_CLARIFICATION') {
    const firstCampus = campusOptions.value[0]
    followUpCampusId.value = firstCampus?.id ?? ''
    followUpLocation.value = ''
    followUpNote.value = ''
  }
}

async function submitQuestion() {
  clearMessages()
  const question = questionInput.value.trim()
  if (!question) {
    errorMessage.value = '请输入要咨询的校园安全制度或处置问题。'
    return
  }

  const campusId =
    selectedCampusInput.value === OMIT_CAMPUS_VALUE ? null : selectedCampusInput.value
  const supplementFacts: Record<string, string> = {}
  if (supplementLocationInput.value.trim()) {
    supplementFacts.location = supplementLocationInput.value.trim()
  }

  const payload = {
    question,
    campusId,
    contextType: 'GENERAL' as const,
    supplementFacts: Object.keys(supplementFacts).length > 0 ? supplementFacts : undefined,
    topK: 6,
  }
  const idempotencyKey = generateQaIdempotencyKey('web-qa')

  asking.value = true
  streamingPreview.value = ''
  activeAnswer.value = null
  activeClause.value = null
  activeHighlightRange.value = null

  try {
    if (useStreamingMode.value) {
      const result = await askKnowledgeQaStream(payload, {
        token: authStore.accessToken,
        idempotencyKey,
        onAnswerId: (id) => {
          activeAnswerId.value = id
          recoverAnswerIdInput.value = id
        },
        onDelta: (_chunk, accumulated) => {
          streamingPreview.value = accumulated
        },
      })
      activeAnswer.value = result.answer
      activeAnswerId.value = result.answer.answerId
      recoverAnswerIdInput.value = result.answer.answerId
      streamingPreview.value = result.answer.answerText
      resetResolutionSelections(result.answer)
      if (result.recoveredAfterDisconnect) {
        recoveredNotice.value = `流式传输曾中断，已凭 Location 自动回查同一回答（${result.answer.answerId}）。`
      } else {
        feedbackMessage.value = `SSE 流式完成并已核对最终回答与引用（模式：SSE + GET 权威校验）。`
      }
    } else {
      const answer = await askKnowledgeQaJson(payload, idempotencyKey)
      activeAnswer.value = answer
      activeAnswerId.value = answer.answerId
      recoverAnswerIdInput.value = answer.answerId
      streamingPreview.value = answer.answerText
      resetResolutionSelections(answer)
      feedbackMessage.value = '已通过非流式 JSON 兜底模式获取完整引用与最终状态。'
    }
  } catch (err) {
    errorMessage.value = formatError(err, '问答请求失败')
  } finally {
    asking.value = false
  }
}

async function submitFollowUp() {
  if (!activeAnswer.value) {
    return
  }
  clearMessages()
  const campusId = followUpCampusId.value || null
  const location = followUpLocation.value.trim()
  const note = followUpNote.value.trim()
  const supplementFacts: Record<string, string> = {}
  if (location) {
    supplementFacts.location = location
  }
  const followUpText =
    note ||
    [campusId ? '已补充发生校区' : '', location ? `具体位置：${location}` : '']
      .filter(Boolean)
      .join('，') ||
    '已补充必要事实，请重新匹配有效条款。'

  submittingFollowUp.value = true
  try {
    const answer = await askKnowledgeQaJson(
      {
        question: followUpText,
        campusId,
        contextType: 'GENERAL',
        parentAnswerId: activeAnswer.value.answerId,
        supplementFacts: Object.keys(supplementFacts).length > 0 ? supplementFacts : undefined,
        topK: 6,
      },
      generateQaIdempotencyKey('web-qa-followup'),
    )
    activeAnswer.value = answer
    activeAnswerId.value = answer.answerId
    recoverAnswerIdInput.value = answer.answerId
    streamingPreview.value = answer.answerText
    resetResolutionSelections(answer)
    feedbackMessage.value = '已基于补充事实重新检索有效条款并生成回答。'
  } catch (err) {
    errorMessage.value = formatError(err, '补充事实续问失败')
  } finally {
    submittingFollowUp.value = false
  }
}

async function recoverAnswerById() {
  clearMessages()
  const targetId = recoverAnswerIdInput.value.trim()
  if (!targetId) {
    errorMessage.value = '请输入要回查的 answerId。'
    return
  }
  recovering.value = true
  try {
    const answer = await fetchKnowledgeQaAnswer(targetId)
    activeAnswer.value = answer
    activeAnswerId.value = answer.answerId
    streamingPreview.value = answer.answerText
    resetResolutionSelections(answer)
    recoveredNotice.value = `已从后端恢复回答记录 ${answer.answerId}（状态：${statusLabel(answer.status)}）。`
  } catch (err) {
    errorMessage.value = formatError(err, '回查回答记录失败')
  } finally {
    recovering.value = false
  }
}

async function openClauseProvenance(citation: QaCitation) {
  loadingClause.value = true
  activeHighlightRange.value = citation.quotedRange
  errorMessage.value = null
  try {
    activeClause.value = await fetchKnowledgeClauseDetail(citation.clauseVersionId)
  } catch (err) {
    errorMessage.value = formatError(err, '加载条款原文失败')
  } finally {
    loadingClause.value = false
  }
}

function toggleAdoptedClause(clauseVersionId: string, checked: boolean | 'indeterminate') {
  const isChecked = checked === true
  const next = new Set(selectedAdoptedClauseIds.value)
  if (isChecked) {
    next.add(clauseVersionId)
  } else {
    next.delete(clauseVersionId)
  }
  selectedAdoptedClauseIds.value = Array.from(next)
}

async function submitConflictResolution() {
  if (!activeAnswer.value) {
    return
  }
  clearMessages()
  if (selectedAdoptedClauseIds.value.length === 0) {
    errorMessage.value = '请至少勾选一条冲突来源中的有效条款作为采信依据。'
    return
  }
  const reason = resolutionReasonInput.value.trim()
  if (!reason) {
    errorMessage.value = '请填写人工采信理由。'
    return
  }
  submittingResolution.value = true
  try {
    await createQaConflictResolution(
      activeAnswer.value.answerId,
      {
        adoptedClauseVersionIds: selectedAdoptedClauseIds.value,
        reason,
      },
      generateQaIdempotencyKey('web-qa-resolve'),
    )
    const refreshed = await fetchKnowledgeQaAnswer(activeAnswer.value.answerId)
    activeAnswer.value = refreshed
    resolutionReasonInput.value = ''
    selectedAdoptedClauseIds.value = []
    feedbackMessage.value = '已登记冲突条款人工采信理由，原冲突回答与双方引用完整保留。'
  } catch (err) {
    errorMessage.value = formatError(err, '提交人工采信失败')
  } finally {
    submittingResolution.value = false
  }
}

function citationsForClaim(claimCitationIds: string[]): QaCitation[] {
  if (!activeAnswer.value) {
    return []
  }
  const idSet = new Set(claimCitationIds)
  return activeAnswer.value.citations.filter((c) => idSet.has(c.citationId))
}

const uniqueCitedClauses = computed(() => {
  if (!activeAnswer.value) {
    return []
  }
  const seen = new Set<string>()
  const list: QaCitation[] = []
  for (const cit of activeAnswer.value.citations) {
    if (!seen.has(cit.clauseVersionId)) {
      seen.add(cit.clauseVersionId)
      list.push(cit)
    }
  }
  return list
})
</script>

<template>
  <div class="mx-auto flex max-w-6xl flex-col gap-6">
    <!-- 未登录提示 -->
    <Card v-if="!authStore.isAuthenticated">
      <CardHeader>
        <CardTitle>请先登录模拟账号</CardTitle>
        <CardDescription>
          可追溯制度问答严格按当前身份与授权校区过滤现行有效条款，并保留提问记录与管理员人工采信链。
        </CardDescription>
      </CardHeader>
      <CardFooter>
        <Button as-child>
          <RouterLink to="/login">
            <LogInIcon data-icon="inline-start" />
            前往登录模拟账号
          </RouterLink>
        </Button>
      </CardFooter>
    </Card>

    <template v-else>
      <Alert v-if="errorMessage" variant="destructive">
        <AlertCircleIcon />
        <AlertTitle>请求受阻或失败</AlertTitle>
        <AlertDescription>{{ errorMessage }}</AlertDescription>
      </Alert>

      <Alert v-if="recoveredNotice">
        <RefreshCwIcon />
        <AlertTitle>断流恢复 / 回查提示</AlertTitle>
        <AlertDescription>{{ recoveredNotice }}</AlertDescription>
      </Alert>

      <Alert v-if="feedbackMessage">
        <CheckCircle2Icon />
        <AlertTitle>操作提示</AlertTitle>
        <AlertDescription>{{ feedbackMessage }}</AlertDescription>
      </Alert>

      <!-- 提问输入与双模式控制 -->
      <Card>
        <CardHeader>
          <div class="flex flex-wrap items-center justify-between gap-3">
            <div class="flex flex-col gap-1">
              <CardTitle>带来源的制度问答（SSE / JSON 双模式）</CardTitle>
              <CardDescription>
                仅检索当前校区已审核启用、索引就绪且在有效期内的公开预案条款；缺事实追问、无依据明示缺口、条款冲突并列展示。
              </CardDescription>
            </div>
            <div class="flex items-center gap-2">
              <Badge variant="outline">S05 · Grounded QA</Badge>
              <Badge :variant="useStreamingMode ? 'default' : 'secondary'">
                {{ useStreamingMode ? 'SSE 流式模式' : 'JSON 兜底模式' }}
              </Badge>
            </div>
          </div>
        </CardHeader>

        <CardContent class="flex flex-col gap-5">
          <!-- 快速评测样本 -->
          <div class="flex flex-col gap-2">
            <span class="text-xs font-medium text-muted-foreground">
              快捷评测场景样本（R雨 / R火）：
            </span>
            <div class="flex flex-wrap gap-2">
              <Button
                v-for="preset in QA_BENCHMARK_PRESETS"
                :key="preset.key"
                variant="outline"
                size="sm"
                type="button"
                @click="applyPreset(preset)"
              >
                <MessageSquareQuoteIcon data-icon="inline-start" />
                {{ preset.label }}
              </Button>
            </div>
          </div>

          <Separator />

          <FieldGroup>
            <div class="grid gap-4 md:grid-cols-2">
              <Field>
                <FieldLabel for="qa-campus-select">适用校区范围</FieldLabel>
                <Select
                  :model-value="selectedCampusInput"
                  @update:model-value="handleCampusChange"
                >
                  <SelectTrigger id="qa-campus-select">
                    <SelectValue placeholder="选择适用校区" />
                  </SelectTrigger>
                  <SelectContent>
                    <SelectGroup>
                      <SelectLabel>查询校区</SelectLabel>
                      <SelectItem :value="OMIT_CAMPUS_VALUE">
                        不指定校区（用于验证缺校区追问）
                      </SelectItem>
                      <SelectItem
                        v-for="campus in campusOptions"
                        :key="campus.id"
                        :value="campus.id"
                      >
                        {{ campus.name }}（{{ campus.code }}）
                      </SelectItem>
                    </SelectGroup>
                  </SelectContent>
                </Select>
                <FieldDescription>
                  多校区管理员或师生省略校区且问题未明确指向唯一校区时，将返回追问而非猜测校区。
                </FieldDescription>
              </Field>

              <Field>
                <FieldLabel for="qa-location-input">补充现场位置（可选）</FieldLabel>
                <Input
                  id="qa-location-input"
                  v-model="supplementLocationInput"
                  placeholder="如：东门地下通道 / 第三教学楼 3 楼 302"
                />
                <FieldDescription>
                  结构化传入 supplementFacts.location，辅助条款精准定位。
                </FieldDescription>
              </Field>
            </div>

            <Field>
              <FieldLabel for="qa-question-textarea">提问内容</FieldLabel>
              <Textarea
                id="qa-question-textarea"
                v-model="questionInput"
                rows="3"
                placeholder="输入与校园安全预案、预警响应、火情核实或处置流程相关的问题..."
              />
            </Field>

            <Field orientation="horizontal">
              <Switch id="qa-sse-switch" v-model="useStreamingMode" />
              <div class="flex flex-col gap-0.5">
                <FieldLabel for="qa-sse-switch">启用 SSE 分块流式输出（POST + Accept: text/event-stream）</FieldLabel>
                <FieldDescription>
                  关闭后改走同路径 Accept: application/json 非流式兜底，返回同等引用与最终状态。
                </FieldDescription>
              </div>
            </Field>
          </FieldGroup>
        </CardContent>

        <CardFooter class="flex flex-wrap items-center justify-between gap-3">
          <div class="flex flex-1 flex-wrap items-center gap-2">
            <Input
              v-model="recoverAnswerIdInput"
              class="max-w-xs font-mono text-xs"
              placeholder="输入 answerId 按 GET 回查 / 断流恢复"
              aria-label="回查 answerId"
            />
            <Button
              variant="outline"
              size="sm"
              type="button"
              :disabled="recovering"
              @click="recoverAnswerById"
            >
              <Spinner v-if="recovering" data-icon="inline-start" />
              <RefreshCwIcon v-else data-icon="inline-start" />
              回查同一回答
            </Button>
          </div>

          <Button type="button" :disabled="asking" @click="submitQuestion">
            <Spinner v-if="asking" data-icon="inline-start" />
            <SendIcon v-else data-icon="inline-start" />
            {{ asking ? '正在检索有效条款并生成...' : '发起带来源问答' }}
          </Button>
        </CardFooter>
      </Card>

      <!-- 实时流式预览（进行中） -->
      <Card v-if="asking && streamingPreview">
        <CardHeader>
          <div class="flex items-center justify-between gap-2">
            <CardTitle>实时流式预览（SSE Delta）</CardTitle>
            <Badge v-if="activeAnswerId" variant="outline" class="font-mono text-xs">
              {{ activeAnswerId }}
            </Badge>
          </div>
          <CardDescription>
            正在接收分块预览，流结束后将自动拉取完整逐项引用与权威状态。
          </CardDescription>
        </CardHeader>
        <CardContent>
          <p class="whitespace-pre-wrap text-sm leading-relaxed">{{ streamingPreview }}</p>
        </CardContent>
      </Card>

      <!-- 问答结果与原文定位双栏 -->
      <div v-if="activeAnswer" class="grid gap-6 lg:grid-cols-12">
        <!-- 左栏：回答正文、逐项引用、追问或冲突采信 -->
        <div class="flex flex-col gap-6 lg:col-span-7">
          <Card>
            <CardHeader>
              <div class="flex flex-wrap items-center justify-between gap-2">
                <CardTitle>问答结果</CardTitle>
                <div class="flex flex-wrap items-center gap-2">
                  <Badge :variant="statusBadgeVariant">
                    {{ statusLabel(activeAnswer.status) }}
                  </Badge>
                  <Badge variant="outline" class="font-mono text-xs">
                    {{ activeAnswer.modelName }}
                  </Badge>
                </div>
              </div>
              <CardDescription class="font-mono text-xs">
                answerId: {{ activeAnswer.answerId }} · retrievedAt: {{ activeAnswer.retrievedAt }}
              </CardDescription>
            </CardHeader>

            <CardContent class="flex flex-col gap-4">
              <!-- 按最终状态区分反馈 -->
              <Alert v-if="activeAnswer.status === 'NEEDS_CLARIFICATION'">
                <HelpCircleIcon />
                <AlertTitle>缺少必要事实，暂不编造结论</AlertTitle>
                <AlertDescription>
                  请补充下方必要事实后发起续问，系统将基于补充信息重新匹配有效条款。
                </AlertDescription>
              </Alert>

              <Alert v-else-if="activeAnswer.status === 'INSUFFICIENT_EVIDENCE'">
                <FileSearchIcon />
                <AlertTitle>未找到适用有效条款（证据缺口）</AlertTitle>
                <AlertDescription>
                  当前校区现行有效公开预案未覆盖该问题，系统已明确标注缺口且不编造处置建议。
                </AlertDescription>
              </Alert>

              <Alert v-else-if="activeAnswer.status === 'CONFLICT'" variant="destructive">
                <AlertTriangleIcon />
                <AlertTitle>检索到有效条款冲突，已并列展示各方来源</AlertTitle>
                <AlertDescription>
                  {{ activeAnswer.conflictSummary || '存在相互冲突的现行有效条款，请由值班管理员结合现场情况审阅并登记采信理由。' }}
                </AlertDescription>
              </Alert>

              <Alert v-else-if="activeAnswer.status === 'FAILED'" variant="destructive">
                <ShieldAlertIcon />
                <AlertTitle>生成异常（{{ activeAnswer.errorCode || 'FAILED' }}）</AlertTitle>
                <AlertDescription>
                  {{ activeAnswer.errorMessage || '模型调用失败，该记录已持久化，可稍后重试或人工查阅原文。' }}
                </AlertDescription>
              </Alert>

              <div
                v-if="activeAnswer.answerText"
                class="rounded-lg border bg-muted/40 p-4 text-sm leading-relaxed whitespace-pre-wrap"
              >
                {{ activeAnswer.answerText }}
              </div>

              <!-- 缺失事实追问表单 -->
              <div
                v-if="activeAnswer.status === 'NEEDS_CLARIFICATION' && activeAnswer.missingFacts.length > 0"
                class="flex flex-col gap-4 rounded-lg border p-4"
              >
                <div class="flex flex-col gap-2">
                  <span class="text-sm font-semibold">待补充的必要事实</span>
                  <div
                    v-for="fact in activeAnswer.missingFacts"
                    :key="fact.field"
                    class="flex flex-col gap-1 rounded-md bg-muted/50 p-3 text-xs"
                  >
                    <div class="flex items-center gap-2">
                      <Badge variant="secondary">{{ fact.label }}</Badge>
                      <span class="font-mono text-muted-foreground">{{ fact.field }}</span>
                    </div>
                    <span class="text-muted-foreground">{{ fact.prompt }}</span>
                  </div>
                </div>

                <Separator />

                <FieldGroup>
                  <Field v-if="activeAnswer.missingFacts.some((f) => f.field === 'campusId')">
                    <FieldLabel for="followup-campus">补充发生校区</FieldLabel>
                    <Select
                      :model-value="followUpCampusId"
                      @update:model-value="handleFollowUpCampusChange"
                    >
                      <SelectTrigger id="followup-campus">
                        <SelectValue placeholder="请选择发生校区" />
                      </SelectTrigger>
                      <SelectContent>
                        <SelectGroup>
                          <SelectLabel>可选校区</SelectLabel>
                          <SelectItem
                            v-for="campus in campusOptions"
                            :key="campus.id"
                            :value="campus.id"
                          >
                            {{ campus.name }}（{{ campus.code }}）
                          </SelectItem>
                        </SelectGroup>
                      </SelectContent>
                    </Select>
                  </Field>

                  <Field>
                    <FieldLabel for="followup-location">补充楼宇/楼层位置</FieldLabel>
                    <Input
                      id="followup-location"
                      v-model="followUpLocation"
                      placeholder="例如：第三教学楼 3 楼 302 室"
                    />
                  </Field>

                  <Field>
                    <FieldLabel for="followup-note">补充说明（可选）</FieldLabel>
                    <Input
                      id="followup-note"
                      v-model="followUpNote"
                      placeholder="例如：现场仅闻到轻微烟味，未见明火"
                    />
                  </Field>
                </FieldGroup>

                <div class="flex justify-end">
                  <Button
                    type="button"
                    size="sm"
                    :disabled="submittingFollowUp"
                    @click="submitFollowUp"
                  >
                    <Spinner v-if="submittingFollowUp" data-icon="inline-start" />
                    <SendIcon v-else data-icon="inline-start" />
                    提交补充事实并重新检索
                  </Button>
                </div>
              </div>

              <!-- 逐项陈述与原文引用 -->
              <div v-if="activeAnswer.claims.length > 0" class="flex flex-col gap-3">
                <Separator />
                <div class="flex items-center justify-between">
                  <span class="text-sm font-semibold">
                    逐项制度判断与原文依据（{{ activeAnswer.claims.length }}）
                  </span>
                  <span class="text-xs text-muted-foreground">
                    点击任意引用卡片可在右侧打开对应文档版本与条款原文
                  </span>
                </div>

                <div
                  v-for="claim in activeAnswer.claims"
                  :key="claim.claimNo"
                  class="flex flex-col gap-3 rounded-lg border p-4"
                >
                  <div class="flex items-start justify-between gap-2">
                    <span class="text-sm font-medium leading-relaxed">
                      {{ claim.claimNo }}. {{ claim.statement }}
                    </span>
                    <Badge
                      :variant="
                        claim.evidenceStatus === 'CONFLICTING'
                          ? 'destructive'
                          : claim.supported
                            ? 'secondary'
                            : 'outline'
                      "
                    >
                      {{
                        claim.evidenceStatus === 'CONFLICTING'
                          ? '冲突来源'
                          : claim.supported
                            ? '条款支持'
                            : '待核实'
                      }}
                    </Badge>
                  </div>

                  <div class="flex flex-col gap-2">
                    <div
                      v-for="cit in citationsForClaim(claim.citationIds)"
                      :key="cit.citationId"
                      class="flex flex-col gap-2 rounded-md border bg-muted/30 p-3"
                    >
                      <div class="flex flex-wrap items-center justify-between gap-2">
                        <div class="flex flex-wrap items-center gap-1.5">
                          <Badge v-if="cit.conflictSide" variant="destructive">
                            {{ cit.conflictSide }}
                          </Badge>
                          <Badge variant="outline">v{{ cit.edition }}</Badge>
                          <Badge variant="secondary">{{ cit.clauseKey }}</Badge>
                          <span class="text-xs font-medium">{{ cit.sourceTitle }}</span>
                        </div>
                        <Button
                          variant="outline"
                          size="sm"
                          type="button"
                          @click="openClauseProvenance(cit)"
                        >
                          <BookOpenIcon data-icon="inline-start" />
                          查看原文
                        </Button>
                      </div>
                      <span class="text-xs text-muted-foreground">
                        位置：{{ cit.locator }} · 范围：{{ cit.quotedRange }} · 发布单位：{{ cit.publisher }}
                      </span>
                      <p class="text-xs leading-relaxed text-foreground/90">
                        “{{ cit.quotedText }}”
                      </p>
                    </div>
                  </div>
                </div>
              </div>
            </CardContent>

            <CardFooter class="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
              <span>
                Token 统计：prompt {{ activeAnswer.usage.promptTokens }} / completion
                {{ activeAnswer.usage.completionTokens }}
              </span>
              <span>提示版本：{{ activeAnswer.promptVersion }}</span>
            </CardFooter>
          </Card>

          <!-- 冲突条款管理员人工采信区 -->
          <Card v-if="activeAnswer.status === 'CONFLICT'">
            <CardHeader>
              <div class="flex items-center justify-between gap-2">
                <CardTitle>冲突条款人工采信记录</CardTitle>
                <Badge variant="outline">保留原回答与各方引用</Badge>
              </div>
              <CardDescription>
                仅值班管理员可针对冲突回答记录采信条款与理由；提交后原冲突状态与双方来源保持不变，便于复盘追溯。
              </CardDescription>
            </CardHeader>

            <CardContent class="flex flex-col gap-4">
              <!-- 已有采信记录 -->
              <div v-if="activeAnswer.resolutions.length > 0" class="flex flex-col gap-2">
                <span class="text-xs font-medium text-muted-foreground">
                  已登记人工采信记录（{{ activeAnswer.resolutions.length }}）
                </span>
                <div
                  v-for="res in activeAnswer.resolutions"
                  :key="res.resolutionId"
                  class="flex flex-col gap-1.5 rounded-lg border bg-muted/30 p-3 text-xs"
                >
                  <div class="flex flex-wrap items-center justify-between gap-2">
                    <span class="font-semibold">{{ res.adminDisplayName }}</span>
                    <span class="font-mono text-muted-foreground">{{ res.decidedAt }}</span>
                  </div>
                  <p class="leading-relaxed">{{ res.reason }}</p>
                  <span class="font-mono text-muted-foreground">
                    采信条款版本：{{ res.adoptedClauseVersionIds.join(', ') }}
                  </span>
                </div>
              </div>

              <!-- 管理员登记新采信 -->
              <template v-if="authStore.isDutyAdmin">
                <Separator v-if="activeAnswer.resolutions.length > 0" />
                <FieldSet>
                  <FieldLegend>勾选本次采信的有效条款版本</FieldLegend>
                  <FieldGroup>
                    <Field
                      v-for="cit in uniqueCitedClauses"
                      :key="cit.clauseVersionId"
                      orientation="horizontal"
                    >
                      <Checkbox
                        :id="`adopt-${cit.clauseVersionId}`"
                        :model-value="selectedAdoptedClauseIds.includes(cit.clauseVersionId)"
                        @update:model-value="toggleAdoptedClause(cit.clauseVersionId, $event)"
                      />
                      <FieldLabel :for="`adopt-${cit.clauseVersionId}`">
                        [{{ cit.conflictSide || cit.clauseKey }}] {{ cit.sourceTitle }}（v{{
                          cit.edition
                        }}）· {{ cit.locator }}
                      </FieldLabel>
                    </Field>
                  </FieldGroup>
                </FieldSet>

                <FieldGroup>
                  <Field>
                    <FieldLabel for="resolution-reason">人工采信理由</FieldLabel>
                    <Textarea
                      id="resolution-reason"
                      v-model="resolutionReasonInput"
                      rows="3"
                      placeholder="说明结合现场核实情况采信上述条款的具体理由..."
                    />
                  </Field>
                </FieldGroup>
              </template>

              <Alert v-else>
                <ScaleIcon />
                <AlertTitle>需要值班管理员权限</AlertTitle>
                <AlertDescription>
                  当前角色仅可查看并列冲突条款，冲突采信需由具备对应校区授权的值班管理员登记。
                </AlertDescription>
              </Alert>
            </CardContent>

            <CardFooter v-if="authStore.isDutyAdmin" class="justify-end">
              <Button
                type="button"
                :disabled="submittingResolution"
                @click="submitConflictResolution"
              >
                <Spinner v-if="submittingResolution" data-icon="inline-start" />
                <ScaleIcon v-else data-icon="inline-start" />
                记录人工采信理由
              </Button>
            </CardFooter>
          </Card>
        </div>

        <!-- 右栏：条款原文与文档版本溯源 -->
        <div class="flex flex-col gap-6 lg:col-span-5">
          <Card>
            <CardHeader>
              <CardTitle>条款原文与版本定位</CardTitle>
              <CardDescription>
                核对引用对应的公开文档版本、发布单位、适用校区及条款全文。
              </CardDescription>
            </CardHeader>

            <CardContent>
              <div v-if="loadingClause" class="flex items-center gap-2 py-8 text-sm text-muted-foreground">
                <Spinner />
                <span>正在加载条款原文...</span>
              </div>

              <div v-else-if="activeClause" class="flex flex-col gap-4">
                <div class="flex flex-wrap items-center gap-2">
                  <Badge>{{ activeClause.clauseKey }}</Badge>
                  <Badge variant="outline">v{{ activeClause.version.edition }}</Badge>
                  <Badge variant="secondary">{{ activeClause.version.status }}</Badge>
                  <Badge v-if="activeHighlightRange" variant="outline">
                    引用范围 {{ activeHighlightRange }}
                  </Badge>
                </div>

                <div class="flex flex-col gap-1">
                  <span class="text-sm font-semibold">{{ activeClause.clauseTitle }}</span>
                  <span class="text-xs text-muted-foreground">{{ activeClause.locator }}</span>
                </div>

                <div class="rounded-lg border bg-muted/40 p-4 text-sm leading-relaxed whitespace-pre-wrap">
                  {{ activeClause.originalText }}
                </div>

                <Separator />

                <div class="flex flex-col gap-1.5 text-xs text-muted-foreground">
                  <span>文档标题：{{ activeClause.source.title }}</span>
                  <span>发布单位：{{ activeClause.source.publisher }}</span>
                  <span>公开出处：{{ activeClause.source.publicOrigin }}</span>
                  <span>
                    适用校区：{{
                      activeClause.version.scopeType === 'ALL_CAMPUSES'
                        ? '全校通用'
                        : activeClause.version.campuses.map((c) => c.name).join('、')
                    }}
                  </span>
                  <span>生效区间：{{ activeClause.validFrom }} ~ {{ activeClause.validUntil ?? '长期有效' }}</span>
                </div>
              </div>

              <Empty v-else>
                <EmptyHeader>
                  <EmptyMedia variant="icon">
                    <BookOpenIcon />
                  </EmptyMedia>
                  <EmptyTitle>尚未打开引用原文</EmptyTitle>
                  <EmptyDescription>
                    在左侧回答结果的任意引用卡片上点击「查看原文」，即可在此核对对应文档版本与完整条款。
                  </EmptyDescription>
                </EmptyHeader>
              </Empty>
            </CardContent>
          </Card>
        </div>
      </div>
    </template>
  </div>
</template>
