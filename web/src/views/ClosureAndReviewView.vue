<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import {
  AlertTriangleIcon,
  CheckCircle2Icon,
  ClipboardCheckIcon,
  ClockIcon,
  DownloadIcon,
  FileCheck2Icon,
  HistoryIcon,
  RefreshCwIcon,
  RepeatIcon,
  ShieldAlertIcon,
  UploadIcon,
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
  createTaskDispatchDraft,
  executeIncidentTaskDispatch,
  fetchCampusResponders,
  fetchTaskDetail,
  type ActionDraftConfirmation,
  type CampusResponder,
  type TaskDetailResponse,
} from '@/api/assistant'
import {
  confirmActionDraft,
  createCloseIncidentDraft,
  createTaskCancellationDraft,
  executeIncidentClosure,
  executeTaskCancellation,
  fetchIncidentTimeline,
  generateClosureIdempotencyKey,
  reviewTask,
  uploadVerificationEvidence,
  type ClosureEvidenceRef,
  type ClosureMode,
  type IncidentTimelineEntry,
  type TaskCancellationMode,
  type UploadedEvidenceFile,
} from '@/api/closure'
import {
  downloadAttachmentBlob,
  fetchIncidentDetail,
  fetchIncidents,
  type IncidentDetailResponse,
  type IncidentSummary,
} from '@/api/incidents'
import { ALL_CAMPUSES_SCOPE, useAuthStore } from '@/stores/auth'

const authStore = useAuthStore()

const activeTab = ref('tasks')
const globalError = ref<string | null>(null)
const globalMessage = ref<string | null>(null)

// Incidents & detail
const incidents = ref<IncidentSummary[]>([])
const loadingIncidents = ref(false)
const selectedIncidentId = ref('')
const incidentDetail = ref<IncidentDetailResponse | null>(null)
const loadingDetail = ref(false)
const campusResponders = ref<CampusResponder[]>([])

// Selected task detail
const selectedTaskId = ref('')
const selectedTask = ref<TaskDetailResponse | null>(null)
const loadingTask = ref(false)

// Task review state
const reviewReason = ref('')
const submittingReview = ref(false)

// Reassign / Replace state
const dispatchAdjustMode = ref<'REASSIGN' | 'REPLACE'>('REASSIGN')
const adjustAssigneeId = ref('')
const adjustTitle = ref('')
const adjustCriteria = ref('')
const adjustReason = ref('')
const adjustConfirmation = ref<ActionDraftConfirmation | null>(null)
const confirmingAdjust = ref(false)
const executingAdjust = ref(false)

// Task cancellation / cancel-and-waive state
const cancelMode = ref<TaskCancellationMode>('CANCEL_TASK')
const cancelReason = ref('')
const cancelWaiverReason = ref('')
const cancelConfirmation = ref<ActionDraftConfirmation | null>(null)
const confirmingCancel = ref(false)
const executingCancel = ref(false)

// Incident closure state
const closureMode = ref<ClosureMode>('NORMAL')
const closureConclusion = ref('')
const closureNoTaskReason = ref('')
const evidenceTitle = ref('')
const evidenceSummary = ref('')
const evidenceRefs = ref<ClosureEvidenceRef[]>([])
const uploadedEvidence = ref<UploadedEvidenceFile[]>([])
const uploadingEvidence = ref(false)
const closureConfirmation = ref<ActionDraftConfirmation | null>(null)
const confirmingClosure = ref(false)
const executingClosure = ref(false)

// Timeline state
const timelineEntries = ref<IncidentTimelineEntry[]>([])
const timelineTotal = ref(0)
const loadingTimeline = ref(false)

const activeCampusFilter = computed(() => {
  if (!authStore.selectedCampusId || authStore.selectedCampusId === ALL_CAMPUSES_SCOPE) {
    return undefined
  }
  return authStore.selectedCampusId
})

const latestUnreviewedFinalFeedback = computed(() => {
  const fbs = selectedTask.value?.feedbacks ?? []
  const assignmentVersion = selectedTask.value?.assignmentVersion ?? 1
  for (let i = fbs.length - 1; i >= 0; i--) {
    const fb = fbs[i]!
    if (fb.kind === 'FINAL_RESULT' && fb.assignmentVersion === assignmentVersion && !fb.review) {
      return fb
    }
  }
  return null
})

const isTaskMutable = computed(() => {
  const status = selectedTask.value?.status
  return (
    incidentDetail.value?.phase !== 'CLOSED' &&
    (status === 'ASSIGNED' || status === 'IN_PROGRESS' || status === 'SUBMITTED')
  )
})

function extractErrorMessage(err: unknown, fallback: string): string {
  if (err && typeof err === 'object' && 'message' in err && typeof err.message === 'string') {
    return err.message
  }
  return fallback
}

function resolveBadgeVariant(status: string): 'default' | 'secondary' | 'destructive' | 'outline' {
  switch (status) {
    case 'ACCEPTED':
    case 'CLOSED':
    case 'ACCEPT':
      return 'default'
    case 'CANCELLED':
    case 'REJECT':
    case 'HIGH':
      return 'destructive'
    case 'IN_PROGRESS':
    case 'SUBMITTED':
    case 'MEDIUM':
      return 'secondary'
    default:
      return 'outline'
  }
}

function resolveTaskStatusLabel(status: string): string {
  switch (status) {
    case 'ASSIGNED':
      return '已派发'
    case 'IN_PROGRESS':
      return '执行中'
    case 'SUBMITTED':
      return '待验收'
    case 'ACCEPTED':
      return '验收通过'
    case 'CANCELLED':
      return '已撤销'
    default:
      return status
  }
}

function resolvePhaseLabel(phase: string): string {
  switch (phase) {
    case 'ACCEPTED':
      return '已受理'
    case 'IN_PROGRESS':
      return '处置中'
    case 'CLOSED':
      return '已结案'
    default:
      return phase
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
    if (
      !selectedIncidentId.value ||
      !res.items.some((inc) => inc.incidentId === selectedIncidentId.value)
    ) {
      selectedIncidentId.value = res.items[0]?.incidentId ?? ''
    }
    if (selectedIncidentId.value) {
      await loadIncidentContext(selectedIncidentId.value)
    } else {
      incidentDetail.value = null
      selectedTask.value = null
      timelineEntries.value = []
    }
  } catch (err) {
    globalError.value = extractErrorMessage(err, '加载事件列表失败')
  } finally {
    loadingIncidents.value = false
  }
}

