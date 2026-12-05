<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import {
  AlertTriangleIcon,
  BotIcon,
  CheckCircle2Icon,
  ClipboardCheckIcon,
  FileWarningIcon,
  ListChecksIcon,
  PlusIcon,
  RefreshCwIcon,
  SendIcon,
  Trash2Icon,
  XCircleIcon,
} from '@lucide/vue'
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
import { Empty, EmptyDescription, EmptyHeader, EmptyTitle } from '@/components/ui/empty'
import { Field, FieldDescription, FieldGroup, FieldLabel } from '@/components/ui/field'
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
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { Textarea } from '@/components/ui/textarea'
import {
  confirmTaskDispatchDraft,
  createTaskDispatchDraft,
  dismissActionDraft,
  executeIncidentTaskDispatch,
  fetchActionDraftDetail,
  fetchActionDrafts,
  fetchCampusResponders,
  fetchTaskDetail,
  fetchTasks,
  generateAssistantIdempotencyKey,
  reviseTaskDispatchDraft,
  runAssistantJson,
  runAssistantStream,
  type ActionDraftConfirmation,
  type ActionDraftDetail,
  type ActionDraftSummary,
  type AssistantRunMode,
  type AssistantRunResponse,
  type CampusResponder,
  type ExecuteTaskDispatchResponse,
  type TaskDetailResponse,
  type TaskDispatchDraftPayload,
  type TaskDraftItem,
  type TaskSummary,
} from '@/api/assistant'
import { fetchIncidentDetail, fetchIncidents, type IncidentSummary } from '@/api/incidents'
import { ALL_CAMPUSES_SCOPE, useAuthStore } from '@/stores/auth'

const authStore = useAuthStore()

const activeTab = ref('orchestrate')
const globalError = ref<string | null>(null)
const globalMessage = ref<string | null>(null)

// Incidents & responders
const incidents = ref<IncidentSummary[]>([])
const loadingIncidents = ref(false)
const selectedIncidentId = ref('')
const selectedIncidentVersion = ref<number>(1)
const selectedIncidentRisk = ref<string | null>(null)
const selectedIncidentCampusId = ref<string>('')
const campusResponders = ref<CampusResponder[]>([])

// Agent orchestration state
const runMode = ref<AssistantRunMode>('DRAFT_TASKS')
const runInstruction = ref('请结合本校区现行预案与现场上报，拟定可执行的协同处置任务草案。')
const useStreaming = ref(true)
const runningAgent = ref(false)
const streamingPreview = ref('')
const currentRun = ref<AssistantRunResponse | null>(null)

// Draft queue & detail state
const draftQueue = ref<ActionDraftSummary[]>([])
const loadingDrafts = ref(false)
const selectedDraft = ref<ActionDraftDetail | null>(null)
const editableNote = ref('')
const editableItems = ref<TaskDraftItem[]>([])
const selectedItemIds = ref<string[]>([])
const editReason = ref('管理员审阅并调整负责人与完成要求')
const dismissReason = ref('')
const activeConfirmation = ref<ActionDraftConfirmation | null>(null)
const lastDispatchResult = ref<ExecuteTaskDispatchResponse | null>(null)
const savingRevision = ref(false)
const confirmingDraft = ref(false)
const executingDispatch = ref(false)
const dismissingDraft = ref(false)

// Manual fallback draft creation
const creatingManualDraft = ref(false)

// Dispatched tasks state
const tasks = ref<TaskSummary[]>([])
const loadingTasks = ref(false)
const selectedTaskDetail = ref<TaskDetailResponse | null>(null)

const activeCampusFilter = computed(() => {
  if (!authStore.selectedCampusId || authStore.selectedCampusId === ALL_CAMPUSES_SCOPE) {
    return undefined
  }
  return authStore.selectedCampusId
})

const selectedIncident = computed(
  () => incidents.value.find((inc) => inc.incidentId === selectedIncidentId.value) ?? null,
)

const draftResponders = computed<CampusResponder[]>(() => {
  if (selectedDraft.value?.eligibleResponders && selectedDraft.value.eligibleResponders.length > 0) {
    return selectedDraft.value.eligibleResponders
  }
  return campusResponders.value
})

function extractErrorMessage(err: unknown, fallback: string): string {
  if (err && typeof err === 'object' && 'message' in err && typeof err.message === 'string') {
    return err.message
  }
  return fallback
}

function resolveActionTypeLabel(actionType: string): string {
  switch (actionType) {
    case 'PUBLISH_NOTICE':
      return '通知发布草案'
    case 'SET_RISK_LEVEL':
      return '风险定级草案'
    case 'DISPATCH_TASKS':
      return '任务派发草案'
    default:
      return actionType
  }
}

function resolveStatusVariant(
  status: string,
): 'default' | 'secondary' | 'destructive' | 'outline' {
  switch (status) {
    case 'COMPLETED':
    case 'EXECUTED':
    case 'ACCEPTED':
      return 'default'
    case 'FAILED':
    case 'DISMISSED':
    case 'STALE':
    case 'CANCELLED':
      return 'destructive'
    case 'CONFIRMED':
    case 'ASSIGNED':
    case 'IN_PROGRESS':
      return 'secondary'
    default:
      return 'outline'
  }
}

async function loadIncidents() {
  if (!authStore.isDutyAdmin) {
    return
  }
  loadingIncidents.value = true
  try {
    const res = await fetchIncidents({
      campusId: activeCampusFilter.value,
      page: 1,
      size: 50,
    })
    incidents.value = res.items
    if (!selectedIncidentId.value && res.items.length > 0) {
      selectedIncidentId.value = res.items[0]!.incidentId
    }
    if (selectedIncidentId.value) {
      await syncSelectedIncidentContext(selectedIncidentId.value)
    }
  } catch (err) {
    globalError.value = extractErrorMessage(err, '加载授权校区事件列表失败')
  } finally {
    loadingIncidents.value = false
  }
}

