<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import ReportLinkCorrection from '@/components/ReportLinkCorrection.vue'
import {
  AlertCircleIcon,
  CheckCircle2Icon,
  ClipboardListIcon,
  DownloadIcon,
  GitMergeIcon,
  LogInIcon,
  RefreshCwIcon,
  ShieldAlertIcon,
  ShieldCheckIcon,
} from '@lucide/vue'
import { ApiError } from '@/api/http'
import {
  confirmRiskDecisionDraft,
  createRiskDecisionDraft,
  downloadAttachmentBlob,
  executeRiskDecision,
  fetchIncidentDetail,
  fetchIncidents,
  fetchReportDetail,
  fetchReports,
  generateIdempotencyKey,
  reviewReport,
  updateIncidentPrimaryWarning,
  type ExecuteRiskDecisionResponse,
  type IncidentDetailResponse,
  type IncidentPhase,
  type IncidentSummary,
  type ReportDetailResponse,
  type ReportListItem,
  type ReportReviewDecision,
  type ReportReviewStatus,
  type RiskActionConfirmationResponse,
  type RiskActionDraftResponse,
  type RiskFilter,
  type RiskLevel,
} from '@/api/incidents'
import { fetchNotices, type NoticeListItem } from '@/api/notices'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardAction,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import {
  Empty,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import {
  Field,
  FieldContent,
  FieldDescription,
  FieldGroup,
  FieldLabel,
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
import { ALL_CAMPUSES_SCOPE, useAuthStore } from '@/stores/auth'

const authStore = useAuthStore()

const activeTab = ref<'reports' | 'incidents'>('reports')

const errorBanner = ref<{ code?: string; message: string; traceId?: string } | null>(null)
const successBanner = ref<string | null>(null)

// Report queue state
const reportStatusFilter = ref<'ALL' | ReportReviewStatus>('ALL')
const reportsLoading = ref(false)
const reportItems = ref<ReportListItem[]>([])
const reportTotal = ref(0)
const selectedReport = ref<ReportDetailResponse | null>(null)
const reportDetailLoading = ref(false)

// Review form state
const reviewDecision = ref<ReportReviewDecision>('ACCEPT_NEW_INCIDENT')
const reviewReason = ref('')
const mergeTargetIncidentId = ref<string>('')
const adoptSourceWarning = ref(true)
const reviewBusy = ref(false)

// Incidents queue state
const incidentPhaseFilter = ref<'ALL' | IncidentPhase>('ALL')
const incidentRiskFilter = ref<'ALL' | RiskFilter>('ALL')
const incidentsLoading = ref(false)
const incidentItems = ref<IncidentSummary[]>([])
const incidentTotal = ref(0)
const selectedIncident = ref<IncidentDetailResponse | null>(null)
const incidentDetailLoading = ref(false)

// Primary warning verification state
const availableWarnings = ref<NoticeListItem[]>([])
const primaryWarningSelection = ref<string>('NONE')
const primaryWarningReason = ref('')
const primaryWarningBusy = ref(false)

// Risk grading (2-step manual confirmation) state
const riskLevelInput = ref<RiskLevel>('MEDIUM')
const riskFactsInput = ref('')
const riskReasonInput = ref('')
const riskClauseKeyInput = ref('')
const riskLocatorInput = ref('')
const riskSourceTitleInput = ref('')
const riskDraft = ref<RiskActionDraftResponse | null>(null)
const riskConfirmation = ref<RiskActionConfirmationResponse | null>(null)
const riskExecutionResult = ref<ExecuteRiskDecisionResponse | null>(null)
const riskExecIdempotencyKey = ref<string | null>(null)
const riskBusy = ref(false)

const effectiveCampusId = computed(() => {
  const selected = authStore.selectedCampusId
  if (!selected || selected === ALL_CAMPUSES_SCOPE) {
    return undefined
  }
  return selected
})

const mergeableIncidentsForSelectedReport = computed(() => {
  if (!selectedReport.value) {
    return []
  }
  return incidentItems.value.filter(
    (inc) =>
      inc.campusId === selectedReport.value?.occurredCampusId && inc.phase !== 'CLOSED',
  )
})

const canReviewSelectedReport = computed(() => {
  if (!selectedReport.value) {
    return false
  }
  return (
    selectedReport.value.reviewStatus === 'PENDING_REVIEW' ||
    selectedReport.value.reviewStatus === 'NEEDS_INFO'
  )
})

function setApiError(err: unknown, fallback: string) {
  successBanner.value = null
  if (err instanceof ApiError) {
    errorBanner.value = {
      code: err.code,
      message: err.message || fallback,
      traceId: err.traceId,
    }
    return
  }
  errorBanner.value = {
    message: err instanceof Error ? err.message : fallback,
  }
}

function clearBanners() {
  errorBanner.value = null
  successBanner.value = null
}

function reportStatusLabel(status: ReportReviewStatus): string {
  switch (status) {
    case 'PENDING_REVIEW':
      return '待审核'
    case 'NEEDS_INFO':
      return '待补充'
    case 'ACCEPTED':
      return '已受理'
    case 'DECLINED':
      return '不予受理'
  }
}

function reportStatusVariant(
  status: ReportReviewStatus,
): 'default' | 'secondary' | 'destructive' | 'outline' {
  switch (status) {
    case 'ACCEPTED':
      return 'default'
    case 'NEEDS_INFO':
      return 'outline'
    case 'DECLINED':
      return 'destructive'
    default:
      return 'secondary'
  }
}

function phaseLabel(phase: IncidentPhase): string {
  switch (phase) {
    case 'ACCEPTED':
      return '已受理'
    case 'IN_PROGRESS':
      return '处置中'
    case 'CLOSED':
      return '已结案'
  }
}

function riskLabel(risk: RiskLevel | null): string {
  switch (risk) {
    case 'HIGH':
      return '高风险 (HIGH)'
    case 'MEDIUM':
      return '中风险 (MEDIUM)'
    case 'LOW':
      return '低风险 (LOW)'
    default:
      return '待定级'
  }
}

function riskVariant(risk: RiskLevel | null): 'default' | 'secondary' | 'destructive' | 'outline' {
  switch (risk) {
    case 'HIGH':
      return 'destructive'
    case 'MEDIUM':
      return 'default'
    case 'LOW':
      return 'secondary'
    default:
      return 'outline'
  }
}

async function loadReports() {
  if (!authStore.isDutyAdmin) {
    return
  }
  reportsLoading.value = true
  try {
    const res = await fetchReports({
      campusId: effectiveCampusId.value,
      reviewStatus: reportStatusFilter.value === 'ALL' ? undefined : reportStatusFilter.value,
      page: 1,
      size: 50,
    })
    reportItems.value = res.items
    reportTotal.value = res.total
  } catch (err) {
    setApiError(err, '加载上报审核队列失败')
  } finally {
    reportsLoading.value = false
  }
}

async function loadIncidents() {
  if (!authStore.isDutyAdmin) {
    return
  }
  incidentsLoading.value = true
  try {
    const res = await fetchIncidents({
      campusId: effectiveCampusId.value,
      phase: incidentPhaseFilter.value === 'ALL' ? undefined : incidentPhaseFilter.value,
      riskLevel: incidentRiskFilter.value === 'ALL' ? undefined : incidentRiskFilter.value,
      page: 1,
      size: 50,
    })
    incidentItems.value = res.items
    incidentTotal.value = res.total
  } catch (err) {
    setApiError(err, '加载已受理事件列表失败')
  } finally {
    incidentsLoading.value = false
  }
}

async function loadAvailableWarnings() {
  if (!authStore.isDutyAdmin) {
    return
  }
  try {
    const res = await fetchNotices({
      campusId: effectiveCampusId.value,
      kind: 'WARNING',
      page: 1,
      size: 50,
    })
    availableWarnings.value = res.items
  } catch {
    availableWarnings.value = []
  }
}

async function refreshAll() {
  await Promise.all([loadReports(), loadIncidents(), loadAvailableWarnings()])
}

async function openReportDetail(reportId: string) {
  clearBanners()
  reportDetailLoading.value = true
  try {
    const detail = await fetchReportDetail(reportId)
    selectedReport.value = detail
    reviewDecision.value = 'ACCEPT_NEW_INCIDENT'
    reviewReason.value = ''
    mergeTargetIncidentId.value = ''
    adoptSourceWarning.value = detail.sourceDelivery?.noticeKind === 'WARNING'
  } catch (err) {
    setApiError(err, '加载上报详情失败')
  } finally {
    reportDetailLoading.value = false
  }
}

async function openIncidentDetail(incidentId: string) {
  clearBanners()
  incidentDetailLoading.value = true
  riskDraft.value = null
  riskConfirmation.value = null
  riskExecutionResult.value = null
  riskExecIdempotencyKey.value = null
  try {
    const detail = await fetchIncidentDetail(incidentId)
    selectedIncident.value = detail
    primaryWarningSelection.value = detail.primaryWarning?.noticeId ?? 'NONE'
    primaryWarningReason.value = ''
    riskLevelInput.value = detail.currentRisk ?? 'MEDIUM'
  } catch (err) {
    setApiError(err, '加载事件详情失败')
  } finally {
    incidentDetailLoading.value = false
  }
}

function openLinkedIncident(incidentId: string) {
  activeTab.value = 'incidents'
  void openIncidentDetail(incidentId)
}

async function handleCorrectionChanged(reportId: string) {
  await Promise.all([openReportDetail(reportId), loadReports(), loadIncidents()])
}

async function handleSubmitReview() {
  if (!selectedReport.value) {
    return
  }
  clearBanners()
  const trimmedReason = reviewReason.value.trim()
  if (
    (reviewDecision.value === 'REQUEST_INFO' || reviewDecision.value === 'DECLINE') &&
    !trimmedReason
  ) {
    errorBanner.value = { message: '要求补充或不予受理时必须填写审核理由' }
    return
  }
  if (reviewDecision.value === 'MERGE_INTO_INCIDENT' && !mergeTargetIncidentId.value) {
    errorBanner.value = { message: '请选择要归入的同校区未结案事件' }
    return
  }

  reviewBusy.value = true
  try {
    const res = await reviewReport(
      selectedReport.value.reportId,
      {
        decision: reviewDecision.value,
        expectedVersion: selectedReport.value.version,
        targetIncidentId:
          reviewDecision.value === 'MERGE_INTO_INCIDENT' ? mergeTargetIncidentId.value : undefined,
        adoptSourceWarning:
          reviewDecision.value === 'ACCEPT_NEW_INCIDENT' ? adoptSourceWarning.value : undefined,
        reason: trimmedReason || undefined,
      },
      generateIdempotencyKey('review'),
    )
    selectedReport.value = res.report
    successBanner.value =
      res.incident !== null
        ? `审核完成（${res.decision}），已关联事件 ${res.incident.incidentId.slice(0, 8)}（当前关联上报数：${res.incident.reportCount}）`
        : `审核完成：上报状态已更新为 ${reportStatusLabel(res.report.reviewStatus)}`
    await Promise.all([loadReports(), loadIncidents()])
    if (res.incident) {
      await openIncidentDetail(res.incident.incidentId)
    }
  } catch (err) {
    setApiError(err, '提交审核决定失败')
  } finally {
    reviewBusy.value = false
  }
}

async function handleSavePrimaryWarning() {
  if (!selectedIncident.value) {
    return
  }
  clearBanners()
  primaryWarningBusy.value = true
  try {
    const nextWarningId =
      primaryWarningSelection.value === 'NONE' ? null : primaryWarningSelection.value
    const updated = await updateIncidentPrimaryWarning(selectedIncident.value.incidentId, {
      primaryWarningId: nextWarningId,
      expectedVersion: selectedIncident.value.version,
      reason: primaryWarningReason.value.trim() || undefined,
    })
    selectedIncident.value = updated
    riskConfirmation.value = null
    successBanner.value = nextWarningId
      ? `主预警已更新（事件版本升至 v${updated.version}），原上报来源保持不变`
      : `主预警已清除（事件版本升至 v${updated.version}），原上报来源保持不变`
    await loadIncidents()
  } catch (err) {
    setApiError(err, '更新主预警失败')
  } finally {
    primaryWarningBusy.value = false
  }
}

async function handlePrepareAndConfirmRisk() {
  if (!selectedIncident.value) {
    return
  }
  clearBanners()
  const facts = riskFactsInput.value.trim()
  const reason = riskReasonInput.value.trim()
  if (!facts || !reason) {
    errorBanner.value = { message: '请填写现场核实事实与定级/调级理由' }
    return
  }

  riskBusy.value = true
  try {
    const basisRefs =
      riskClauseKeyInput.value.trim() || riskLocatorInput.value.trim()
        ? [
            {
              clauseKey: riskClauseKeyInput.value.trim() || null,
              locator: riskLocatorInput.value.trim() || null,
              sourceTitle: riskSourceTitleInput.value.trim() || null,
            },
          ]
        : []

    const createdDraft = await createRiskDecisionDraft(
      selectedIncident.value.incidentId,
      {
        newRisk: riskLevelInput.value,
        facts,
        basisRefs,
        reason,
      },
      selectedIncident.value.currentRisk ? '值班管理员人工调级' : '值班管理员人工初次定级',
    )
    riskDraft.value = createdDraft

    const confirmed = await confirmRiskDecisionDraft(
      createdDraft.draftId,
      createdDraft.currentRevisionNo,
      selectedIncident.value.version,
    )
    riskConfirmation.value = confirmed
    riskExecIdempotencyKey.value = generateIdempotencyKey('risk-exec')
    riskExecutionResult.value = null
    successBanner.value = `已生成人工确认凭据（${confirmed.confirmationId.slice(0, 8)}），尚未写入正式定级，请核对后点击正式执行`
  } catch (err) {
    setApiError(err, '生成风险定级确认凭据失败')
  } finally {
    riskBusy.value = false
  }
}

async function handleExecuteRiskDecision() {
  if (!selectedIncident.value || !riskConfirmation.value) {
    return
  }
  clearBanners()
  riskBusy.value = true
  try {
    const key = riskExecIdempotencyKey.value ?? generateIdempotencyKey('risk-exec')
    riskExecIdempotencyKey.value = key
    const executed = await executeRiskDecision(
      selectedIncident.value.incidentId,
      {
        confirmationId: riskConfirmation.value.confirmationId,
        expectedIncidentVersion: riskConfirmation.value.expectedTargetVersion,
      },
      key,
    )
    riskExecutionResult.value = executed
    riskConfirmation.value = null
    riskDraft.value = null
    riskFactsInput.value = ''
    riskReasonInput.value = ''
    successBanner.value = executed.replayed
      ? `命中幂等回执（${executed.receiptId.slice(0, 8)}），未重复写入定级决定`
      : `已完成人工定级：${riskLabel(executed.decision.previousRisk)} → ${riskLabel(executed.decision.newRisk)}（回执 ${executed.receiptId.slice(0, 8)}）`
    await Promise.all([loadIncidents(), openIncidentDetail(selectedIncident.value.incidentId)])
  } catch (err) {
    setApiError(err, '执行风险定级失败')
  } finally {
    riskBusy.value = false
  }
}

async function handleDownloadAttachment(fileId: string, filename: string) {
  clearBanners()
  try {
    const blob = await downloadAttachmentBlob(fileId)
    const objectUrl = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = objectUrl
    link.download = filename
    link.click()
    URL.revokeObjectURL(objectUrl)
  } catch (err) {
    setApiError(err, '下载上报附件失败')
  }
}

function handleReportStatusChange(value: unknown) {
  if (typeof value === 'string') {
    reportStatusFilter.value = value as 'ALL' | ReportReviewStatus
    void loadReports()
  }
}

function handleIncidentPhaseChange(value: unknown) {
  if (typeof value === 'string') {
    incidentPhaseFilter.value = value as 'ALL' | IncidentPhase
    void loadIncidents()
  }
}

function handleIncidentRiskChange(value: unknown) {
  if (typeof value === 'string') {
    incidentRiskFilter.value = value as 'ALL' | RiskFilter
    void loadIncidents()
  }
}

function handleReviewDecisionChange(value: unknown) {
  if (typeof value === 'string') {
    reviewDecision.value = value as ReportReviewDecision
  }
}

function handleMergeTargetChange(value: unknown) {
  if (typeof value === 'string') {
    mergeTargetIncidentId.value = value
  }
}

function handlePrimaryWarningSelect(value: unknown) {
  if (typeof value === 'string') {
    primaryWarningSelection.value = value
  }
}

function handleRiskLevelSelect(value: unknown) {
  if (typeof value === 'string') {
    riskLevelInput.value = value as RiskLevel
  }
}

watch(
  () => [authStore.isDutyAdmin, authStore.selectedCampusId] as const,
  () => {
    if (authStore.isDutyAdmin) {
      void Promise.all([loadReports(), loadIncidents(), loadAvailableWarnings()])
    }
  },
  { immediate: true },
)
</script>

<template>
  <div class="flex flex-col gap-6">
    <Alert v-if="errorBanner" variant="destructive">
      <AlertCircleIcon />
      <AlertTitle>{{ errorBanner.code || '操作失败' }}</AlertTitle>
      <AlertDescription>
        {{ errorBanner.message }}
        <span v-if="errorBanner.traceId" class="ml-2 font-mono text-xs">
          traceId: {{ errorBanner.traceId }}
        </span>
      </AlertDescription>
    </Alert>

    <Alert v-if="successBanner">
      <CheckCircle2Icon />
      <AlertTitle>操作已记录</AlertTitle>
      <AlertDescription>{{ successBanner }}</AlertDescription>
    </Alert>

    <Card v-if="!authStore.isDutyAdmin">
      <CardHeader>
        <CardTitle>事件受理与人工定级</CardTitle>
        <CardDescription>仅授权校区的值班管理员可在 Web 工作台审核上报与确认风险等级</CardDescription>
      </CardHeader>
      <CardContent>
        <Empty>
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <ShieldCheckIcon />
            </EmptyMedia>
            <EmptyTitle>需要值班管理员权限</EmptyTitle>
            <EmptyDescription>
              请先登录具备校区授权的值班管理员模拟账号（如 admin.east / admin.all）。
            </EmptyDescription>
          </EmptyHeader>
          <Button as-child variant="outline" size="sm">
            <RouterLink to="/login">
              <LogInIcon data-icon="inline-start" />
              前往模拟账号登录
            </RouterLink>
          </Button>
        </Empty>
      </CardContent>
    </Card>

    <Tabs v-else v-model="activeTab" class="flex flex-col gap-4">
      <div class="flex flex-wrap items-center justify-between gap-3">
        <TabsList>
          <TabsTrigger value="reports">上报审核队列（{{ reportTotal }}）</TabsTrigger>
          <TabsTrigger value="incidents">已受理事件与定级（{{ incidentTotal }}）</TabsTrigger>
        </TabsList>

        <Button
          variant="outline"
          size="sm"
          :disabled="reportsLoading || incidentsLoading"
          @click="refreshAll"
        >
          <Spinner v-if="reportsLoading || incidentsLoading" data-icon="inline-start" />
          <RefreshCwIcon v-else data-icon="inline-start" />
          刷新队列
        </Button>
      </div>

      <!-- Tab 1: Report Review Queue -->
      <TabsContent value="reports" class="flex flex-col gap-6">
        <Card>
          <CardHeader>
            <CardTitle>授权校区原始上报队列</CardTitle>
            <CardDescription>
              原始上报与受理事件分别计数。可要求补充、不予受理、开立新事件或归入已有未结案事件。
            </CardDescription>
            <CardAction>
              <Select :model-value="reportStatusFilter" @update:model-value="handleReportStatusChange">
                <SelectTrigger class="w-40" size="sm" aria-label="按审核状态筛选">
                  <SelectValue placeholder="审核状态" />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectLabel>审核状态</SelectLabel>
                    <SelectItem value="ALL">全部状态</SelectItem>
                    <SelectItem value="PENDING_REVIEW">待审核</SelectItem>
                    <SelectItem value="NEEDS_INFO">待补充</SelectItem>
                    <SelectItem value="ACCEPTED">已受理</SelectItem>
                    <SelectItem value="DECLINED">不予受理</SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
            </CardAction>
          </CardHeader>
          <CardContent>
            <Empty v-if="!reportsLoading && reportItems.length === 0">
              <EmptyHeader>
                <EmptyMedia variant="icon">
                  <ClipboardListIcon />
                </EmptyMedia>
                <EmptyTitle>当前范围内暂无上报记录</EmptyTitle>
                <EmptyDescription>师生在移动端提交上报后将出现在此处等待审核。</EmptyDescription>
              </EmptyHeader>
            </Empty>

            <Table v-else>
              <TableHeader>
                <TableRow>
                  <TableHead>发生地点与描述</TableHead>
                  <TableHead>校区 / 上报人</TableHead>
                  <TableHead>来源与附件</TableHead>
                  <TableHead>审核状态</TableHead>
                  <TableHead class="text-right">操作</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                <TableRow v-for="item in reportItems" :key="item.reportId">
                  <TableCell>
                    <div class="flex flex-col gap-1">
                      <span class="font-medium">{{ item.location }}</span>
                      <span class="line-clamp-2 text-xs text-muted-foreground">
                        {{ item.description }}
                      </span>
                    </div>
                  </TableCell>
                  <TableCell>
                    <div class="flex flex-col gap-1 text-xs">
                      <Badge variant="outline">{{ item.occurredCampusName }}</Badge>
                      <span>{{ item.reporterName }}</span>
                    </div>
                  </TableCell>
                  <TableCell>
                    <div class="flex flex-col gap-1 text-xs text-muted-foreground">
                      <span v-if="item.sourceNoticeTitle">预警：{{ item.sourceNoticeTitle }}</span>
                      <span v-else>独立初报（无前置预警）</span>
                      <span>附件 {{ item.attachmentCount }} · 补充 {{ item.supplementCount }}</span>
                    </div>
                  </TableCell>
                  <TableCell>
                    <Badge :variant="reportStatusVariant(item.reviewStatus)">
                      {{ reportStatusLabel(item.reviewStatus) }}
                    </Badge>
                  </TableCell>
                  <TableCell class="text-right">
                    <Button
                      size="sm"
                      variant="outline"
                      @click="openReportDetail(item.reportId)"
                    >
                      查看与审核
                    </Button>
                  </TableCell>
                </TableRow>
              </TableBody>
            </Table>
          </CardContent>
        </Card>

        <!-- Selected Report Detail & 4-choice Review Panel -->
        <Card v-if="selectedReport">
          <CardHeader>
            <CardTitle>上报详情与审核办理</CardTitle>
            <CardDescription>
              上报 ID：<span class="font-mono">{{ selectedReport.reportId }}</span> · 版本 v{{
                selectedReport.version
              }}
            </CardDescription>
            <CardAction>
              <Badge :variant="reportStatusVariant(selectedReport.reviewStatus)">
                {{ reportStatusLabel(selectedReport.reviewStatus) }}
              </Badge>
            </CardAction>
          </CardHeader>

          <CardContent class="flex flex-col gap-4">
            <div class="grid gap-3 md:grid-cols-2">
              <div class="flex flex-col gap-1 text-sm">
                <span class="text-xs text-muted-foreground">发生校区与地点</span>
                <span class="font-medium">
                  {{ selectedReport.occurredCampusName }} · {{ selectedReport.location }}
                </span>
              </div>
              <div class="flex flex-col gap-1 text-sm">
                <span class="text-xs text-muted-foreground">上报人 / 提交时间（UTC）</span>
                <span>{{ selectedReport.reporterName }} · {{ selectedReport.submittedAt }}</span>
              </div>
            </div>

            <div class="rounded-lg border p-3 text-sm">
              <div class="mb-1 text-xs font-medium text-muted-foreground">原始现场描述</div>
              <p class="whitespace-pre-wrap">{{ selectedReport.description }}</p>
            </div>

            <div v-if="selectedReport.sourceDelivery" class="rounded-lg border p-3 text-xs">
              来源预警投递：{{ selectedReport.sourceDelivery.title }}（第
              {{ selectedReport.sourceDelivery.seq }} 次投递 ·
              {{ selectedReport.sourceDelivery.noticeKind }}）
            </div>

            <div v-if="selectedReport.attachments.length > 0" class="flex flex-col gap-2">
              <span class="text-xs font-medium text-muted-foreground">初报附件</span>
              <div class="flex flex-wrap gap-2">
                <Button
                  v-for="att in selectedReport.attachments"
                  :key="att.fileId"
                  size="sm"
                  variant="outline"
                  @click="handleDownloadAttachment(att.fileId, att.originalFilename)"
                >
                  <DownloadIcon data-icon="inline-start" />
                  {{ att.originalFilename }}
                </Button>
              </div>
            </div>

            <div v-if="selectedReport.supplements.length > 0" class="flex flex-col gap-2">
              <span class="text-xs font-medium text-muted-foreground">
                本人补充记录（{{ selectedReport.supplements.length }}）
              </span>
              <div
                v-for="sup in selectedReport.supplements"
                :key="sup.supplementId"
                class="flex flex-col gap-2 rounded-lg border p-3 text-sm"
              >
                <div class="flex items-center justify-between text-xs text-muted-foreground">
                  <span>{{ sup.authorName }}</span>
                  <span>{{ sup.createdAt }}</span>
                </div>
                <p v-if="sup.content" class="whitespace-pre-wrap">{{ sup.content }}</p>
                <div v-if="sup.attachments.length > 0" class="flex flex-wrap gap-2">
                  <Button
                    v-for="att in sup.attachments"
                    :key="att.fileId"
                    size="sm"
                    variant="outline"
                    @click="handleDownloadAttachment(att.fileId, att.originalFilename)"
                  >
                    <DownloadIcon data-icon="inline-start" />
                    {{ att.originalFilename }}
                  </Button>
                </div>
              </div>
            </div>

            <div v-if="selectedReport.currentLink" class="rounded-lg border p-3 text-sm">
              <div class="flex items-center justify-between gap-2">
                <span>
                  已归属事件：<span class="font-mono">{{
                    selectedReport.currentLink.incidentId
                  }}</span>
                  （{{ phaseLabel(selectedReport.currentLink.incidentPhase) }} ·
                  {{ riskLabel(selectedReport.currentLink.currentRisk) }}）
                </span>
                <Button
                  size="sm"
                  variant="outline"
                  @click="openLinkedIncident(selectedReport.currentLink.incidentId)"
                >
                  打开关联事件
                </Button>
              </div>
            </div>

            <ReportLinkCorrection
              v-if="selectedReport.currentLink"
              :key="`${selectedReport.reportId}-${selectedReport.version}`"
              :report="selectedReport"
              @changed="handleCorrectionChanged(selectedReport.reportId)"
            />

            <Separator v-if="canReviewSelectedReport" />

            <FieldGroup v-if="canReviewSelectedReport">
              <Field>
                <FieldLabel>审核决定（四选一）</FieldLabel>
                <Select
                  :model-value="reviewDecision"
                  @update:model-value="handleReviewDecisionChange"
                >
                  <SelectTrigger aria-label="选择审核决定">
                    <SelectValue placeholder="请选择审核决定" />
                  </SelectTrigger>
                  <SelectContent>
                    <SelectGroup>
                      <SelectLabel>审核动作</SelectLabel>
                      <SelectItem value="ACCEPT_NEW_INCIDENT">开立新事件受理（可待定级）</SelectItem>
                      <SelectItem value="MERGE_INTO_INCIDENT">归入已有同校区未结案事件</SelectItem>
                      <SelectItem value="REQUEST_INFO">要求上报人补充信息</SelectItem>
                      <SelectItem value="DECLINE">不予受理（仅计上报量）</SelectItem>
                    </SelectGroup>
                  </SelectContent>
                </Select>
              </Field>

              <Field
                v-if="
                  reviewDecision === 'ACCEPT_NEW_INCIDENT' &&
                  selectedReport.sourceDelivery?.noticeKind === 'WARNING'
                "
                orientation="horizontal"
              >
                <FieldContent>
                  <FieldLabel>受理时沿用来源预警作为初始主预警</FieldLabel>
                  <FieldDescription>
                    后续仍可在事件详情页核实、变更或清除主预警，不改变原上报来源。
                  </FieldDescription>
                </FieldContent>
                <Switch v-model="adoptSourceWarning" />
              </Field>

              <Field v-if="reviewDecision === 'MERGE_INTO_INCIDENT'">
                <FieldLabel>目标未结案事件（同校区）</FieldLabel>
                <Select
                  :model-value="mergeTargetIncidentId"
                  @update:model-value="handleMergeTargetChange"
                >
                  <SelectTrigger aria-label="选择归入目标事件">
                    <SelectValue placeholder="请选择同校区未结案事件" />
                  </SelectTrigger>
                  <SelectContent>
                    <SelectGroup>
                      <SelectLabel>同校区未结案事件</SelectLabel>
                      <SelectItem
                        v-for="inc in mergeableIncidentsForSelectedReport"
                        :key="inc.incidentId"
                        :value="inc.incidentId"
                      >
                        {{ inc.locationSummary || inc.incidentId.slice(0, 8) }}（已归并
                        {{ inc.reportCount }} 份 · {{ riskLabel(inc.currentRisk) }}）
                      </SelectItem>
                    </SelectGroup>
                  </SelectContent>
                </Select>
              </Field>

              <Field>
                <FieldLabel for="review-reason">审核说明 / 理由</FieldLabel>
                <Textarea
                  id="review-reason"
                  v-model="reviewReason"
                  placeholder="要求补充或不予受理时必填；开新案/归并时可记录核实理由"
                />
              </Field>
            </FieldGroup>
          </CardContent>

          <CardFooter v-if="canReviewSelectedReport" class="justify-end gap-2">
            <Button :disabled="reviewBusy || reportDetailLoading" @click="handleSubmitReview">
              <Spinner v-if="reviewBusy" data-icon="inline-start" />
              <GitMergeIcon v-else data-icon="inline-start" />
              提交审核决定
            </Button>
          </CardFooter>
        </Card>
      </TabsContent>

      <!-- Tab 2: Incidents & Human-Confirmed Risk Grading -->
      <TabsContent value="incidents" class="flex flex-col gap-6">
        <Card>
          <CardHeader>
            <CardTitle>已受理事件列表</CardTitle>
            <CardDescription>
              展示授权校区内的受理事件；风险等级在受理初期可为“待定级”，定级与调级须经人工确认。
            </CardDescription>
            <CardAction>
              <div class="flex flex-wrap gap-2">
                <Select
                  :model-value="incidentPhaseFilter"
                  @update:model-value="handleIncidentPhaseChange"
                >
                  <SelectTrigger class="w-32" size="sm" aria-label="按事件阶段筛选">
                    <SelectValue placeholder="阶段" />
                  </SelectTrigger>
                  <SelectContent>
                    <SelectGroup>
                      <SelectLabel>事件阶段</SelectLabel>
                      <SelectItem value="ALL">全部阶段</SelectItem>
                      <SelectItem value="ACCEPTED">已受理</SelectItem>
                      <SelectItem value="IN_PROGRESS">处置中</SelectItem>
                      <SelectItem value="CLOSED">已结案</SelectItem>
                    </SelectGroup>
                  </SelectContent>
                </Select>

                <Select
                  :model-value="incidentRiskFilter"
                  @update:model-value="handleIncidentRiskChange"
                >
                  <SelectTrigger class="w-32" size="sm" aria-label="按风险等级筛选">
                    <SelectValue placeholder="风险等级" />
                  </SelectTrigger>
                  <SelectContent>
                    <SelectGroup>
                      <SelectLabel>风险等级</SelectLabel>
                      <SelectItem value="ALL">全部等级</SelectItem>
                      <SelectItem value="UNSET">待定级</SelectItem>
                      <SelectItem value="LOW">低风险</SelectItem>
                      <SelectItem value="MEDIUM">中风险</SelectItem>
                      <SelectItem value="HIGH">高风险</SelectItem>
                    </SelectGroup>
                  </SelectContent>
                </Select>
              </div>
            </CardAction>
          </CardHeader>

          <CardContent>
            <Empty v-if="!incidentsLoading && incidentItems.length === 0">
              <EmptyHeader>
                <EmptyMedia variant="icon">
                  <ShieldAlertIcon />
                </EmptyMedia>
                <EmptyTitle>当前范围内暂无已受理事件</EmptyTitle>
                <EmptyDescription>在“上报审核队列”中受理上报后将生成对应事件。</EmptyDescription>
              </EmptyHeader>
            </Empty>

            <Table v-else>
              <TableHeader>
                <TableRow>
                  <TableHead>现场位置摘要</TableHead>
                  <TableHead>校区 / 阶段</TableHead>
                  <TableHead>风险等级</TableHead>
                  <TableHead>归并上报 / 决定</TableHead>
                  <TableHead>主预警</TableHead>
                  <TableHead class="text-right">操作</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                <TableRow v-for="inc in incidentItems" :key="inc.incidentId">
                  <TableCell>
                    <div class="flex flex-col gap-1">
                      <span class="font-medium">{{ inc.locationSummary || '未填写位置摘要' }}</span>
                      <span class="font-mono text-xs text-muted-foreground">
                        {{ inc.incidentId.slice(0, 8) }} · v{{ inc.version }}
                      </span>
                    </div>
                  </TableCell>
                  <TableCell>
                    <div class="flex flex-col gap-1">
                      <Badge variant="outline">{{ inc.campusName }}</Badge>
                      <Badge variant="secondary">{{ phaseLabel(inc.phase) }}</Badge>
                    </div>
                  </TableCell>
                  <TableCell>
                    <Badge :variant="riskVariant(inc.currentRisk)">
                      {{ riskLabel(inc.currentRisk) }}
                    </Badge>
                  </TableCell>
                  <TableCell class="text-xs text-muted-foreground">
                    {{ inc.reportCount }} 份上报 · {{ inc.riskDecisionCount }} 次定级记录
                  </TableCell>
                  <TableCell class="text-xs">
                    {{ inc.primaryWarningTitle || '无主预警' }}
                  </TableCell>
                  <TableCell class="text-right">
                    <Button size="sm" variant="outline" @click="openIncidentDetail(inc.incidentId)">
                      详情与定级
                    </Button>
                  </TableCell>
                </TableRow>
              </TableBody>
            </Table>
          </CardContent>
        </Card>

        <!-- Incident Detail, Primary Warning & 2-step Confirmed Risk Decision -->
        <Card v-if="selectedIncident">
          <CardHeader>
            <CardTitle>
              事件详情：{{ selectedIncident.locationSummary || selectedIncident.incidentId }}
            </CardTitle>
            <CardDescription>
              {{ selectedIncident.campusName }} · 版本 v{{ selectedIncident.version }} · 受理时间
              {{ selectedIncident.acceptedAt }} · 首报时间
              {{ selectedIncident.firstReportedAt || '无' }}
            </CardDescription>
            <CardAction>
              <div class="flex items-center gap-2">
                <Badge variant="secondary">{{ phaseLabel(selectedIncident.phase) }}</Badge>
                <Badge :variant="riskVariant(selectedIncident.currentRisk)">
                  {{ riskLabel(selectedIncident.currentRisk) }}
                </Badge>
              </div>
            </CardAction>
          </CardHeader>

          <CardContent class="flex flex-col gap-6">
            <!-- Linked Reports Context -->
            <div class="flex flex-col gap-3">
              <h3 class="text-sm font-semibold">
                已归并的原始上报上下文（{{ selectedIncident.linkedReports.length }} 份）
              </h3>
              <div
                v-for="lr in selectedIncident.linkedReports"
                :key="lr.reportId"
                class="flex flex-col gap-2 rounded-lg border p-3 text-sm"
              >
                <div class="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
                  <span class="font-medium text-foreground">
                    {{ lr.reporterName }} · {{ lr.location }}
                  </span>
                  <span>提交 {{ lr.submittedAt }} · 归入 {{ lr.linkedAt }}</span>
                </div>
                <p class="whitespace-pre-wrap">{{ lr.description }}</p>
                <div v-if="lr.sourceNoticeTitle" class="text-xs text-muted-foreground">
                  原上报预警来源（只读留痕）：{{ lr.sourceNoticeTitle }}
                </div>
                <div v-if="lr.attachments.length > 0" class="flex flex-wrap gap-2">
                  <Button
                    v-for="att in lr.attachments"
                    :key="att.fileId"
                    size="sm"
                    variant="outline"
                    @click="handleDownloadAttachment(att.fileId, att.originalFilename)"
                  >
                    <DownloadIcon data-icon="inline-start" />
                    {{ att.originalFilename }}
                  </Button>
                </div>
                <div v-if="lr.supplements.length > 0" class="flex flex-col gap-1 border-t pt-2 text-xs">
                  <span class="font-medium text-muted-foreground">补充记录：</span>
                  <div v-for="sup in lr.supplements" :key="sup.supplementId">
                    [{{ sup.createdAt }}] {{ sup.content || '（补充附件）' }}
                  </div>
                </div>
              </div>
            </div>

            <Separator />

            <!-- Primary Warning Verification -->
            <div class="flex flex-col gap-3">
              <h3 class="text-sm font-semibold">唯一主预警核定</h3>
              <FieldGroup>
                <Field>
                  <FieldLabel>关联主预警（每件事件至多一条 WARNING 通知）</FieldLabel>
                  <Select
                    :model-value="primaryWarningSelection"
                    @update:model-value="handlePrimaryWarningSelect"
                  >
                    <SelectTrigger aria-label="选择主预警">
                      <SelectValue placeholder="无主预警" />
                    </SelectTrigger>
                    <SelectContent>
                      <SelectGroup>
                        <SelectLabel>授权校区预警通知</SelectLabel>
                        <SelectItem value="NONE">无主预警（独立事件 / 清除主预警）</SelectItem>
                        <SelectItem
                          v-for="warn in availableWarnings"
                          :key="warn.noticeId"
                          :value="warn.noticeId"
                        >
                          {{ warn.title }}（{{ warn.firstPublishedAt }}）
                        </SelectItem>
                      </SelectGroup>
                    </SelectContent>
                  </Select>
                </Field>
                <Field>
                  <FieldLabel for="pw-reason">核定说明（选填）</FieldLabel>
                  <Input
                    id="pw-reason"
                    v-model="primaryWarningReason"
                    placeholder="记录核实主预警关联或清除原因"
                  />
                </Field>
              </FieldGroup>
              <div>
                <Button
                  size="sm"
                  variant="outline"
                  :disabled="primaryWarningBusy || selectedIncident.phase === 'CLOSED'"
                  @click="handleSavePrimaryWarning"
                >
                  <Spinner v-if="primaryWarningBusy" data-icon="inline-start" />
                  保存主预警核定
                </Button>
              </div>
            </div>

            <Separator />

            <!-- 2-step Human-Confirmed Risk Grading / Re-grading -->
            <div class="flex flex-col gap-4">
              <div class="flex flex-col gap-1">
                <h3 class="text-sm font-semibold">
                  {{ selectedIncident.currentRisk ? '人工风险调级（追加新决定）' : '人工风险定级' }}
                </h3>
                <p class="text-xs text-muted-foreground">
                  先拟定定级草案并生成人工确认凭据（此时不改变事件风险等级），再凭确认凭据正式提交。事件版本变化时旧凭据自动失效。
                </p>
              </div>

              <FieldGroup>
                <Field>
                  <FieldLabel>目标风险等级</FieldLabel>
                  <Select :model-value="riskLevelInput" @update:model-value="handleRiskLevelSelect">
                    <SelectTrigger aria-label="选择风险等级">
                      <SelectValue placeholder="请选择风险等级" />
                    </SelectTrigger>
                    <SelectContent>
                      <SelectGroup>
                        <SelectLabel>风险等级枚举</SelectLabel>
                        <SelectItem value="LOW">LOW（低风险）</SelectItem>
                        <SelectItem value="MEDIUM">MEDIUM（中风险）</SelectItem>
                        <SelectItem value="HIGH">HIGH（高风险）</SelectItem>
                      </SelectGroup>
                    </SelectContent>
                  </Select>
                </Field>

                <Field>
                  <FieldLabel for="risk-facts">现场核实事实（必填）</FieldLabel>
                  <Textarea
                    id="risk-facts"
                    v-model="riskFactsInput"
                    placeholder="记录核实后的积水深度、影响范围或烟感排查结果"
                  />
                </Field>

                <Field>
                  <FieldLabel for="risk-reason">定级 / 调级理由（必填）</FieldLabel>
                  <Textarea
                    id="risk-reason"
                    v-model="riskReasonInput"
                    placeholder="说明为何定为此等级（预警颜色不等同于事件风险等级）"
                  />
                </Field>

                <div class="grid gap-3 md:grid-cols-3">
                  <Field>
                    <FieldLabel for="risk-clause-key">条款编号（选填）</FieldLabel>
                    <Input id="risk-clause-key" v-model="riskClauseKeyInput" placeholder="如 ART-2" />
                  </Field>
                  <Field>
                    <FieldLabel for="risk-locator">条款定位（选填）</FieldLabel>
                    <Input
                      id="risk-locator"
                      v-model="riskLocatorInput"
                      placeholder="如 第2章 > 第2条"
                    />
                  </Field>
                  <Field>
                    <FieldLabel for="risk-source-title">依据预案名称（选填）</FieldLabel>
                    <Input
                      id="risk-source-title"
                      v-model="riskSourceTitleInput"
                      placeholder="如 东校区暴雨防汛应急预案"
                    />
                  </Field>
                </div>
              </FieldGroup>

              <div class="flex flex-wrap items-center gap-3">
                <Button
                  variant="outline"
                  :disabled="riskBusy || selectedIncident.phase === 'CLOSED'"
                  @click="handlePrepareAndConfirmRisk"
                >
                  <Spinner v-if="riskBusy" data-icon="inline-start" />
                  <ShieldCheckIcon v-else data-icon="inline-start" />
                  1. 拟稿并生成人工确认凭据
                </Button>

                <Button
                  v-if="riskConfirmation"
                  :disabled="riskBusy"
                  @click="handleExecuteRiskDecision"
                >
                  <Spinner v-if="riskBusy" data-icon="inline-start" />
                  <CheckCircle2Icon v-else data-icon="inline-start" />
                  2. 凭确认凭据正式执行定级
                </Button>
              </div>

              <Alert v-if="riskConfirmation">
                <ShieldCheckIcon />
                <AlertTitle>
                  待执行人工确认凭据：{{ riskConfirmation.confirmationId.slice(0, 8) }}（状态：{{
                    riskConfirmation.status
                  }}）
                </AlertTitle>
                <AlertDescription>
                  已锁定事件版本 v{{ riskConfirmation.expectedTargetVersion }}，目标等级：{{
                    riskLabel(riskConfirmation.reviewedSnapshot.payload.newRisk)
                  }}。点击“正式执行定级”后才会写入风险决定记录。
                </AlertDescription>
              </Alert>
            </div>

            <Separator />

            <!-- Append-only Risk Decisions Audit History -->
            <div class="flex flex-col gap-3">
              <h3 class="text-sm font-semibold">
                历次风险定级与调级记录（{{ selectedIncident.riskDecisions.length }} 条）
              </h3>
              <Empty v-if="selectedIncident.riskDecisions.length === 0">
                <EmptyHeader>
                  <EmptyTitle>尚未进行人工风险定级</EmptyTitle>
                  <EmptyDescription>当前事件处于“待定级”状态，可先核实情况再人工定级。</EmptyDescription>
                </EmptyHeader>
              </Empty>
              <Table v-else>
                <TableHeader>
                  <TableRow>
                    <TableHead>等级变化</TableHead>
                    <TableHead>管理员 / 时间</TableHead>
                    <TableHead>核实事实与理由</TableHead>
                    <TableHead>确认凭据</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  <TableRow
                    v-for="dec in selectedIncident.riskDecisions"
                    :key="dec.decisionId"
                  >
                    <TableCell>
                      <div class="flex items-center gap-1">
                        <Badge :variant="riskVariant(dec.previousRisk)">
                          {{ riskLabel(dec.previousRisk) }}
                        </Badge>
                        <span>→</span>
                        <Badge :variant="riskVariant(dec.newRisk)">
                          {{ riskLabel(dec.newRisk) }}
                        </Badge>
                      </div>
                    </TableCell>
                    <TableCell class="text-xs">
                      <div class="flex flex-col gap-1">
                        <span class="font-medium">{{ dec.decidedByName }}</span>
                        <span class="text-muted-foreground">{{ dec.decidedAt }}</span>
                      </div>
                    </TableCell>
                    <TableCell class="text-xs">
                      <div class="flex flex-col gap-1">
                        <span>事实：{{ dec.facts }}</span>
                        <span class="text-muted-foreground">理由：{{ dec.reason }}</span>
                      </div>
                    </TableCell>
                    <TableCell class="font-mono text-xs">
                      {{ dec.confirmationId.slice(0, 8) }}
                    </TableCell>
                  </TableRow>
                </TableBody>
              </Table>
            </div>
          </CardContent>
        </Card>
      </TabsContent>
    </Tabs>
  </div>
</template>