async function loadIncidentContext(incidentId: string) {
  if (!incidentId) {
    return
  }
  loadingDetail.value = true
  globalError.value = null
  adjustConfirmation.value = null
  cancelConfirmation.value = null
  closureConfirmation.value = null
  try {
    const detail = await fetchIncidentDetail(incidentId)
    incidentDetail.value = detail

    if (detail.closureReadiness?.canCloseZeroTask && !detail.closureReadiness.canCloseNormal) {
      closureMode.value = 'ZERO_TASK'
    } else {
      closureMode.value = 'NORMAL'
    }

    const [respDir, tl] = await Promise.all([
      fetchCampusResponders(detail.campusId),
      fetchIncidentTimeline(incidentId, { page: 1, size: 100 }),
    ])
    campusResponders.value = respDir.items
    timelineEntries.value = tl.items
    timelineTotal.value = tl.total

    const tasks = detail.tasks ?? []
    if (selectedTaskId.value && tasks.some((t) => t.taskId === selectedTaskId.value)) {
      await openTask(selectedTaskId.value)
    } else if (tasks.length > 0) {
      await openTask(tasks[0]!.taskId)
    } else {
      selectedTaskId.value = ''
      selectedTask.value = null
    }
  } catch (err) {
    globalError.value = extractErrorMessage(err, '加载事件详情与时间线失败')
  } finally {
    loadingDetail.value = false
  }
}

async function openTask(taskId: string) {
  if (!taskId) {
    return
  }
  selectedTaskId.value = taskId
  loadingTask.value = true
  adjustConfirmation.value = null
  cancelConfirmation.value = null
  try {
    const detail = await fetchTaskDetail(taskId)
    selectedTask.value = detail
    adjustAssigneeId.value = detail.currentAssigneeId
    adjustTitle.value = detail.title
    adjustCriteria.value = detail.acceptanceCriteria
    adjustReason.value = ''
    cancelMode.value = detail.required && !detail.requirementWaived ? 'CANCEL_AND_WAIVE' : 'CANCEL_TASK'
    cancelReason.value = ''
    cancelWaiverReason.value = ''
    reviewReason.value = ''
  } catch (err) {
    globalError.value = extractErrorMessage(err, '加载协同任务详情失败')
  } finally {
    loadingTask.value = false
  }
}

async function handleReviewTask(result: 'ACCEPT' | 'REJECT') {
  if (!selectedTask.value || !latestUnreviewedFinalFeedback.value) {
    return
  }
  if (result === 'REJECT' && !reviewReason.value.trim()) {
    globalError.value = '退回补充（REJECT）必须填写退回原因'
    return
  }
  submittingReview.value = true
  globalError.value = null
  globalMessage.value = null
  try {
    const res = await reviewTask(
      selectedTask.value.taskId,
      {
        feedbackId: latestUnreviewedFinalFeedback.value.feedbackId,
        result,
        reason: reviewReason.value.trim() || undefined,
        expectedTaskVersion: selectedTask.value.version,
      },
      generateClosureIdempotencyKey('web-review'),
    )
    globalMessage.value =
      result === 'ACCEPT'
        ? `任务「${res.task.title}」已验收通过（事件仍需管理员人工审核结案）。`
        : `已将任务「${res.task.title}」退回处置人员补充。`
    await loadIncidentContext(selectedIncidentId.value)
  } catch (err) {
    globalError.value = extractErrorMessage(err, '提交任务验收决定失败')
  } finally {
    submittingReview.value = false
  }
}

async function handleConfirmTaskAdjust() {
  if (!incidentDetail.value || !selectedTask.value) {
    return
  }
  if (!adjustAssigneeId.value || !adjustReason.value.trim()) {
    globalError.value = '请选择新负责人并填写改派/接替理由'
    return
  }
  confirmingAdjust.value = true
  globalError.value = null
  globalMessage.value = null
  try {
    const itemId = `${dispatchAdjustMode.value.toLowerCase()}-${Date.now()}`
    const draft = await createTaskDispatchDraft(
      incidentDetail.value.incidentId,
      {
        note: `管理员${dispatchAdjustMode.value === 'REASSIGN' ? '改派任务' : '撤销并派发接替任务'}`,
        items: [
          {
            itemId,
            mode: dispatchAdjustMode.value,
            targetTaskId: selectedTask.value.taskId,
            expectedTaskVersion: selectedTask.value.version,
            reason: adjustReason.value.trim(),
            title: adjustTitle.value.trim() || selectedTask.value.title,
            requirementDescription: selectedTask.value.requirementDescription,
            required: selectedTask.value.required,
            assigneeId: adjustAssigneeId.value,
            acceptanceCriteria: adjustCriteria.value.trim() || selectedTask.value.acceptanceCriteria,
          },
        ],
      },
      adjustReason.value.trim(),
      undefined,
      generateClosureIdempotencyKey('web-adj-draft'),
    )
    const conf = await confirmActionDraft(
      draft.draftId,
      draft.currentRevisionNo,
      incidentDetail.value.version,
      [itemId],
      generateClosureIdempotencyKey('web-adj-conf'),
    )
    adjustConfirmation.value = conf
    globalMessage.value = `已生成${dispatchAdjustMode.value === 'REASSIGN' ? '改派' : '接替'}人工确认凭据（${conf.confirmationId.slice(0, 8)}...），请核对后点击“执行确认调度”。`
  } catch (err) {
    globalError.value = extractErrorMessage(err, '生成改派/接替确认凭据失败')
  } finally {
    confirmingAdjust.value = false
  }
}

async function handleExecuteTaskAdjust() {
  if (!incidentDetail.value || !adjustConfirmation.value) {
    return
  }
  executingAdjust.value = true
  globalError.value = null
  globalMessage.value = null
  try {
    const res = await executeIncidentTaskDispatch(
      incidentDetail.value.incidentId,
      adjustConfirmation.value.confirmationId,
      incidentDetail.value.version,
      generateClosureIdempotencyKey('web-adj-exec'),
    )
    adjustConfirmation.value = null
    globalMessage.value = `已完成${dispatchAdjustMode.value === 'REASSIGN' ? '同任务改派' : '撤销并派发接替任务'}（回执 ${res.receiptId.slice(0, 8)}...）。`
    if (res.tasks.length > 0) {
      selectedTaskId.value = res.tasks[0]!.taskId
    }
    await loadIncidentContext(selectedIncidentId.value)
  } catch (err) {
    globalError.value = extractErrorMessage(err, '执行改派/接替失败')
  } finally {
    executingAdjust.value = false
  }
}