async function syncSelectedIncidentContext(incidentId: string) {
  if (!incidentId) {
    return
  }
  try {
    const detail = await fetchIncidentDetail(incidentId)
    selectedIncidentVersion.value = detail.version
    selectedIncidentRisk.value = detail.currentRisk
    selectedIncidentCampusId.value = detail.campusId
    const respDir = await fetchCampusResponders(detail.campusId)
    campusResponders.value = respDir.items
  } catch (err) {
    globalError.value = extractErrorMessage(err, '读取事件详情或校区处置人员目录失败')
  }
}

async function loadDraftQueue() {
  if (!authStore.isDutyAdmin) {
    return
  }
  loadingDrafts.value = true
  try {
    const res = await fetchActionDrafts({
      campusId: activeCampusFilter.value,
      page: 1,
      size: 50,
    })
    draftQueue.value = res.items
  } catch (err) {
    globalError.value = extractErrorMessage(err, '加载行动草案队列失败')
  } finally {
    loadingDrafts.value = false
  }
}

async function loadTasks() {
  if (!authStore.isDutyAdmin) {
    return
  }
  loadingTasks.value = true
  try {
    const res = await fetchTasks({
      campusId: activeCampusFilter.value,
      page: 1,
      size: 50,
    })
    tasks.value = res.items
  } catch (err) {
    globalError.value = extractErrorMessage(err, '加载已派发协同任务列表失败')
  } finally {
    loadingTasks.value = false
  }
}

async function handleRunAgent(parentRunId?: string | null) {
  if (!selectedIncidentId.value) {
    globalError.value = '请先选择一件待协助处理的已受理事件'
    return
  }
  runningAgent.value = true
  globalError.value = null
  globalMessage.value = null
  streamingPreview.value = ''

  const payload = {
    contextType: 'INCIDENT' as const,
    contextId: selectedIncidentId.value,
    mode: runMode.value,
    instruction: runInstruction.value.trim(),
    parentRunId: parentRunId ?? null,
  }
  const key = generateAssistantIdempotencyKey('web-run')

  try {
    let runResult: AssistantRunResponse
    if (useStreaming.value) {
      const streamed = await runAssistantStream(payload, {
        token: authStore.accessToken,
        idempotencyKey: key,
        onDelta: (_chunk, accumulated) => {
          streamingPreview.value = accumulated
        },
      })
      runResult = streamed.run
    } else {
      runResult = await runAssistantJson(payload, key)
    }

    currentRun.value = runResult
    if (runResult.status === 'FAILED') {
      globalError.value = `智能体在步骤 ${runResult.failureStep ?? 'unknown'} 中断（${runResult.errorCode ?? 'FAILED'}），已保留现场核实材料，可点击重试或转手工拟稿。`
    } else {
      globalMessage.value =
        runResult.generatedDraftIds.length > 0
          ? '已生成独立待审草案（正式通知与正式任务增量均为 0），可切换至“草案审阅与派发”核对确认。'
          : '智能体已完成只读整理。'
      await loadDraftQueue()
      if (runResult.generatedDraftIds.length > 0) {
        await openDraft(runResult.generatedDraftIds[0]!)
      }
    }
  } catch (err) {
    globalError.value = extractErrorMessage(err, '智能体运行请求失败')
  } finally {
    runningAgent.value = false
  }
}

async function handleManualFallbackDraft() {
  if (!selectedIncidentId.value) {
    globalError.value = '请先选择目标事件后再手工拟定任务草案'
    return
  }
  if (campusResponders.value.length === 0) {
    globalError.value = '当前校区暂无可用处置人员，无法创建手工任务草案'
    return
  }
  creatingManualDraft.value = true
  globalError.value = null
  globalMessage.value = null
  try {
    const first = campusResponders.value[0]!
    const second = campusResponders.value[1] ?? first
    const loc = selectedIncident.value?.locationSummary || '事件现场'
    const draft = await createTaskDispatchDraft(
      selectedIncidentId.value,
      {
        note: '管理员结合已核实材料手工拟定任务派发草案',
        items: [
          {
            itemId: `manual-${Date.now()}-1`,
            mode: 'NEW',
            title: `${loc}现场警戒与人员引导`,
            requirementDescription: `完成${loc}周边警戒隔离与通行引导`,
            required: true,
            assigneeId: first.accountId,
            acceptanceCriteria: '布设警戒线并回传现场照片',
          },
          {
            itemId: `manual-${Date.now()}-2`,
            mode: 'NEW',
            title: `${loc}现场排险与处置`,
            requirementDescription: `协同开展${loc}现场排险清障处置`,
            required: true,
            assigneeId: second.accountId,
            acceptanceCriteria: '消除现场隐患并提交完成说明',
          },
        ],
      },
      '工具超时或人工接管手工拟稿',
      [],
      generateAssistantIdempotencyKey('manual-task-draft'),
    )
    await loadDraftQueue()
    applyDraftToEditor(draft)
    activeTab.value = 'drafts'
    globalMessage.value = '已基于已核实材料创建手工任务派发草案（正式任务增量为 0），请勾选确认后执行。'
  } catch (err) {
    globalError.value = extractErrorMessage(err, '手工创建任务草案失败')
  } finally {
    creatingManualDraft.value = false
  }
}