async function handleConfirmTaskCancellation() {
  if (!incidentDetail.value || !selectedTask.value) {
    return
  }
  if (!cancelReason.value.trim()) {
    globalError.value = '请填写任务撤销理由'
    return
  }
  if (cancelMode.value === 'CANCEL_AND_WAIVE' && !cancelWaiverReason.value.trim()) {
    globalError.value = '必办事项撤销并豁免（CANCEL_AND_WAIVE）必须填写豁免理由'
    return
  }
  confirmingCancel.value = true
  globalError.value = null
  globalMessage.value = null
  try {
    const draft = await createTaskCancellationDraft(
      cancelMode.value,
      selectedTask.value.taskId,
      {
        incidentId: incidentDetail.value.incidentId,
        expectedIncidentVersion: incidentDetail.value.version,
        reason: cancelReason.value.trim(),
        waiverReason:
          cancelMode.value === 'CANCEL_AND_WAIVE' ? cancelWaiverReason.value.trim() : null,
      },
      cancelReason.value.trim(),
      generateClosureIdempotencyKey('web-can-draft'),
    )
    const conf = await confirmActionDraft(
      draft.draftId,
      draft.currentRevisionNo,
      selectedTask.value.version,
      [],
      generateClosureIdempotencyKey('web-can-conf'),
    )
    cancelConfirmation.value = conf
    globalMessage.value = `已生成 ${cancelMode.value} 确认凭据（${conf.confirmationId.slice(0, 8)}...），请复核后执行撤销。`
  } catch (err) {
    globalError.value = extractErrorMessage(err, '生成撤销确认凭据失败')
  } finally {
    confirmingCancel.value = false
  }
}

async function handleExecuteTaskCancellation() {
  if (!incidentDetail.value || !selectedTask.value || !cancelConfirmation.value) {
    return
  }
  executingCancel.value = true
  globalError.value = null
  globalMessage.value = null
  try {
    const res = await executeTaskCancellation(
      selectedTask.value.taskId,
      {
        mode: cancelMode.value,
        confirmationId: cancelConfirmation.value.confirmationId,
        expectedIncidentVersion: incidentDetail.value.version,
        expectedTaskVersion: selectedTask.value.version,
        waiverReason:
          cancelMode.value === 'CANCEL_AND_WAIVE' ? cancelWaiverReason.value.trim() : null,
      },
      generateClosureIdempotencyKey('web-can-exec'),
    )
    cancelConfirmation.value = null
    globalMessage.value =
      res.mode === 'CANCEL_AND_WAIVE'
        ? `已完成必办任务撤销并豁免（同一凭据写入任务与必办事项，唯一回执 ${res.receiptId.slice(0, 8)}...）。`
        : `已完成可选任务撤销（回执 ${res.receiptId.slice(0, 8)}...）。`
    await loadIncidentContext(selectedIncidentId.value)
  } catch (err) {
    globalError.value = extractErrorMessage(err, '执行任务撤销失败')
  } finally {
    executingCancel.value = false
  }
}

function handleAddEvidenceRef() {
  if (!evidenceTitle.value.trim() || !evidenceSummary.value.trim()) {
    globalError.value = '请填写核实材料标题与摘要'
    return
  }
  evidenceRefs.value.push({
    title: evidenceTitle.value.trim(),
    summary: evidenceSummary.value.trim(),
    refType: 'FIELD_VERIFICATION',
  })
  evidenceTitle.value = ''
  evidenceSummary.value = ''
}

function handleRemoveEvidenceRef(index: number) {
  evidenceRefs.value.splice(index, 1)
}

async function handleEvidenceFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) {
    return
  }
  uploadingEvidence.value = true
  globalError.value = null
  try {
    const uploaded = await uploadVerificationEvidence(
      file,
      generateClosureIdempotencyKey('web-evidence'),
    )
    uploadedEvidence.value.push(uploaded)
    globalMessage.value = `已上传核实证据附件：${uploaded.originalFilename}`
  } catch (err) {
    globalError.value = extractErrorMessage(err, '上传核实证据附件失败')
  } finally {
    uploadingEvidence.value = false
    input.value = ''
  }
}

async function handleConfirmClosure() {
  if (!incidentDetail.value) {
    return
  }
  if (!closureConclusion.value.trim()) {
    globalError.value = '请填写事件核实与结案结论'
    return
  }
  if (closureMode.value === 'ZERO_TASK' && !closureNoTaskReason.value.trim()) {
    globalError.value = '零任务结案必须填写无需派发任务理由'
    return
  }
  confirmingClosure.value = true
  globalError.value = null
  globalMessage.value = null
  try {
    const draft = await createCloseIncidentDraft(
      incidentDetail.value.incidentId,
      {
        mode: closureMode.value,
        conclusion: closureConclusion.value.trim(),
        noTaskReason: closureMode.value === 'ZERO_TASK' ? closureNoTaskReason.value.trim() : null,
        verifiedEvidenceRefs: evidenceRefs.value,
        attachmentIds: uploadedEvidence.value.map((f) => f.fileId),
      },
      '管理员拟定人工结案草案',
      generateClosureIdempotencyKey('web-close-draft'),
    )
    const conf = await confirmActionDraft(
      draft.draftId,
      draft.currentRevisionNo,
      incidentDetail.value.version,
      [],
      generateClosureIdempotencyKey('web-close-conf'),
    )
    closureConfirmation.value = conf
    globalMessage.value = `已生成结案人工确认凭据（${conf.confirmationId.slice(0, 8)}...），请最终核对后点击“执行人工结案”。`
  } catch (err) {
    globalError.value = extractErrorMessage(err, '确认结案草案失败')
  } finally {
    confirmingClosure.value = false
  }
}

async function handleExecuteClosure() {
  if (!incidentDetail.value || !closureConfirmation.value) {
    return
  }
  executingClosure.value = true
  globalError.value = null
  globalMessage.value = null
  try {
    const res = await executeIncidentClosure(
      incidentDetail.value.incidentId,
      {
        confirmationId: closureConfirmation.value.confirmationId,
        expectedIncidentVersion: incidentDetail.value.version,
      },
      generateClosureIdempotencyKey('web-close-exec'),
    )
    closureConfirmation.value = null
    globalMessage.value = `事件已人工结案（模式：${res.closure.mode}，回执 ${res.receiptId.slice(0, 8)}...）。`
    await loadIncidents()
  } catch (err) {
    globalError.value = extractErrorMessage(err, '执行人工结案失败')
  } finally {
    executingClosure.value = false
  }
}