function applyDraftToEditor(draft: ActionDraftDetail) {
  selectedDraft.value = draft
  activeConfirmation.value = draft.latestConfirmation
  lastDispatchResult.value = null
  dismissReason.value = ''

  if (draft.actionType === 'DISPATCH_TASKS') {
    const payload = draft.currentPayload as TaskDispatchDraftPayload | null
    editableNote.value = payload?.note ?? ''
    editableItems.value = (payload?.items ?? []).map((item) => ({ ...item }))
    selectedItemIds.value = editableItems.value.map((item) => item.itemId)
  } else {
    editableNote.value = ''
    editableItems.value = []
    selectedItemIds.value = []
  }
}

async function openDraft(draftId: string) {
  globalError.value = null
  try {
    const detail = await fetchActionDraftDetail(draftId)
    applyDraftToEditor(detail)
    if (detail.actionType === 'DISPATCH_TASKS') {
      await syncSelectedIncidentContext(detail.targetRef)
    }
    activeTab.value = 'drafts'
  } catch (err) {
    globalError.value = extractErrorMessage(err, '读取草案详情失败')
  }
}

function toggleSelectItem(itemId: string, checked: boolean | 'indeterminate') {
  const isChecked = checked === true
  if (isChecked) {
    if (!selectedItemIds.value.includes(itemId)) {
      selectedItemIds.value = [...selectedItemIds.value, itemId]
    }
  } else {
    selectedItemIds.value = selectedItemIds.value.filter((id) => id !== itemId)
  }
}

function addDraftTaskItem() {
  const defaultAssignee = draftResponders.value[0]?.accountId ?? ''
  const nextId = `task-item-${editableItems.value.length + 1}-${Date.now().toString(36).slice(-3)}`
  editableItems.value = [
    ...editableItems.value,
    {
      itemId: nextId,
      mode: 'NEW',
      title: '',
      requirementDescription: '',
      required: true,
      assigneeId: defaultAssignee,
      acceptanceCriteria: '',
    },
  ]
  selectedItemIds.value = [...selectedItemIds.value, nextId]
}

function removeDraftTaskItem(itemId: string) {
  editableItems.value = editableItems.value.filter((item) => item.itemId !== itemId)
  selectedItemIds.value = selectedItemIds.value.filter((id) => id !== itemId)
}

async function handleSaveRevision() {
  if (!selectedDraft.value || selectedDraft.value.actionType !== 'DISPATCH_TASKS') {
    return
  }
  savingRevision.value = true
  globalError.value = null
  globalMessage.value = null
  try {
    const updated = await reviseTaskDispatchDraft(
      selectedDraft.value.draftId,
      selectedDraft.value.currentRevisionNo,
      {
        note: editableNote.value.trim() || null,
        items: editableItems.value,
      },
      editReason.value.trim() || '管理员保存修订',
    )
    applyDraftToEditor(updated)
    await loadDraftQueue()
    globalMessage.value = `已保存第 ${updated.currentRevisionNo} 版修订（旧版本已完整保留）。`
  } catch (err) {
    globalError.value = extractErrorMessage(err, '保存草案修订失败')
  } finally {
    savingRevision.value = false
  }
}

async function handleDismissDraft() {
  if (!selectedDraft.value) {
    return
  }
  if (!dismissReason.value.trim()) {
    globalError.value = '驳回草案必须填写驳回理由'
    return
  }
  dismissingDraft.value = true
  globalError.value = null
  globalMessage.value = null
  try {
    const dismissed = await dismissActionDraft(
      selectedDraft.value.draftId,
      selectedDraft.value.currentRevisionNo,
      dismissReason.value.trim(),
    )
    applyDraftToEditor(dismissed)
    await loadDraftQueue()
    globalMessage.value = '草案已驳回并记入审计留痕。'
  } catch (err) {
    globalError.value = extractErrorMessage(err, '驳回草案失败')
  } finally {
    dismissingDraft.value = false
  }
}

async function handleConfirmTaskDraft() {
  if (!selectedDraft.value || selectedDraft.value.actionType !== 'DISPATCH_TASKS') {
    return
  }
  if (selectedItemIds.value.length === 0) {
    globalError.value = '请至少勾选 1 项待派发任务后再确认'
    return
  }
  confirmingDraft.value = true
  globalError.value = null
  globalMessage.value = null
  try {
    await syncSelectedIncidentContext(selectedDraft.value.targetRef)
    const conf = await confirmTaskDispatchDraft(
      selectedDraft.value.draftId,
      selectedDraft.value.currentRevisionNo,
      selectedIncidentVersion.value,
      selectedItemIds.value,
      generateAssistantIdempotencyKey('confirm-dispatch'),
    )
    activeConfirmation.value = conf
    await openDraft(selectedDraft.value.draftId)
    await loadDraftQueue()
    globalMessage.value = `已生成人工确认凭据（${conf.confirmationId.slice(0, 8)}…），当前尚未正式派发，请点击“执行整批派发”。`
  } catch (err) {
    globalError.value = extractErrorMessage(err, '确认任务派发草案失败')
  } finally {
    confirmingDraft.value = false
  }
}

async function handleExecuteDispatch() {
  if (!selectedDraft.value || !activeConfirmation.value) {
    return
  }
  executingDispatch.value = true
  globalError.value = null
  globalMessage.value = null
  try {
    const res = await executeIncidentTaskDispatch(
      selectedDraft.value.targetRef,
      activeConfirmation.value.confirmationId,
      activeConfirmation.value.expectedTargetVersion,
      generateAssistantIdempotencyKey('exec-dispatch'),
    )
    lastDispatchResult.value = res
    await Promise.all([
      openDraft(selectedDraft.value.draftId),
      loadDraftQueue(),
      loadIncidents(),
      loadTasks(),
    ])
    globalMessage.value = `整批派发完成：已写入 ${res.tasks.length} 项正式任务（回执 ${res.receiptId.slice(0, 8)}…），事件阶段已推进至 ${res.incidentPhase}。`
  } catch (err) {
    globalError.value = extractErrorMessage(err, '执行整批任务派发失败（正式任务增量为 0）')
  } finally {
    executingDispatch.value = false
  }
}

async function handleInspectTask(taskId: string) {
  globalError.value = null
  try {
    selectedTaskDetail.value = await fetchTaskDetail(taskId)
  } catch (err) {
    globalError.value = extractErrorMessage(err, '加载任务详情失败')
  }
}

watch(
  () => authStore.selectedCampusId,
  () => {
    if (authStore.isDutyAdmin) {
      void Promise.all([loadIncidents(), loadDraftQueue(), loadTasks()])
    }
  },
)

watch(selectedIncidentId, (nextId) => {
  if (nextId) {
    void syncSelectedIncidentContext(nextId)
  }
})

onMounted(() => {
  if (authStore.isDutyAdmin) {
    void Promise.all([loadIncidents(), loadDraftQueue(), loadTasks()])
  }
})
</script>

<template>
  <div class="flex flex-col gap-6">
    <Alert v-if="!authStore.isDutyAdmin" variant="destructive">
      <AlertTriangleIcon />
      <AlertTitle>需要值班管理员权限</AlertTitle>
      <AlertDescription>
        智能体事件整理、草案审阅确认与协同任务整批派发仅对已授权校区的值班管理员开放。请先使用管理员账号登录。
      </AlertDescription>
    </Alert>

    <template v-else>
      <Alert v-if="globalError" variant="destructive">
        <XCircleIcon />
        <AlertTitle>操作未完成</AlertTitle>
        <AlertDescription>{{ globalError }}</AlertDescription>
      </Alert>

      <Alert v-if="globalMessage">
        <CheckCircle2Icon />
        <AlertTitle>状态更新</AlertTitle>
        <AlertDescription>{{ globalMessage }}</AlertDescription>
      </Alert>

      <Tabs v-model="activeTab" class="flex flex-col gap-4">
        <TabsList>
          <TabsTrigger value="orchestrate">
            <BotIcon />
            智能整理与拟稿
          </TabsTrigger>
          <TabsTrigger value="drafts">
            <ClipboardCheckIcon />
            草案审阅与确认（{{ draftQueue.length }}）
          </TabsTrigger>
          <TabsTrigger value="tasks">
            <ListChecksIcon />
            已派发协同任务（{{ tasks.length }}）
          </TabsTrigger>
        </TabsList>

        <!-- Tab 1: Agent Orchestration -->
        <TabsContent value="orchestrate" class="flex flex-col gap-4">
          <div class="grid gap-4 lg:grid-cols-2">
            <Card>
              <CardHeader>
                <CardTitle>只读智能体事件整理与草案生成</CardTitle>
                <CardDescription>
                  工具严格限定为只读查询与拟稿。仅生成草案时，正式通知与正式任务增量均为 0。
                </CardDescription>
              </CardHeader>
              <CardContent>
                <FieldGroup>
                  <Field>
                    <FieldLabel>选择授权校区事件</FieldLabel>
                    <Select v-model="selectedIncidentId">
                      <SelectTrigger>
                        <SelectValue placeholder="请选择已受理事件" />
                      </SelectTrigger>
                      <SelectContent>
                        <SelectGroup>
                          <SelectLabel>授权校区事件</SelectLabel>
                          <SelectItem
                            v-for="inc in incidents"
                            :key="inc.incidentId"
                            :value="inc.incidentId"
                          >
                            {{ inc.campusName }} · {{ inc.locationSummary || inc.incidentId.slice(0, 8) }}（{{ inc.phase }} / 风险：{{ inc.currentRisk || '待定级' }}）
                          </SelectItem>
                        </SelectGroup>
                      </SelectContent>
                    </Select>
                    <FieldDescription v-if="selectedIncident">
                      当前版本 v{{ selectedIncidentVersion }} · 已归并 {{ selectedIncident.reportCount }} 份上报 · 合格处置员 {{ campusResponders.length }} 人
                    </FieldDescription>
                  </Field>

                  <Field>
                    <FieldLabel>智能体运行模式（通知与任务草案严格分离）</FieldLabel>
                    <Select v-model="runMode">
                      <SelectTrigger>
                        <SelectValue />
                      </SelectTrigger>
                      <SelectContent>
                        <SelectGroup>
                          <SelectLabel>只读编排模式</SelectLabel>
                          <SelectItem value="INCIDENT_TRIAGE">INCIDENT_TRIAGE · 现场材料整理</SelectItem>
                          <SelectItem value="DRAFT_NOTICE">DRAFT_NOTICE · 独立拟定定向通知草案</SelectItem>
                          <SelectItem value="DRAFT_TASKS">DRAFT_TASKS · 独立拟定协同任务派发草案</SelectItem>
                        </SelectGroup>
                      </SelectContent>
                    </Select>
                  </Field>

                  <Field>
                    <FieldLabel for="assistant-instruction">管理员指令（可选）</FieldLabel>
                    <Textarea
                      id="assistant-instruction"
                      v-model="runInstruction"
                      rows="3"
                      placeholder="例如：按东校区防汛预案拟定警戒与移动抽排两项必办任务"
                    />
                  </Field>

                  <Field orientation="horizontal">
                    <FieldLabel for="assistant-stream-switch">启用 SSE 流式响应（关闭则使用 JSON 兜底）</FieldLabel>
                    <Switch id="assistant-stream-switch" v-model="useStreaming" />
                  </Field>
                </FieldGroup>
              </CardContent>
              <CardFooter class="flex flex-wrap gap-2">
                <Button :disabled="runningAgent || loadingIncidents" @click="handleRunAgent(null)">
                  <Spinner v-if="runningAgent" data-icon="inline-start" />
                  <BotIcon v-else data-icon="inline-start" />
                  {{ runningAgent ? '运行中...' : '启动智能体运行' }}
                </Button>
                <Button
                  variant="outline"
                  :disabled="creatingManualDraft || !selectedIncidentId"
                  @click="handleManualFallbackDraft"
                >
                  <Spinner v-if="creatingManualDraft" data-icon="inline-start" />
                  <PlusIcon v-else data-icon="inline-start" />
                  使用已核实材料手工拟定任务草案
                </Button>
              </CardFooter>
            </Card>

            <Card>
              <CardHeader>
                <div class="flex items-center justify-between gap-2">
                  <div>
                    <CardTitle>运行输出、工具步骤与核实材料</CardTitle>
                    <CardDescription>
                      记录每次只读工具调用、失败步骤与已核实材料，支持超时重试或人工接管。
                    </CardDescription>
                  </div>
                  <Badge v-if="currentRun" :variant="resolveStatusVariant(currentRun.status)">
                    {{ currentRun.status }}
                  </Badge>
                </div>
              </CardHeader>
              <CardContent class="flex flex-col gap-4">
                <div
                  v-if="runningAgent && streamingPreview"
                  class="rounded-lg border bg-muted/40 p-3 text-sm whitespace-pre-wrap"
                >
                  {{ streamingPreview }}
                </div>

                <template v-else-if="currentRun">
                  <Alert v-if="currentRun.status === 'FAILED'" variant="destructive">
                    <FileWarningIcon />
                    <AlertTitle>步骤 {{ currentRun.failureStep }} 失败（{{ currentRun.errorCode }}）</AlertTitle>
                    <AlertDescription>
                      {{ currentRun.errorMessage }}
                    </AlertDescription>
                  </Alert>

                  <div class="rounded-lg border bg-muted/40 p-3 text-sm whitespace-pre-wrap">
                    {{ currentRun.summaryText }}
                  </div>

                  <div v-if="currentRun.verifiedMaterials.length > 0" class="flex flex-col gap-2">
                    <span class="text-xs font-medium text-muted-foreground">
                      已核实材料（工具失败时可直接用于手工拟稿）
                    </span>
                    <div
                      v-for="mat in currentRun.verifiedMaterials"
                      :key="`${mat.kind}-${mat.refId}`"
                      class="rounded-md border p-2.5 text-xs"
                    >
                      <div class="font-medium">{{ mat.title }}</div>
                      <div class="text-muted-foreground">{{ mat.excerpt }}</div>
                    </div>
                  </div>

                  <div v-if="currentRun.toolCalls.length > 0" class="flex flex-col gap-2">
                    <span class="text-xs font-medium text-muted-foreground">只读工具调用审计日志</span>
                    <Table>
                      <TableHeader>
                        <TableRow>
                          <TableHead>#</TableHead>
                          <TableHead>工具名</TableHead>
                          <TableHead>结果</TableHead>
                        </TableRow>
                      </TableHeader>
                      <TableBody>
                        <TableRow v-for="tc in currentRun.toolCalls" :key="tc.sequence">
                          <TableCell>{{ tc.sequence }}</TableCell>
                          <TableCell class="font-mono text-xs">{{ tc.toolName }}</TableCell>
                          <TableCell>
                            <Badge :variant="tc.outcome === 'SUCCEEDED' ? 'secondary' : 'destructive'">
                              {{ tc.outcome }}
                            </Badge>
                          </TableCell>
                        </TableRow>
                      </TableBody>
                    </Table>
                  </div>
                </template>

                <Empty v-else>
                  <EmptyHeader>
                    <EmptyTitle>尚未启动智能体运行</EmptyTitle>
                    <EmptyDescription>
                      选择已受理事件与运行模式后启动，系统将按当前管理员授权范围调用只读工具并输出可审计的独立草案。
                    </EmptyDescription>
                  </EmptyHeader>
                </Empty>
              </CardContent>
              <CardFooter v-if="currentRun" class="flex flex-wrap gap-2">
                <Button
                  v-if="currentRun.status === 'FAILED'"
                  variant="outline"
                  size="sm"
                  :disabled="runningAgent"
                  @click="handleRunAgent(currentRun.runId)"
                >
                  <RefreshCwIcon data-icon="inline-start" />
                  携带 parentRunId 重试
                </Button>
                <Button
                  v-for="draftId in currentRun.generatedDraftIds"
                  :key="draftId"
                  size="sm"
                  @click="openDraft(draftId)"
                >
                  <ClipboardCheckIcon data-icon="inline-start" />
                  前往审阅生成草案
                </Button>
              </CardFooter>
            </Card>
          </div>
        </TabsContent>

        <!-- Tab 2: Draft Queue, Review, Confirmation & Batch Dispatch -->
        <TabsContent value="drafts" class="flex flex-col gap-4">
          <div class="grid gap-4 lg:grid-cols-5">
            <Card class="lg:col-span-2">
              <CardHeader>
                <div class="flex items-center justify-between gap-2">
                  <div>
                    <CardTitle>待办行动草案队列</CardTitle>
                    <CardDescription>仅展示授权校区内的通知、定级与任务派发草案</CardDescription>
                  </div>
                  <Button variant="outline" size="sm" :disabled="loadingDrafts" @click="loadDraftQueue">
                    <RefreshCwIcon data-icon="inline-start" />
                    刷新
                  </Button>
                </div>
              </CardHeader>
              <CardContent class="flex flex-col gap-2">
                <Empty v-if="draftQueue.length === 0">
                  <EmptyHeader>
                    <EmptyTitle>暂无行动草案</EmptyTitle>
                    <EmptyDescription>可通过智能体拟稿或手工创建生成待审草案。</EmptyDescription>
                  </EmptyHeader>
                </Empty>

                <button
                  v-for="item in draftQueue"
                  :key="item.draftId"
                  type="button"
                  class="flex flex-col gap-1.5 rounded-lg border p-3 text-left transition-colors hover:bg-accent"
                  :class="selectedDraft?.draftId === item.draftId ? 'border-primary bg-accent/60' : ''"
                  @click="openDraft(item.draftId)"
                >
                  <div class="flex items-center justify-between gap-2">
                    <span class="truncate text-sm font-medium">{{ item.titleSummary }}</span>
                    <Badge :variant="resolveStatusVariant(item.status)">{{ item.status }}</Badge>
                  </div>
                  <div class="flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground">
                    <Badge variant="outline">{{ resolveActionTypeLabel(item.actionType) }}</Badge>
                    <Badge variant="secondary">{{ item.origin }}</Badge>
                    <span>rev {{ item.currentRevisionNo }}</span>
                    <Badge v-if="item.hasInvalidCriticalCitations" variant="destructive">
                      关键条款失效
                    </Badge>
                  </div>
                </button>
              </CardContent>
            </Card>

            <Card class="lg:col-span-3">
              <CardHeader>
                <div class="flex items-center justify-between gap-2">
                  <div>
                    <CardTitle>草案审阅、勾选确认与正式执行</CardTitle>
                    <CardDescription>
                      管理员可修订任务项、改选本校区合格负责人、勾选待派发项、驳回或确认后整批派发。
                    </CardDescription>
                  </div>
                  <Badge v-if="selectedDraft" :variant="resolveStatusVariant(selectedDraft.status)">
                    {{ selectedDraft.status }} · rev {{ selectedDraft.currentRevisionNo }}
                  </Badge>
                </div>
              </CardHeader>
              <CardContent class="flex flex-col gap-4">
                <Empty v-if="!selectedDraft">
                  <EmptyHeader>
                    <EmptyTitle>请从左侧队列选择一份草案</EmptyTitle>
                    <EmptyDescription>选择后可核对关键条款引用、负责人资格并完成人工确认。</EmptyDescription>
                  </EmptyHeader>
                </Empty>

                <template v-else>
                  <Alert v-if="selectedDraft.hasInvalidCriticalCitations" variant="destructive">
                    <AlertTriangleIcon />
                    <AlertTitle>关键条款已失效或发生实质变更</AlertTitle>
                    <AlertDescription>
                      旧确认凭据已被后端拒绝。请重新检索现行有效预案条款、保存新修订后再重新确认。
                    </AlertDescription>
                  </Alert>

                  <Alert
                    v-if="selectedDraft.actionType === 'DISPATCH_TASKS' && !selectedIncidentRisk"
                    variant="destructive"
                  >
                    <AlertTriangleIcon />
                    <AlertTitle>事件尚未完成人工风险定级</AlertTitle>
                    <AlertDescription>
                      按状态机守卫要求，未定级事件不可确认或派发正式任务，请先前往“事件受理与定级”完成人工定级。
                    </AlertDescription>
                  </Alert>

                  <div v-if="selectedDraft.citations.length > 0" class="flex flex-col gap-2">
                    <span class="text-xs font-medium text-muted-foreground">
                      草案条款依据（关键条款变更将自动拦截未执行凭据）
                    </span>
                    <div
                      v-for="cit in selectedDraft.citations"
                      :key="cit.citationId"
                      class="flex flex-col gap-1 rounded-md border p-2.5 text-xs"
                    >
                      <div class="flex items-center justify-between gap-2">
                        <span class="font-medium">
                          《{{ cit.sourceTitle }}》v{{ cit.edition }} · {{ cit.locator }}
                        </span>
                        <Badge :variant="cit.validNow ? 'secondary' : 'destructive'">
                          {{ cit.validNow ? '现行有效' : cit.invalidReason || '已失效' }}
                        </Badge>
                      </div>
                      <span class="text-muted-foreground">{{ cit.supportedStatement }}</span>
                    </div>
                  </div>

                  <template v-if="selectedDraft.actionType === 'PUBLISH_NOTICE'">
                    <Alert>
                      <AlertTitle>独立通知草案已分离保存</AlertTitle>
                      <AlertDescription>
                        通知发布草案与任务派发草案独立确认执行。请前往“预警与通知”页面核对收件人名单并发布。
                      </AlertDescription>
                    </Alert>
                    <div class="flex gap-2">
                      <Button as-child variant="outline" size="sm">
                        <RouterLink to="/notices">前往“预警与通知”审阅发布</RouterLink>
                      </Button>
                    </div>
                  </template>

                  <template v-else-if="selectedDraft.actionType === 'DISPATCH_TASKS'">
                    <FieldGroup>
                      <Field>
                        <FieldLabel for="dispatch-note">派发批次说明</FieldLabel>
                        <Input id="dispatch-note" v-model="editableNote" placeholder="本次协同派发说明" />
                      </Field>
                    </FieldGroup>

                    <div class="flex items-center justify-between">
                      <span class="text-sm font-medium">
                        任务清单（已勾选 {{ selectedItemIds.length }} / {{ editableItems.length }} 项）
                      </span>
                      <Button
                        variant="outline"
                        size="sm"
                        :disabled="selectedDraft.status === 'EXECUTED' || selectedDraft.status === 'DISMISSED'"
                        @click="addDraftTaskItem"
                      >
                        <PlusIcon data-icon="inline-start" />
                        新增任务项
                      </Button>
                    </div>

                    <div class="flex flex-col gap-3">
                      <div
                        v-for="item in editableItems"
                        :key="item.itemId"
                        class="flex flex-col gap-3 rounded-lg border p-3"
                      >
                        <div class="flex items-center justify-between gap-2">
                          <label class="flex items-center gap-2 text-xs font-medium">
                            <Checkbox
                              :model-value="selectedItemIds.includes(item.itemId)"
                              @update:model-value="(val) => toggleSelectItem(item.itemId, val)"
                            />
                            <span class="font-mono">{{ item.itemId }}</span>
                            <Badge :variant="item.required ? 'default' : 'outline'">
                              {{ item.required ? '必办' : '可选' }}
                            </Badge>
                          </label>
                          <Button
                            variant="ghost"
                            size="sm"
                            :disabled="editableItems.length <= 1 || selectedDraft.status === 'EXECUTED'"
                            @click="removeDraftTaskItem(item.itemId)"
                          >
                            <Trash2Icon data-icon="inline-start" />
                            移除
                          </Button>
                        </div>

                        <FieldGroup>
                          <Field>
                            <FieldLabel>任务标题</FieldLabel>
                            <Input v-model="item.title" placeholder="例如：东门通道警戒线布设" />
                          </Field>
                          <Field>
                            <FieldLabel>必办/事项要求描述</FieldLabel>
                            <Input v-model="item.requirementDescription" placeholder="对应事件处置要求" />
                          </Field>
                          <Field>
                            <FieldLabel>负责人（仅本校区合格处置员）</FieldLabel>
                            <Select v-model="item.assigneeId">
                              <SelectTrigger>
                                <SelectValue placeholder="请选择本校区处置员" />
                              </SelectTrigger>
                              <SelectContent>
                                <SelectGroup>
                                  <SelectLabel>本校区合格处置人员</SelectLabel>
                                  <SelectItem
                                    v-for="resp in draftResponders"
                                    :key="resp.accountId"
                                    :value="resp.accountId"
                                  >
                                    {{ resp.displayName }}（{{ resp.login }}）
                                  </SelectItem>
                                </SelectGroup>
                              </SelectContent>
                            </Select>
                          </Field>
                          <Field>
                            <FieldLabel>完成与验收要求</FieldLabel>
                            <Textarea v-model="item.acceptanceCriteria" rows="2" />
                          </Field>
                        </FieldGroup>
                      </div>
                    </div>

                    <FieldGroup>
                      <Field>
                        <FieldLabel for="draft-edit-reason">修订说明</FieldLabel>
                        <Input id="draft-edit-reason" v-model="editReason" />
                      </Field>
                    </FieldGroup>

                    <div class="flex flex-wrap gap-2">
                      <Button
                        variant="outline"
                        :disabled="
                          savingRevision ||
                          selectedDraft.status === 'EXECUTED' ||
                          selectedDraft.status === 'DISMISSED'
                        "
                        @click="handleSaveRevision"
                      >
                        <Spinner v-if="savingRevision" data-icon="inline-start" />
                        保存新修订
                      </Button>

                      <Button
                        variant="secondary"
                        :disabled="
                          confirmingDraft ||
                          selectedDraft.status === 'EXECUTED' ||
                          selectedDraft.status === 'DISMISSED'
                        "
                        @click="handleConfirmTaskDraft"
                      >
                        <Spinner v-if="confirmingDraft" data-icon="inline-start" />
                        <ClipboardCheckIcon v-else data-icon="inline-start" />
                        人工确认已勾选任务（{{ selectedItemIds.length }} 项）
                      </Button>

                      <Button
                        :disabled="
                          executingDispatch ||
                          !activeConfirmation ||
                          activeConfirmation.status !== 'PENDING'
                        "
                        @click="handleExecuteDispatch"
                      >
                        <Spinner v-if="executingDispatch" data-icon="inline-start" />
                        <SendIcon v-else data-icon="inline-start" />
                        执行整批正式派发
                      </Button>
                    </div>

                    <div
                      v-if="activeConfirmation"
                      class="flex flex-col gap-1.5 rounded-lg border bg-muted/40 p-3 text-xs"
                    >
                      <div class="flex items-center justify-between gap-2">
                        <span class="font-medium">
                          当前确认凭据：<span class="font-mono">{{ activeConfirmation.confirmationId }}</span>
                        </span>
                        <Badge :variant="resolveStatusVariant(activeConfirmation.status)">
                          {{ activeConfirmation.status }}
                        </Badge>
                      </div>
                      <div v-if="activeConfirmation.staleReasons.length > 0" class="text-destructive">
                        失效原因：{{ activeConfirmation.staleReasons.join('、') }}
                      </div>
                      <div v-if="activeConfirmation.receipt" class="text-muted-foreground">
                        已提交回执：<span class="font-mono">{{ activeConfirmation.receipt.receiptId }}</span>
                      </div>
                    </div>

                    <Alert v-if="lastDispatchResult">
                      <CheckCircle2Icon />
                      <AlertTitle>整批派发回执 {{ lastDispatchResult.receiptId }}</AlertTitle>
                      <AlertDescription>
                        已正式创建 {{ lastDispatchResult.tasks.length }} 项任务，事件当前阶段为 {{ lastDispatchResult.incidentPhase }}（v{{ lastDispatchResult.incidentVersion }}）。
                      </AlertDescription>
                    </Alert>
                  </template>

                  <Separator />

                  <div
                    v-if="selectedDraft.status === 'DRAFT' || selectedDraft.status === 'CONFIRMED'"
                    class="flex flex-col gap-2"
                  >
                    <FieldGroup>
                      <Field>
                        <FieldLabel for="draft-dismiss-reason">驳回草案（留痕审计）</FieldLabel>
                        <Input
                          id="draft-dismiss-reason"
                          v-model="dismissReason"
                          placeholder="说明为何驳回本草案，例如：经核实无需派发任务"
                        />
                      </Field>
                    </FieldGroup>
                    <div>
                      <Button
                        variant="destructive"
                        size="sm"
                        :disabled="dismissingDraft"
                        @click="handleDismissDraft"
                      >
                        <Spinner v-if="dismissingDraft" data-icon="inline-start" />
                        <XCircleIcon v-else data-icon="inline-start" />
                        驳回此草案
                      </Button>
                    </div>
                  </div>
                </template>
              </CardContent>
            </Card>
          </div>
        </TabsContent>

        <!-- Tab 3: Dispatched Formal Tasks -->
        <TabsContent value="tasks" class="flex flex-col gap-4">
          <Card>
            <CardHeader>
              <div class="flex items-center justify-between gap-2">
                <div>
                  <CardTitle>已派发协同任务列表</CardTitle>
                  <CardDescription>
                    仅包含经管理员确认并整批提交成功的正式任务，支持回查派发当时的历史条款依据。
                  </CardDescription>
                </div>
                <Button variant="outline" size="sm" :disabled="loadingTasks" @click="loadTasks">
                  <RefreshCwIcon data-icon="inline-start" />
                  刷新任务
                </Button>
              </div>
            </CardHeader>
            <CardContent class="flex flex-col gap-4">
              <Empty v-if="tasks.length === 0">
                <EmptyHeader>
                  <EmptyTitle>当前暂无已派发协同任务</EmptyTitle>
                  <EmptyDescription>确认并执行任务派发草案后，正式任务将显示在此处并同步至对应处置人员移动端。</EmptyDescription>
                </EmptyHeader>
              </Empty>

              <Table v-else>
                <TableHeader>
                  <TableRow>
                    <TableHead>任务标题</TableHead>
                    <TableHead>校区与事件</TableHead>
                    <TableHead>当前负责人</TableHead>
                    <TableHead>性质</TableHead>
                    <TableHead>状态</TableHead>
                    <TableHead>操作</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  <TableRow v-for="task in tasks" :key="task.taskId">
                    <TableCell class="font-medium">{{ task.title }}</TableCell>
                    <TableCell class="text-xs text-muted-foreground">
                      {{ task.campusName }} · {{ task.incidentLocationSummary || task.incidentId.slice(0, 8) }}
                    </TableCell>
                    <TableCell>{{ task.currentAssigneeName }}</TableCell>
                    <TableCell>
                      <Badge :variant="task.required ? 'default' : 'outline'">
                        {{ task.required ? '必办' : '可选' }}
                      </Badge>
                    </TableCell>
                    <TableCell>
                      <Badge :variant="resolveStatusVariant(task.status)">{{ task.status }}</Badge>
                    </TableCell>
                    <TableCell>
                      <Button variant="outline" size="sm" @click="handleInspectTask(task.taskId)">
                        查看依据与详情
                      </Button>
                    </TableCell>
                  </TableRow>
                </TableBody>
              </Table>

              <Card v-if="selectedTaskDetail">
                <CardHeader>
                  <CardTitle>{{ selectedTaskDetail.title }}</CardTitle>
                  <CardDescription>
                    负责人：{{ selectedTaskDetail.currentAssigneeName }}（{{ selectedTaskDetail.currentAssigneeLogin }}）· 派发人：{{ selectedTaskDetail.dispatchedByName }}
                  </CardDescription>
                </CardHeader>
                <CardContent class="flex flex-col gap-3 text-sm">
                  <div>
                    <span class="font-medium">事项要求：</span>{{ selectedTaskDetail.requirementDescription }}
                  </div>
                  <div>
                    <span class="font-medium">完成与验收标准：</span>{{ selectedTaskDetail.acceptanceCriteria }}
                  </div>
                  <div class="text-xs text-muted-foreground">
                    确认凭据：<span class="font-mono">{{ selectedTaskDetail.dispatchConfirmationId }}</span> · 派发时间（UTC）：{{ selectedTaskDetail.dispatchedAt }}
                  </div>

                  <div v-if="selectedTaskDetail.basisCitations.length > 0" class="flex flex-col gap-2">
                    <span class="text-xs font-medium text-muted-foreground">
                      历史执行依据（即使后续条款换版或撤回，仍可定位当时版本）
                    </span>
                    <div
                      v-for="cit in selectedTaskDetail.basisCitations"
                      :key="cit.clauseVersionId"
                      class="rounded-md border p-2.5 text-xs"
                    >
                      <div class="font-medium">
                        《{{ cit.sourceTitle }}》v{{ cit.edition }} · {{ cit.locator }}（实质修订 v{{ cit.recordedMaterialRevision }}）
                      </div>
                      <div class="text-muted-foreground">{{ cit.supportedStatement }}</div>
                    </div>
                  </div>
                </CardContent>
              </Card>
            </CardContent>
          </Card>
        </TabsContent>
      </Tabs>
    </template>
  </div>
</template>