async function handleDownloadAttachment(fileId: string, filename: string) {
  try {
    const blob = await downloadAttachmentBlob(fileId)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = filename
    a.click()
    URL.revokeObjectURL(url)
  } catch (err) {
    globalError.value = extractErrorMessage(err, '下载附件失败')
  }
}

async function refreshTimeline() {
  if (!selectedIncidentId.value) {
    return
  }
  loadingTimeline.value = true
  try {
    const tl = await fetchIncidentTimeline(selectedIncidentId.value, { page: 1, size: 100 })
    timelineEntries.value = tl.items
    timelineTotal.value = tl.total
  } catch (err) {
    globalError.value = extractErrorMessage(err, '刷新事件时间线失败')
  } finally {
    loadingTimeline.value = false
  }
}

watch(
  () => [authStore.isDutyAdmin, authStore.selectedCampusId],
  () => {
    if (authStore.isDutyAdmin) {
      void loadIncidents()
    }
  },
)

watch(selectedIncidentId, (nextId) => {
  if (nextId) {
    void loadIncidentContext(nextId)
  }
})

onMounted(() => {
  if (authStore.isDutyAdmin) {
    void loadIncidents()
  }
})
</script>

<template>
  <div class="flex flex-col gap-6">
    <Alert v-if="!authStore.isDutyAdmin" variant="destructive">
      <ShieldAlertIcon />
      <AlertTitle>需要值班管理员权限</AlertTitle>
      <AlertDescription>
        任务验收、改派/接替、撤销/豁免、人工结案与事件时间线仅限已授权校区的值班管理员操作。请先
        <RouterLink to="/login" class="underline">登录管理员账号</RouterLink>。
      </AlertDescription>
    </Alert>

    <template v-else>
      <Alert v-if="globalError" variant="destructive">
        <AlertTriangleIcon />
        <AlertTitle>操作提示</AlertTitle>
        <AlertDescription>{{ globalError }}</AlertDescription>
      </Alert>

      <Alert v-if="globalMessage">
        <CheckCircle2Icon />
        <AlertTitle>执行结果</AlertTitle>
        <AlertDescription>{{ globalMessage }}</AlertDescription>
      </Alert>

      <!-- Incident selector & live readiness header -->
      <Card>
        <CardHeader>
          <div class="flex flex-wrap items-center justify-between gap-3">
            <div class="flex flex-col gap-1">
              <CardTitle>目标事件与结案就绪检查</CardTitle>
              <CardDescription>
                选择授权校区内的已受理事件，逐项验收协同任务、办理改派/接替或撤销/豁免，并经人工确认完成正常或零任务结案。
              </CardDescription>
            </div>
            <Button variant="outline" size="sm" :disabled="loadingIncidents" @click="loadIncidents">
              <Spinner v-if="loadingIncidents" data-icon="inline-start" />
              <RefreshCwIcon v-else data-icon="inline-start" />
              刷新事件
            </Button>
          </div>
        </CardHeader>
        <CardContent class="flex flex-col gap-4">
          <FieldGroup>
            <Field>
              <FieldLabel>选择事件</FieldLabel>
              <Select v-model="selectedIncidentId">
                <SelectTrigger>
                  <SelectValue placeholder="请选择授权校区内的事件" />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectLabel>授权校区事件列表（{{ incidents.length }}）</SelectLabel>
                    <SelectItem
                      v-for="inc in incidents"
                      :key="inc.incidentId"
                      :value="inc.incidentId"
                    >
                      [{{ inc.campusName }} · {{ resolvePhaseLabel(inc.phase) }} ·
                      {{ inc.currentRisk || '待定级' }}]
                      {{ inc.locationSummary || inc.incidentId.slice(0, 8) }}（v{{ inc.version }}）
                    </SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
            </Field>
          </FieldGroup>

          <div
            v-if="incidentDetail"
            class="grid grid-cols-1 gap-3 rounded-lg border bg-muted/40 p-4 md:grid-cols-4"
          >
            <div class="flex flex-col gap-1">
              <span class="text-xs text-muted-foreground">事件阶段与版本</span>
              <div class="flex items-center gap-2">
                <Badge :variant="resolveBadgeVariant(incidentDetail.phase)">
                  {{ resolvePhaseLabel(incidentDetail.phase) }}
                </Badge>
                <Badge variant="outline">v{{ incidentDetail.version }}</Badge>
              </div>
            </div>
            <div class="flex flex-col gap-1">
              <span class="text-xs text-muted-foreground">风险等级与上报数</span>
              <div class="flex items-center gap-2">
                <Badge :variant="resolveBadgeVariant(incidentDetail.currentRisk || 'UNSET')">
                  {{ incidentDetail.currentRisk || '待定级' }}
                </Badge>
                <span class="text-sm font-medium">{{ incidentDetail.linkedReports.length }} 份上报</span>
              </div>
            </div>
            <div class="flex flex-col gap-1">
              <span class="text-xs text-muted-foreground">协同任务进度</span>
              <span class="text-sm font-medium">
                共 {{ incidentDetail.closureReadiness?.totalTasks ?? 0 }} 项 · 通过
                {{ incidentDetail.closureReadiness?.acceptedTasks ?? 0 }} · 撤销
                {{ incidentDetail.closureReadiness?.cancelledTasks ?? 0 }} · 在办
                {{ incidentDetail.closureReadiness?.openTasks ?? 0 }}
              </span>
            </div>
            <div class="flex flex-col gap-1">
              <span class="text-xs text-muted-foreground">结案条件判断</span>
              <div class="flex flex-wrap items-center gap-1.5">
                <Badge
                  :variant="
                    incidentDetail.closureReadiness?.canCloseNormal ? 'default' : 'outline'
                  "
                >
                  正常结案：{{ incidentDetail.closureReadiness?.canCloseNormal ? '就绪' : '受阻' }}
                </Badge>
                <Badge
                  :variant="
                    incidentDetail.closureReadiness?.canCloseZeroTask ? 'default' : 'outline'
                  "
                >
                  零任务结案：{{
                    incidentDetail.closureReadiness?.canCloseZeroTask ? '就绪' : '不可用'
                  }}
                </Badge>
              </div>
            </div>
          </div>
        </CardContent>
      </Card>

      <Empty v-if="!incidentDetail && !loadingDetail">
        <EmptyHeader>
          <EmptyTitle>暂无可操作事件</EmptyTitle>
          <EmptyDescription>请先在“事件受理与定级”页面受理现场上报，再返回本页验收与结案。</EmptyDescription>
        </EmptyHeader>
      </Empty>

      <Tabs v-else-if="incidentDetail" v-model="activeTab" class="flex flex-col gap-4">
        <TabsList>
          <TabsTrigger value="tasks">
            <ClipboardCheckIcon data-icon="inline-start" />
            任务验收与调度（{{ incidentDetail.tasks?.length ?? 0 }}）
          </TabsTrigger>
          <TabsTrigger value="closure">
            <FileCheck2Icon data-icon="inline-start" />
            人工结案审核
          </TabsTrigger>
          <TabsTrigger value="timeline">
            <HistoryIcon data-icon="inline-start" />
            事件时间线（{{ timelineTotal }}）
          </TabsTrigger>
        </TabsList>

        <!-- TAB 1: TASK REVIEW, REASSIGN/REPLACE, CANCEL/WAIVE -->
        <TabsContent value="tasks" class="flex flex-col gap-4">
          <!-- Requirements overview -->
          <Card v-if="(incidentDetail.requirements?.length ?? 0) > 0">
            <CardHeader>
              <CardTitle>事件处置事项清单</CardTitle>
              <CardDescription>
                所有未豁免的必办事项均须有同事项任务验收通过后，方可办理正常结案。
              </CardDescription>
            </CardHeader>
            <CardContent>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>事项说明</TableHead>
                    <TableHead>性质</TableHead>
                    <TableHead>履行状态</TableHead>
                    <TableHead>豁免记录</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  <TableRow
                    v-for="req in incidentDetail.requirements"
                    :key="req.requirementId"
                  >
                    <TableCell class="font-medium">{{ req.description }}</TableCell>
                    <TableCell>
                      <Badge :variant="req.required ? 'destructive' : 'secondary'">
                        {{ req.required ? '必办' : '可选' }}
                      </Badge>
                    </TableCell>
                    <TableCell>
                      <Badge v-if="req.waived" variant="outline">已人工豁免</Badge>
                      <Badge v-else-if="req.acceptedTaskId" variant="default">已验收通过</Badge>
                      <Badge v-else-if="req.activeTaskStatus" variant="secondary">
                        {{ resolveTaskStatusLabel(req.activeTaskStatus) }}
                      </Badge>
                      <Badge v-else variant="destructive">缺承接任务</Badge>
                    </TableCell>
                    <TableCell class="text-xs text-muted-foreground">
                      {{ req.waived ? `${req.waiverReason}（${req.waivedByName ?? ''}）` : '—' }}
                    </TableCell>
                  </TableRow>
                </TableBody>
              </Table>
            </CardContent>
          </Card>

          <!-- Tasks table -->
          <Card>
            <CardHeader>
              <CardTitle>已派发协同任务</CardTitle>
              <CardDescription>点击任务行查看反馈记录并执行验收、改派/接替或有因撤销。</CardDescription>
            </CardHeader>
            <CardContent>
              <Empty v-if="(incidentDetail.tasks?.length ?? 0) === 0">
                <EmptyHeader>
                  <EmptyTitle>本事件尚未派发任何协同任务</EmptyTitle>
                  <EmptyDescription>
                    如需派发任务请前往“智能草案与派发”；若现场核实无需派工可直接进入“人工结案审核”办理零任务结案。
                  </EmptyDescription>
                </EmptyHeader>
              </Empty>
              <Table v-else>
                <TableHeader>
                  <TableRow>
                    <TableHead>任务标题</TableHead>
                    <TableHead>负责人</TableHead>
                    <TableHead>性质</TableHead>
                    <TableHead>状态</TableHead>
                    <TableHead>版本</TableHead>
                    <TableHead>操作</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  <TableRow
                    v-for="task in incidentDetail.tasks"
                    :key="task.taskId"
                    :class="task.taskId === selectedTaskId ? 'bg-muted/60' : undefined"
                  >
                    <TableCell class="font-medium">
                      {{ task.title }}
                      <Badge v-if="task.replacesTaskId" variant="outline" class="ml-1">接替任务</Badge>
                    </TableCell>
                    <TableCell>{{ task.currentAssigneeName }}</TableCell>
                    <TableCell>
                      <Badge :variant="task.required ? 'destructive' : 'secondary'">
                        {{ task.required ? '必办' : '可选' }}
                      </Badge>
                    </TableCell>
                    <TableCell>
                      <Badge :variant="resolveBadgeVariant(task.status)">
                        {{ resolveTaskStatusLabel(task.status) }}
                      </Badge>
                    </TableCell>
                    <TableCell class="font-mono text-xs">
                      v{{ task.version }} / 轮次{{ task.assignmentVersion ?? 1 }}
                    </TableCell>
                    <TableCell>
                      <Button size="sm" variant="outline" @click="openTask(task.taskId)">
                        审阅与操作
                      </Button>
                    </TableCell>
                  </TableRow>
                </TableBody>
              </Table>
            </CardContent>
          </Card>

          <!-- Selected task detail + review + reassign/replace + cancel/waive -->
          <Card v-if="selectedTask">
            <CardHeader>
              <div class="flex flex-wrap items-center justify-between gap-2">
                <div class="flex flex-col gap-1">
                  <CardTitle>{{ selectedTask.title }}</CardTitle>
                  <CardDescription>
                    当前负责人：{{ selectedTask.currentAssigneeName }} · 完成要求：{{
                      selectedTask.acceptanceCriteria
                    }}
                  </CardDescription>
                </div>
                <div class="flex items-center gap-2">
                  <Badge :variant="resolveBadgeVariant(selectedTask.status)">
                    {{ resolveTaskStatusLabel(selectedTask.status) }}
                  </Badge>
                  <Badge variant="outline">v{{ selectedTask.version }}</Badge>
                </div>
              </div>
            </CardHeader>
            <CardContent class="flex flex-col gap-6">
              <!-- Feedback history -->
              <div class="flex flex-col gap-3">
                <h3 class="text-sm font-semibold">
                  处置反馈与历次评审（{{ selectedTask.feedbacks?.length ?? 0 }}）
                </h3>
                <Empty v-if="(selectedTask.feedbacks?.length ?? 0) === 0">
                  <EmptyHeader>
                    <EmptyTitle>暂无处置人员反馈</EmptyTitle>
                    <EmptyDescription>待处置人员在移动端提交进度或最终结果后可在此验收。</EmptyDescription>
                  </EmptyHeader>
                </Empty>
                <div
                  v-for="fb in selectedTask.feedbacks"
                  :key="fb.feedbackId"
                  class="flex flex-col gap-2 rounded-lg border p-3"
                >
                  <div class="flex flex-wrap items-center justify-between gap-2">
                    <div class="flex items-center gap-2">
                      <Badge :variant="fb.kind === 'FINAL_RESULT' ? 'default' : 'secondary'">
                        {{ fb.kind === 'FINAL_RESULT' ? '最终结果' : '阶段进度' }}
                      </Badge>
                      <span class="text-sm font-medium">{{ fb.authorName }}</span>
                      <span class="font-mono text-xs text-muted-foreground">
                        轮次 {{ fb.assignmentVersion }} · v{{ fb.taskVersion }}
                      </span>
                    </div>
                    <span class="font-mono text-xs text-muted-foreground">{{ fb.submittedAt }}</span>
                  </div>
                  <p class="text-sm">{{ fb.content }}</p>
                  <div v-if="fb.attachments.length > 0" class="flex flex-wrap gap-2">
                    <Button
                      v-for="att in fb.attachments"
                      :key="att.fileId"
                      size="sm"
                      variant="outline"
                      @click="handleDownloadAttachment(att.fileId, att.originalFilename)"
                    >
                      <DownloadIcon data-icon="inline-start" />
                      {{ att.originalFilename }}
                    </Button>
                  </div>
                  <div
                    v-if="fb.review"
                    class="flex flex-wrap items-center gap-2 rounded bg-muted px-3 py-2 text-xs"
                  >
                    <Badge :variant="resolveBadgeVariant(fb.review.result)">
                      {{ fb.review.result === 'ACCEPT' ? '验收通过' : '已退回补充' }}
                    </Badge>
                    <span>{{ fb.review.adminName }}</span>
                    <span v-if="fb.review.reason">{{ fb.review.reason }}</span>
                    <span class="font-mono text-muted-foreground">{{ fb.review.reviewedAt }}</span>
                  </div>
                </div>
              </div>

              <!-- Review action (when SUBMITTED) -->
              <template v-if="selectedTask.status === 'SUBMITTED' && latestUnreviewedFinalFeedback">
                <Separator />
                <div class="flex flex-col gap-3">
                  <h3 class="text-sm font-semibold">验收当前待审最终结果</h3>
                  <FieldGroup>
                    <Field>
                      <FieldLabel>验收意见 / 退回补充说明</FieldLabel>
                      <Textarea
                        v-model="reviewReason"
                        placeholder="验收通过可填写核对说明；退回补充必填具体补充要求"
                      />
                    </Field>
                  </FieldGroup>
                  <div class="flex flex-wrap gap-2">
                    <Button :disabled="submittingReview" @click="handleReviewTask('ACCEPT')">
                      <Spinner v-if="submittingReview" data-icon="inline-start" />
                      <CheckCircle2Icon v-else data-icon="inline-start" />
                      验收通过（ACCEPT）
                    </Button>
                    <Button
                      variant="destructive"
                      :disabled="submittingReview"
                      @click="handleReviewTask('REJECT')"
                    >
                      <XCircleIcon data-icon="inline-start" />
                      退回补充（REJECT）
                    </Button>
                  </div>
                </div>
              </template>

              <!-- Reassign / Replace & Cancel / Cancel-and-Waive -->
              <template v-if="isTaskMutable">
                <Separator />
                <div class="grid grid-cols-1 gap-6 lg:grid-cols-2">
                  <!-- Reassign / Replace -->
                  <div class="flex flex-col gap-3 rounded-lg border p-4">
                    <div class="flex items-center gap-2">
                      <RepeatIcon class="size-4" />
                      <h3 class="text-sm font-semibold">改派负责人 / 撤销并派发接替任务</h3>
                    </div>
                    <FieldGroup>
                      <Field>
                        <FieldLabel>调度方式</FieldLabel>
                        <Select v-model="dispatchAdjustMode">
                          <SelectTrigger>
                            <SelectValue />
                          </SelectTrigger>
                          <SelectContent>
                            <SelectGroup>
                              <SelectLabel>选择调度模式</SelectLabel>
                              <SelectItem value="REASSIGN">
                                REASSIGN · 同任务改派负责人（保留原任务与反馈）
                              </SelectItem>
                              <SelectItem value="REPLACE">
                                REPLACE · 撤销旧任务并派发同事项接替任务
                              </SelectItem>
                            </SelectGroup>
                          </SelectContent>
                        </Select>
                      </Field>
                      <Field>
                        <FieldLabel>新负责人（同校区合格处置员）</FieldLabel>
                        <Select v-model="adjustAssigneeId">
                          <SelectTrigger>
                            <SelectValue placeholder="请选择合格处置员" />
                          </SelectTrigger>
                          <SelectContent>
                            <SelectGroup>
                              <SelectLabel>校区合格处置员</SelectLabel>
                              <SelectItem
                                v-for="resp in campusResponders"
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
                        <FieldLabel>任务标题</FieldLabel>
                        <Input v-model="adjustTitle" />
                      </Field>
                      <Field>
                        <FieldLabel>完成与验收要求</FieldLabel>
                        <Input v-model="adjustCriteria" />
                      </Field>
                      <Field>
                        <FieldLabel>改派 / 接替理由（必填）</FieldLabel>
                        <Textarea
                          v-model="adjustReason"
                          placeholder="说明为何调整负责人或派发同事项接替任务"
                        />
                      </Field>
                    </FieldGroup>
                    <div class="flex flex-wrap gap-2">
                      <Button
                        variant="outline"
                        :disabled="confirmingAdjust"
                        @click="handleConfirmTaskAdjust"
                      >
                        <Spinner v-if="confirmingAdjust" data-icon="inline-start" />
                        1. 拟稿并人工确认
                      </Button>
                      <Button
                        :disabled="!adjustConfirmation || executingAdjust"
                        @click="handleExecuteTaskAdjust"
                      >
                        <Spinner v-if="executingAdjust" data-icon="inline-start" />
                        2. 执行确认调度
                      </Button>
                    </div>
                  </div>

                  <!-- Cancel / Cancel-and-Waive -->
                  <div class="flex flex-col gap-3 rounded-lg border p-4">
                    <div class="flex items-center gap-2">
                      <XCircleIcon class="size-4" />
                      <h3 class="text-sm font-semibold">有因撤销任务 / 必办撤销并豁免</h3>
                    </div>
                    <FieldGroup>
                      <Field>
                        <FieldLabel>撤销模式</FieldLabel>
                        <Select v-model="cancelMode">
                          <SelectTrigger>
                            <SelectValue />
                          </SelectTrigger>
                          <SelectContent>
                            <SelectGroup>
                              <SelectLabel>选择撤销模式</SelectLabel>
                              <SelectItem value="CANCEL_TASK">
                                CANCEL_TASK · 可选任务普通撤销
                              </SelectItem>
                              <SelectItem value="CANCEL_AND_WAIVE">
                                CANCEL_AND_WAIVE · 必办任务撤销并同时豁免必办事项
                              </SelectItem>
                            </SelectGroup>
                          </SelectContent>
                        </Select>
                        <FieldDescription>
                          当前任务为「{{ selectedTask.required ? '必办事项' : '可选事项' }}」。普通撤销无法解除必办事项，必办事项若确无需履行须选 CANCEL_AND_WAIVE 并填写豁免理由。
                        </FieldDescription>
                      </Field>
                      <Field>
                        <FieldLabel>撤销理由（必填）</FieldLabel>
                        <Textarea v-model="cancelReason" placeholder="说明撤销该任务的原因" />
                      </Field>
                      <Field v-if="cancelMode === 'CANCEL_AND_WAIVE'">
                        <FieldLabel>必办事项豁免理由（必填）</FieldLabel>
                        <Textarea
                          v-model="cancelWaiverReason"
                          placeholder="明确说明经现场核实该必办事项已无需履行的依据"
                        />
                      </Field>
                    </FieldGroup>
                    <div class="flex flex-wrap gap-2">
                      <Button
                        variant="outline"
                        :disabled="confirmingCancel"
                        @click="handleConfirmTaskCancellation"
                      >
                        <Spinner v-if="confirmingCancel" data-icon="inline-start" />
                        1. 拟稿并人工确认
                      </Button>
                      <Button
                        variant="destructive"
                        :disabled="!cancelConfirmation || executingCancel"
                        @click="handleExecuteTaskCancellation"
                      >
                        <Spinner v-if="executingCancel" data-icon="inline-start" />
                        2. 执行确认撤销
                      </Button>
                    </div>
                  </div>
                </div>
              </template>
            </CardContent>
          </Card>
        </TabsContent>

        <!-- TAB 2: MANUAL INCIDENT CLOSURE -->
        <TabsContent value="closure" class="flex flex-col gap-4">
          <Card v-if="incidentDetail.closure">
            <CardHeader>
              <div class="flex items-center justify-between gap-2">
                <CardTitle>事件已人工结案</CardTitle>
                <Badge variant="default">
                  {{
                    incidentDetail.closure.mode === 'ZERO_TASK' ? '零任务结案' : '正常结案'
                  }}
                </Badge>
              </div>
              <CardDescription>
                结案人：{{ incidentDetail.closure.closedByName }} · 结案时间（UTC）：{{
                  incidentDetail.closure.closedAt
                }}
              </CardDescription>
            </CardHeader>
            <CardContent class="flex flex-col gap-3">
              <div>
                <span class="text-xs font-medium text-muted-foreground">结案结论</span>
                <p class="mt-1 text-sm">{{ incidentDetail.closure.conclusion }}</p>
              </div>
              <div v-if="incidentDetail.closure.noTaskReason">
                <span class="text-xs font-medium text-muted-foreground">无需派发任务理由</span>
                <p class="mt-1 text-sm">{{ incidentDetail.closure.noTaskReason }}</p>
              </div>
              <div v-if="incidentDetail.closure.verifiedEvidenceRefs.length > 0" class="flex flex-col gap-2">
                <span class="text-xs font-medium text-muted-foreground">核实材料清单</span>
                <div
                  v-for="(ev, idx) in incidentDetail.closure.verifiedEvidenceRefs"
                  :key="idx"
                  class="rounded-lg border p-3 text-sm"
                >
                  <div class="font-medium">{{ ev.title }}</div>
                  <div class="text-muted-foreground">{{ ev.summary }}</div>
                </div>
              </div>
              <div v-if="incidentDetail.closure.attachments.length > 0" class="flex flex-wrap gap-2">
                <Button
                  v-for="att in incidentDetail.closure.attachments"
                  :key="att.fileId"
                  size="sm"
                  variant="outline"
                  @click="handleDownloadAttachment(att.fileId, att.originalFilename)"
                >
                  <DownloadIcon data-icon="inline-start" />
                  核实附件：{{ att.originalFilename }}
                </Button>
              </div>
              <div class="font-mono text-xs text-muted-foreground">
                确认凭据 ID：{{ incidentDetail.closure.confirmationId }}
              </div>
            </CardContent>
          </Card>

          <Card v-else>
            <CardHeader>
              <CardTitle>人工审核并确认结案</CardTitle>
              <CardDescription>
                后端依据当前必办事项与任务终态实时判定是否允许结案；所有任务均通过后仍须管理员显式确认结案。
              </CardDescription>
            </CardHeader>
            <CardContent class="flex flex-col gap-4">
              <Alert
                v-if="
                  closureMode === 'NORMAL' &&
                  incidentDetail.closureReadiness &&
                  !incidentDetail.closureReadiness.canCloseNormal
                "
                variant="destructive"
              >
                <AlertTriangleIcon />
                <AlertTitle>当前尚不满足正常结案条件</AlertTitle>
                <AlertDescription>
                  {{ incidentDetail.closureReadiness.normalBlockingReasons.join('；') }}
                </AlertDescription>
              </Alert>

              <Alert
                v-if="
                  closureMode === 'ZERO_TASK' &&
                  incidentDetail.closureReadiness &&
                  !incidentDetail.closureReadiness.canCloseZeroTask
                "
                variant="destructive"
              >
                <AlertTriangleIcon />
                <AlertTitle>当前不满足零任务结案条件</AlertTitle>
                <AlertDescription>
                  {{ incidentDetail.closureReadiness.zeroTaskBlockingReasons.join('；') }}
                </AlertDescription>
              </Alert>

              <FieldGroup>
                <Field>
                  <FieldLabel>结案模式</FieldLabel>
                  <Select v-model="closureMode">
                    <SelectTrigger>
                      <SelectValue />
                    </SelectTrigger>
                    <SelectContent>
                      <SelectGroup>
                        <SelectLabel>选择结案路径</SelectLabel>
                        <SelectItem value="NORMAL">
                          NORMAL · 正常结案（全部必办任务已验收且无在办任务）
                        </SelectItem>
                        <SelectItem value="ZERO_TASK">
                          ZERO_TASK · 零任务结案（从未派发任务，凭核实材料、结论与理由结案）
                        </SelectItem>
                      </SelectGroup>
                    </SelectContent>
                  </Select>
                </Field>

                <Field>
                  <FieldLabel>事件核实与结案结论（必填）</FieldLabel>
                  <Textarea
                    v-model="closureConclusion"
                    placeholder="填写现场最终处置结果或误报核实结论"
                  />
                </Field>

                <Field v-if="closureMode === 'ZERO_TASK'">
                  <FieldLabel>无需派发任务理由（零任务结案必填）</FieldLabel>
                  <Textarea
                    v-model="closureNoTaskReason"
                    placeholder="说明为何经核实无需派发协同处置任务"
                  />
                </Field>
              </FieldGroup>

              <Separator />

              <div class="flex flex-col gap-3">
                <h3 class="text-sm font-semibold">核实材料摘要与证据附件（零任务结案至少提供一项）</h3>
                <div class="grid grid-cols-1 gap-3 md:grid-cols-2">
                  <Input v-model="evidenceTitle" placeholder="核实材料标题（如：教学楼三层配电间红外复核）" />
                  <Input v-model="evidenceSummary" placeholder="核实摘要（如：无明火烟源，烟感已复位）" />
                </div>
                <div class="flex flex-wrap items-center gap-2">
                  <Button variant="outline" size="sm" @click="handleAddEvidenceRef">
                    添加核实材料记录
                  </Button>
                  <label class="inline-flex cursor-pointer items-center gap-2 rounded-md border px-3 py-1.5 text-sm">
                    <UploadIcon class="size-4" />
                    <span>{{ uploadingEvidence ? '上传中...' : '上传核实证据附件' }}</span>
                    <input
                      type="file"
                      class="hidden"
                      :disabled="uploadingEvidence"
                      @change="handleEvidenceFileChange"
                    />
                  </label>
                </div>

                <div v-if="evidenceRefs.length > 0" class="flex flex-col gap-2">
                  <div
                    v-for="(ev, idx) in evidenceRefs"
                    :key="idx"
                    class="flex items-center justify-between gap-2 rounded border px-3 py-2 text-sm"
                  >
                    <div class="min-w-0">
                      <span class="font-medium">{{ ev.title }}：</span>
                      <span class="text-muted-foreground">{{ ev.summary }}</span>
                    </div>
                    <Button variant="ghost" size="sm" @click="handleRemoveEvidenceRef(idx)">
                      移除
                    </Button>
                  </div>
                </div>

                <div v-if="uploadedEvidence.length > 0" class="flex flex-wrap gap-2">
                  <Badge v-for="f in uploadedEvidence" :key="f.fileId" variant="secondary">
                    附件：{{ f.originalFilename }}
                  </Badge>
                </div>
              </div>
            </CardContent>
            <CardFooter class="flex flex-wrap gap-2">
              <Button variant="outline" :disabled="confirmingClosure" @click="handleConfirmClosure">
                <Spinner v-if="confirmingClosure" data-icon="inline-start" />
                1. 拟定并确认结案草案
              </Button>
              <Button
                :disabled="!closureConfirmation || executingClosure"
                @click="handleExecuteClosure"
              >
                <Spinner v-if="executingClosure" data-icon="inline-start" />
                <FileCheck2Icon v-else data-icon="inline-start" />
                2. 执行人工结案
              </Button>
            </CardFooter>
          </Card>
        </TabsContent>

        <!-- TAB 3: INCIDENT TIMELINE -->
        <TabsContent value="timeline" class="flex flex-col gap-4">
          <Card>
            <CardHeader>
              <div class="flex items-center justify-between gap-2">
                <div class="flex flex-col gap-1">
                  <CardTitle>事件全流程时间线（{{ timelineTotal }} 条事实）</CardTitle>
                  <CardDescription>
                    基于不可篡改的 `audit_fact` 按发生时间顺序完整回放受理、定级、派发、反馈、验收、撤销/豁免与结案事实。
                  </CardDescription>
                </div>
                <Button variant="outline" size="sm" :disabled="loadingTimeline" @click="refreshTimeline">
                  <Spinner v-if="loadingTimeline" data-icon="inline-start" />
                  <RefreshCwIcon v-else data-icon="inline-start" />
                  刷新时间线
                </Button>
              </div>
            </CardHeader>
            <CardContent>
              <Empty v-if="timelineEntries.length === 0">
                <EmptyHeader>
                  <EmptyTitle>暂无时间线记录</EmptyTitle>
                  <EmptyDescription>本事件产生的已提交业务事实将自动按时间顺序汇集于此。</EmptyDescription>
                </EmptyHeader>
              </Empty>
              <div v-else class="flex flex-col gap-3">
                <div
                  v-for="entry in timelineEntries"
                  :key="entry.factId"
                  class="flex flex-col gap-1.5 rounded-lg border p-3"
                >
                  <div class="flex flex-wrap items-center justify-between gap-2">
                    <div class="flex flex-wrap items-center gap-2">
                      <Badge variant="outline">{{ entry.domain }}</Badge>
                      <Badge variant="secondary">{{ entry.kind }}</Badge>
                      <span class="text-sm font-semibold">{{ entry.summary }}</span>
                    </div>
                    <div class="flex items-center gap-1 font-mono text-xs text-muted-foreground">
                      <ClockIcon class="size-3.5" />
                      <span>{{ entry.occurredAt }}</span>
                    </div>
                  </div>
                  <div class="flex flex-wrap items-center gap-3 text-xs text-muted-foreground">
                    <span>操作人：{{ entry.actorName }}（{{ entry.actorLogin }}）</span>
                    <span v-if="entry.fromState || entry.toState">
                      状态迁移：{{ entry.fromState || '无' }} → {{ entry.toState || '无' }}
                    </span>
                    <span v-if="entry.confirmationId" class="font-mono">
                      确认凭据：{{ entry.confirmationId.slice(0, 8) }}...
                    </span>
                  </div>
                </div>
              </div>
            </CardContent>
          </Card>
        </TabsContent>
      </Tabs>
    </template>
  </div>
</template>
