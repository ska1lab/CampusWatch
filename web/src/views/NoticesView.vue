<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import {
  AlertCircleIcon,
  BellRingIcon,
  CheckCircle2Icon,
  ClipboardCheckIcon,
  FilePlus2Icon,
  LogInIcon,
  RefreshCwIcon,
  SendIcon,
  ShieldCheckIcon,
  UsersIcon,
} from '@lucide/vue'
import type { ActorRole } from '@/api/auth'
import { ApiError } from '@/api/http'
import {
  addDraftRevision,
  confirmActionDraft,
  createActionDraft,
  fetchDeliveryRecipients,
  fetchNoticeDeliveries,
  fetchNotices,
  generateIdempotencyKey,
  getActionDraft,
  getConfirmation,
  publishNoticeDelivery,
  type ActionConfirmationResponse,
  type ActionDraftResponse,
  type DeliveryRecipientsResponse,
  type NoticeDeliveriesResponse,
  type NoticeKind,
  type NoticeDraftPayload,
  type DeliveryKind,
  type NoticeListItem,
  type PublishNoticeDeliveryResponse,
  type RecipientReceiptFilter,
} from '@/api/notices'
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
  FieldContent,
  FieldDescription,
  FieldError,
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

const ROLE_OPTIONS: Array<{ value: ActorRole; label: string; description: string }> = [
  { value: 'STUDENT_STAFF', label: '师生用户', description: '接收预警、上报现场与查询进展' },
  { value: 'RESPONDER', label: '处置人员', description: '接收应急通知与协同任务' },
  { value: 'DUTY_ADMIN', label: '值班管理员', description: '接收跨岗位值班同步通知' },
]

const authStore = useAuthStore()

const activeTab = ref<'compose' | 'published'>('compose')

// Draft form state
const noticeKind = ref<NoticeKind>('WARNING')
const title = ref('东校区暴雨黄色预警')
const body = ref(
  '预计未来 2 小时东校区将出现强降雨，东门地下通道易发生积水。请师生远离低洼路段，如发现积水请及时上报。',
)
const editReason = ref('值班管理员手工拟稿')
const selectedCampusIds = ref<string[]>([])
const selectedRoles = ref<ActorRole[]>(['STUDENT_STAFF', 'RESPONDER'])
const needsAck = ref(true)
const correctionTarget = ref<{
  noticeId: string
  version: number
  kind: Exclude<DeliveryKind, 'INITIAL'>
} | null>(null)
const formValidationError = ref<string | null>(null)

// Draft -> Confirm -> Publish state
const draft = ref<ActionDraftResponse | null>(null)
const confirmation = ref<ActionConfirmationResponse | null>(null)
const publishResult = ref<PublishNoticeDeliveryResponse | null>(null)
const publishIdempotencyKey = ref<string | null>(null)
const composeBusy = ref(false)
const composeError = ref<string | null>(null)
const composeSuccess = ref<string | null>(null)

// Published notices & receipts state
const notices = ref<NoticeListItem[]>([])
const noticesLoading = ref(false)
const noticesError = ref<string | null>(null)
const noticeKindFilter = ref<'ALL' | NoticeKind>('ALL')

const selectedNoticeId = ref<string | null>(null)
const noticeDeliveries = ref<NoticeDeliveriesResponse | null>(null)
const selectedDeliveryId = ref<string | null>(null)
const deliveryRecipients = ref<DeliveryRecipientsResponse | null>(null)
const recipientStatusFilter = ref<RecipientReceiptFilter>('ALL')
const detailLoading = ref(false)
const detailError = ref<string | null>(null)

const hasStaleConfirmation = computed(() => confirmation.value?.status === 'STALE')
const canConfirm = computed(() => {
  if (!draft.value || composeBusy.value) {
    return false
  }
  return draft.value.status !== 'EXECUTED' && draft.value.audiencePreview.totalCount > 0
})
const canPublish = computed(() => {
  if (!draft.value || !confirmation.value || composeBusy.value) {
    return false
  }
  return confirmation.value.status === 'PENDING' || confirmation.value.status === 'EXECUTED'
})

function formatRoleLabel(role: ActorRole): string {
  switch (role) {
    case 'STUDENT_STAFF':
      return '师生用户'
    case 'RESPONDER':
      return '处置人员'
    case 'DUTY_ADMIN':
      return '值班管理员'
  }
}

function formatKindLabel(kind: NoticeKind): string {
  return kind === 'WARNING' ? '预警' : '普通通知'
}

function formatErrorMessage(error: unknown, fallback: string): string {
  if (error instanceof ApiError) {
    return error.code ? `[${error.code}] ${error.message}` : error.message
  }
  if (error instanceof Error) {
    return error.message
  }
  return fallback
}

function syncDefaultCampuses() {
  if (!authStore.isDutyAdmin) {
    selectedCampusIds.value = []
    return
  }
  const authorizedIds = authStore.availableCampuses.map((c) => c.id)
  if (selectedCampusIds.value.length === 0 && authorizedIds.length > 0) {
    selectedCampusIds.value = [authorizedIds[0]!]
  } else {
    selectedCampusIds.value = selectedCampusIds.value.filter((id) => authorizedIds.includes(id))
  }
}

function toggleCampus(campusId: string, checked: boolean | 'indeterminate') {
  const isChecked = checked === true
  if (isChecked) {
    if (!selectedCampusIds.value.includes(campusId)) {
      selectedCampusIds.value = [...selectedCampusIds.value, campusId]
    }
  } else {
    selectedCampusIds.value = selectedCampusIds.value.filter((id) => id !== campusId)
  }
}

function toggleRole(role: ActorRole, checked: boolean | 'indeterminate') {
  const isChecked = checked === true
  if (isChecked) {
    if (!selectedRoles.value.includes(role)) {
      selectedRoles.value = [...selectedRoles.value, role]
    }
  } else {
    selectedRoles.value = selectedRoles.value.filter((item) => item !== role)
  }
}

function resetDraftWorkspace() {
  correctionTarget.value = null
  draft.value = null
  confirmation.value = null
  publishResult.value = null
  publishIdempotencyKey.value = null
  composeError.value = null
  composeSuccess.value = null
  formValidationError.value = null
  editReason.value = '值班管理员手工拟稿'
  syncDefaultCampuses()
}

function validateForm(): boolean {
  formValidationError.value = null
  if (!title.value.trim()) {
    formValidationError.value = '请填写通知标题'
    return false
  }
  if (!body.value.trim()) {
    formValidationError.value = '请填写通知正文'
    return false
  }
  if (selectedCampusIds.value.length === 0) {
    formValidationError.value = '请至少选择一个已授权目标校区'
    return false
  }
  if (selectedRoles.value.length === 0) {
    formValidationError.value = '请至少选择一个目标角色'
    return false
  }
  return true
}

async function handleSaveDraftOrRevision() {
  if (!validateForm()) {
    return
  }
  composeBusy.value = true
  composeError.value = null
  composeSuccess.value = null
  try {
    const payload: NoticeDraftPayload = {
      noticeKind: noticeKind.value,
      deliveryKind: correctionTarget.value?.kind ?? 'INITIAL',
      title: title.value.trim(),
      body: body.value.trim(),
      campusIds: [...selectedCampusIds.value],
      targetRoles: [...selectedRoles.value],
      needsAck: needsAck.value,
    }
    if (!draft.value || draft.value.status === 'EXECUTED') {
      const created = await createActionDraft(
        {
          actionType: 'PUBLISH_NOTICE',
          ...(correctionTarget.value ? { targetRef: correctionTarget.value.noticeId } : {}),
          payload,
          editReason: editReason.value.trim() || undefined,
        },
        generateIdempotencyKey('draft'),
      )
      draft.value = created
      confirmation.value = null
      publishResult.value = null
      publishIdempotencyKey.value = null
      composeSuccess.value = `已生成草案 v${created.currentRevisionNo} 并预览 ${created.audiencePreview.totalCount} 名去重收件人（尚未正式投递）`
    } else {
      const updated = await addDraftRevision(draft.value.draftId, {
        expectedRevisionNo: draft.value.currentRevisionNo,
        editReason: editReason.value.trim() || '管理员核对修改',
        payload,
      })
      draft.value = updated
      confirmation.value = null
      publishResult.value = null
      publishIdempotencyKey.value = null
      composeSuccess.value = `已追加草案修订 v${updated.currentRevisionNo}（保留全部历史稿件，需重新确认）`
    }
  } catch (error) {
    composeError.value = formatErrorMessage(error, '保存草案失败')
  } finally {
    composeBusy.value = false
  }
}

async function handleRefreshDraftPreview() {
  if (!draft.value) {
    return
  }
  composeBusy.value = true
  composeError.value = null
  try {
    const refreshed = await getActionDraft(draft.value.draftId)
    draft.value = refreshed
    if (refreshed.latestConfirmation) {
      confirmation.value = refreshed.latestConfirmation
    }
    composeSuccess.value = `已刷新实时名单：当前匹配 ${refreshed.audiencePreview.totalCount} 名启用中的收件人`
  } catch (error) {
    composeError.value = formatErrorMessage(error, '刷新草案预览失败')
  } finally {
    composeBusy.value = false
  }
}

async function handleConfirmDraft() {
  if (!draft.value) {
    return
  }
  composeBusy.value = true
  composeError.value = null
  composeSuccess.value = null
  try {
    const confirmed = await confirmActionDraft(
      draft.value.draftId,
      {
        revisionNo: draft.value.currentRevisionNo,
        expectedTargetVersion: correctionTarget.value?.version ?? 0,
        reviewedAudienceDigest: draft.value.audiencePreview.audienceDigest,
      },
      generateIdempotencyKey('confirm'),
    )
    confirmation.value = confirmed
    publishIdempotencyKey.value = generateIdempotencyKey('publish')
    draft.value = await getActionDraft(draft.value.draftId)
    composeSuccess.value = `已生成人工确认凭据（v${confirmed.revisionNo}），此时仍未正式投递，点击下方按钮执行发布`
  } catch (error) {
    composeError.value = formatErrorMessage(error, '生成人工确认凭据失败')
  } finally {
    composeBusy.value = false
  }
}

async function handleVerifyConfirmation() {
  if (!confirmation.value) {
    return
  }
  composeBusy.value = true
  composeError.value = null
  try {
    const latest = await getConfirmation(confirmation.value.confirmationId)
    confirmation.value = latest
    composeSuccess.value =
      latest.status === 'EXECUTED'
        ? `已核实：该确认凭据已执行（回执 ID: ${latest.receipt?.receiptId ?? '-'}）`
        : latest.status === 'STALE'
          ? `确认凭据已失效（原因：${latest.staleReasons.join(', ')}）`
          : '确认凭据当前有效，待执行发布'
  } catch (error) {
    composeError.value = formatErrorMessage(error, '查询确认回执失败')
  } finally {
    composeBusy.value = false
  }
}

async function handlePublishNotice() {
  if (!draft.value || !confirmation.value) {
    return
  }
  composeBusy.value = true
  composeError.value = null
  composeSuccess.value = null
  try {
    if (!publishIdempotencyKey.value) {
      publishIdempotencyKey.value = generateIdempotencyKey('publish')
    }
    const response = await publishNoticeDelivery(
      draft.value.targetRef,
      {
        deliveryKind: draft.value.currentPayload.deliveryKind,
        confirmationId: confirmation.value.confirmationId,
        expectedNoticeVersion: confirmation.value.expectedTargetVersion,
      },
      publishIdempotencyKey.value,
    )
    publishResult.value = response
    confirmation.value = await getConfirmation(confirmation.value.confirmationId)
    draft.value = await getActionDraft(draft.value.draftId)
    composeSuccess.value = response.replayed
      ? `幂等重放成功：沿用已有投递与回执（${response.receiptId}），未重复投递`
      : `正式发布成功：已投递给 ${response.delivery.totalRecipients} 名收件人，唯一回执 ${response.receiptId}`
    await loadNotices()
  } catch (error) {
    composeError.value = formatErrorMessage(error, '正式发布失败')
    if (confirmation.value) {
      try {
        confirmation.value = await getConfirmation(confirmation.value.confirmationId)
      } catch {
        // Ignore follow-up lookup failure
      }
    }
  } finally {
    composeBusy.value = false
  }
}

async function loadNotices() {
  if (!authStore.isDutyAdmin) {
    notices.value = []
    return
  }
  noticesLoading.value = true
  noticesError.value = null
  try {
    const campusId =
      authStore.selectedCampusId !== ALL_CAMPUSES_SCOPE ? authStore.selectedCampusId : undefined
    const kind = noticeKindFilter.value === 'ALL' ? undefined : noticeKindFilter.value
    const response = await fetchNotices({ campusId, kind, page: 1, size: 20 })
    notices.value = response.items
    if (
      selectedNoticeId.value &&
      !response.items.some((item) => item.noticeId === selectedNoticeId.value)
    ) {
      selectedNoticeId.value = null
      noticeDeliveries.value = null
      selectedDeliveryId.value = null
      deliveryRecipients.value = null
    }
  } catch (error) {
    noticesError.value = formatErrorMessage(error, '加载通知列表失败')
  } finally {
    noticesLoading.value = false
  }
}

async function openNoticeDetail(noticeId: string, preferredDeliveryId?: string) {
  selectedNoticeId.value = noticeId
  detailLoading.value = true
  detailError.value = null
  try {
    const deliveriesResp = await fetchNoticeDeliveries(noticeId)
    noticeDeliveries.value = deliveriesResp
    const targetDeliveryId =
      preferredDeliveryId ?? deliveriesResp.items[0]?.deliveryId ?? null
    selectedDeliveryId.value = targetDeliveryId
    if (targetDeliveryId) {
      await loadDeliveryRecipients(noticeId, targetDeliveryId)
    } else {
      deliveryRecipients.value = null
    }
  } catch (error) {
    detailError.value = formatErrorMessage(error, '加载投递版本与回执失败')
  } finally {
    detailLoading.value = false
  }
}

function startCorrection(kind: Exclude<DeliveryKind, 'INITIAL'>) {
  const history = noticeDeliveries.value
  const initial = history?.items.find((item) => item.kind === 'INITIAL')
  const latest = history?.items[0]
  if (!history || !initial || !latest) return
  resetDraftWorkspace()
  correctionTarget.value = {
    noticeId: history.notice.noticeId,
    version: history.notice.version,
    kind,
  }
  noticeKind.value = history.notice.kind
  selectedCampusIds.value = [...initial.campusIds]
  selectedRoles.value = [...initial.targetRoles]
  title.value = `${history.notice.title.slice(0, 190)}${kind === 'CORRECTION' ? '（更正）' : '（撤回）'}`
  body.value = ''
  editReason.value = kind === 'CORRECTION' ? '更正通知' : '撤回通知'
  needsAck.value = true
  activeTab.value = 'compose'
}

async function loadDeliveryRecipients(noticeId: string, deliveryId: string) {
  detailLoading.value = true
  detailError.value = null
  try {
    const campusId =
      authStore.selectedCampusId !== ALL_CAMPUSES_SCOPE ? authStore.selectedCampusId : undefined
    deliveryRecipients.value = await fetchDeliveryRecipients(noticeId, deliveryId, {
      campusId,
      status: recipientStatusFilter.value,
      page: 1,
      size: 50,
    })
  } catch (error) {
    detailError.value = formatErrorMessage(error, '加载收件人回执明细失败')
  } finally {
    detailLoading.value = false
  }
}

function selectDelivery(noticeId: string, deliveryId: string) {
  selectedDeliveryId.value = deliveryId
  void loadDeliveryRecipients(noticeId, deliveryId)
}

async function jumpToPublishedReceipts() {
  if (!publishResult.value) {
    return
  }
  activeTab.value = 'published'
  await loadNotices()
  await openNoticeDetail(
    publishResult.value.notice.noticeId,
    publishResult.value.delivery.deliveryId,
  )
}

function handleNoticeKindChange(value: unknown) {
  if (value === 'WARNING' || value === 'GENERAL') {
    noticeKind.value = value
  }
}

function handleKindFilterChange(value: unknown) {
  if (value === 'ALL' || value === 'WARNING' || value === 'GENERAL') {
    noticeKindFilter.value = value
    void loadNotices()
  }
}

function handleRecipientFilterChange(value: unknown) {
  if (
    value === 'ALL' ||
    value === 'UNREAD' ||
    value === 'READ_UNACKED' ||
    value === 'ACKNOWLEDGED'
  ) {
    recipientStatusFilter.value = value
    if (selectedNoticeId.value && selectedDeliveryId.value) {
      void loadDeliveryRecipients(selectedNoticeId.value, selectedDeliveryId.value)
    }
  }
}

watch(
  () => [authStore.isDutyAdmin, authStore.availableCampuses, authStore.selectedCampusId] as const,
  () => {
    syncDefaultCampuses()
    if (authStore.isDutyAdmin) {
      void loadNotices()
    }
  },
  { immediate: true },
)

onMounted(() => {
  syncDefaultCampuses()
  if (authStore.isDutyAdmin) {
    void loadNotices()
  }
})
</script>

<template>
  <section class="flex flex-col gap-6">
    <div class="flex flex-col gap-1">
      <h2 class="text-2xl font-semibold tracking-tight">预警与定向通知</h2>
      <p class="text-sm text-muted-foreground">
        按授权校区与目标角色取交集预览去重收件名单，经人工确认后正式投递，并逐人跟踪已读与主动收悉回执。
      </p>
    </div>

    <Alert v-if="!authStore.isAuthenticated" variant="default">
      <AlertCircleIcon />
      <AlertTitle>请先登录值班管理员账号</AlertTitle>
      <AlertDescription class="flex flex-col gap-3">
        <span>发布定向通知与查看收件回执需要值班管理员（DUTY_ADMIN）有效 Bearer 会话。</span>
        <div>
          <Button as-child size="sm">
            <RouterLink to="/login">
              <LogInIcon data-icon="inline-start" />
              前往模拟账号登录
            </RouterLink>
          </Button>
        </div>
      </AlertDescription>
    </Alert>

    <Alert v-else-if="!authStore.isDutyAdmin" variant="destructive">
      <AlertCircleIcon />
      <AlertTitle>当前角色无权发布定向通知</AlertTitle>
      <AlertDescription>
        当前账号为 {{ authStore.actor?.displayName }}，请切换值班管理员账号（如 admin.all /
        admin.east）操作，或前往移动端个人消息中心查收通知并确认收悉。
      </AlertDescription>
    </Alert>

    <Tabs v-else v-model="activeTab" class="flex flex-col gap-4">
      <TabsList class="w-fit">
        <TabsTrigger value="compose">人工拟稿与确认发布</TabsTrigger>
        <TabsTrigger value="published">已发布通知与每人回执</TabsTrigger>
      </TabsList>

      <TabsContent value="compose" class="flex flex-col gap-6">
        <Alert v-if="composeError" variant="destructive">
          <AlertCircleIcon />
          <AlertTitle>操作未完成</AlertTitle>
          <AlertDescription>{{ composeError }}</AlertDescription>
        </Alert>

        <Alert v-if="composeSuccess">
          <CheckCircle2Icon />
          <AlertTitle>处理结果</AlertTitle>
          <AlertDescription>{{ composeSuccess }}</AlertDescription>
        </Alert>

        <Alert v-if="correctionTarget">
          <AlertTitle>{{
            correctionTarget.kind === 'CORRECTION' ? '更正通知' : '撤回通知'
          }}</AlertTitle>
          <AlertDescription
            >本次沿用首次投递名单；请在正文说明变更，并重新核对与确认。</AlertDescription
          >
        </Alert>

        <div class="grid grid-cols-1 gap-6 xl:grid-cols-2">
          <!-- Left: Manual Draft & Revision Form -->
          <Card>
            <CardHeader>
              <CardTitle class="flex items-center gap-2">
                <FilePlus2Icon class="size-4 text-muted-foreground" />
                <span>步骤 1：拟定通知正文与受众范围</span>
              </CardTitle>
              <CardDescription>
                修订按版本追加留痕，不覆盖旧稿；未执行正式发布前，收件人消息中心不会产生任何记录。
              </CardDescription>
              <CardAction v-if="draft">
                <Badge variant="secondary">v{{ draft.currentRevisionNo }} · {{ draft.status }}</Badge>
              </CardAction>
            </CardHeader>

            <CardContent>
              <FieldGroup>
                <Field>
                  <FieldLabel for="notice-kind">通知类型</FieldLabel>
                  <Select
                    :model-value="noticeKind"
                    :disabled="Boolean(correctionTarget)"
                    @update:model-value="handleNoticeKindChange"
                  >
                    <SelectTrigger id="notice-kind">
                      <SelectValue placeholder="选择通知类型" />
                    </SelectTrigger>
                    <SelectContent>
                      <SelectGroup>
                        <SelectLabel>通知分类</SelectLabel>
                        <SelectItem value="WARNING">暴雨/安全预警（WARNING）</SelectItem>
                        <SelectItem value="GENERAL">普通校园通知（GENERAL）</SelectItem>
                      </SelectGroup>
                    </SelectContent>
                  </Select>
                </Field>

                <Field :data-invalid="formValidationError && !title.trim() ? '' : undefined">
                  <FieldLabel for="notice-title">通知标题</FieldLabel>
                  <Input
                    id="notice-title"
                    v-model="title"
                    placeholder="例如：东校区暴雨黄色预警"
                    :aria-invalid="Boolean(formValidationError && !title.trim())"
                  />
                </Field>

                <Field :data-invalid="formValidationError && !body.trim() ? '' : undefined">
                  <FieldLabel for="notice-body">通知正文</FieldLabel>
                  <Textarea
                    id="notice-body"
                    v-model="body"
                    rows="4"
                    placeholder="填写预警内容、受影响路段及建议措施"
                    :aria-invalid="Boolean(formValidationError && !body.trim())"
                  />
                </Field>

                <FieldSet>
                  <FieldLegend>目标校区（仅限当前管理员授权校区）</FieldLegend>
                  <div class="flex flex-col gap-2">
                    <Field
                      v-for="campus in authStore.availableCampuses"
                      :key="campus.id"
                      orientation="horizontal"
                    >
                      <Checkbox
                        :id="`campus-${campus.id}`"
                        :model-value="selectedCampusIds.includes(campus.id)"
                        :disabled="Boolean(correctionTarget)"
                        @update:model-value="(val) => toggleCampus(campus.id, val)"
                      />
                      <FieldLabel :for="`campus-${campus.id}`">
                        {{ campus.name }}（{{ campus.code }}）
                      </FieldLabel>
                    </Field>
                  </div>
                </FieldSet>

                <FieldSet>
                  <FieldLegend>目标角色（与上方校区取交集并去重）</FieldLegend>
                  <div class="flex flex-col gap-2">
                    <Field
                      v-for="roleOption in ROLE_OPTIONS"
                      :key="roleOption.value"
                      orientation="horizontal"
                    >
                      <Checkbox
                        :id="`role-${roleOption.value}`"
                        :model-value="selectedRoles.includes(roleOption.value)"
                        :disabled="Boolean(correctionTarget)"
                        @update:model-value="(val) => toggleRole(roleOption.value, val)"
                      />
                      <FieldContent>
                        <FieldLabel :for="`role-${roleOption.value}`">
                          {{ roleOption.label }}
                        </FieldLabel>
                        <FieldDescription>{{ roleOption.description }}</FieldDescription>
                      </FieldContent>
                    </Field>
                  </div>
                </FieldSet>

                <Field orientation="horizontal">
                  <Switch id="notice-needs-ack" v-model="needsAck" />
                  <FieldContent>
                    <FieldLabel for="notice-needs-ack">要求收件人主动确认收悉</FieldLabel>
                    <FieldDescription>
                      开启后，移动端打开正文仅记已读，点击确认按钮后才记已收悉。
                    </FieldDescription>
                  </FieldContent>
                </Field>

                <Field>
                  <FieldLabel for="draft-reason">修订说明</FieldLabel>
                  <Input
                    id="draft-reason"
                    v-model="editReason"
                    placeholder="例如：补充东门积水绕行提示"
                  />
                </Field>

                <FieldError v-if="formValidationError">{{ formValidationError }}</FieldError>
              </FieldGroup>
            </CardContent>

            <CardFooter class="flex flex-wrap justify-between gap-2">
              <Button
                variant="outline"
                size="sm"
                :disabled="composeBusy"
                @click="resetDraftWorkspace"
              >
                新建空白草案
              </Button>
              <Button :disabled="composeBusy" @click="handleSaveDraftOrRevision">
                <Spinner v-if="composeBusy" data-icon="inline-start" />
                <FilePlus2Icon v-else data-icon="inline-start" />
                {{
                  draft && draft.status !== 'EXECUTED'
                    ? `保存为修订 v${draft.currentRevisionNo + 1}`
                    : '保存草案并预览收件名单'
                }}
              </Button>
            </CardFooter>
          </Card>

          <!-- Right: Audience Preview, Confirmation & Formal Publish -->
          <div class="flex flex-col gap-6">
            <Card>
              <CardHeader>
                <CardTitle class="flex items-center gap-2">
                  <UsersIcon class="size-4 text-muted-foreground" />
                  <span>步骤 2：核对去重收件名单并人工确认</span>
                </CardTitle>
                <CardDescription>
                  实时按校区与角色交集计算的模拟收件名单；确认仅生成凭据，尚未正式投递。
                </CardDescription>
                <CardAction v-if="draft">
                  <Badge variant="outline">
                    交集共 {{ draft.audiencePreview.totalCount }} 人
                  </Badge>
                </CardAction>
              </CardHeader>

              <CardContent class="flex flex-col gap-4">
                <Empty v-if="!draft">
                  <EmptyHeader>
                    <EmptyMedia variant="icon">
                      <UsersIcon />
                    </EmptyMedia>
                    <EmptyTitle>尚未生成拟稿</EmptyTitle>
                    <EmptyDescription>
                      在左侧填写标题、正文并选择目标校区与角色后，点击保存草案即可预览去重名单。
                    </EmptyDescription>
                  </EmptyHeader>
                </Empty>

                <template v-else>
                  <dl class="grid grid-cols-1 gap-3 text-sm sm:grid-cols-2">
                    <div class="flex flex-col gap-1 rounded-lg border p-3">
                      <dt class="text-xs text-muted-foreground">预留通知 ID（targetRef）</dt>
                      <dd class="truncate font-mono text-xs">{{ draft.targetRef }}</dd>
                    </div>
                    <div class="flex flex-col gap-1 rounded-lg border p-3">
                      <dt class="text-xs text-muted-foreground">名单摘要（audienceDigest）</dt>
                      <dd class="truncate font-mono text-xs">
                        {{ draft.audiencePreview.audienceDigest }}
                      </dd>
                    </div>
                  </dl>

                  <Table v-if="draft.audiencePreview.recipients.length > 0">
                    <TableHeader>
                      <TableRow>
                        <TableHead>收件人</TableHead>
                        <TableHead>登录名</TableHead>
                        <TableHead>角色</TableHead>
                        <TableHead>所属校区</TableHead>
                      </TableRow>
                    </TableHeader>
                    <TableBody>
                      <TableRow
                        v-for="recipient in draft.audiencePreview.recipients"
                        :key="recipient.accountId"
                      >
                        <TableCell class="font-medium">{{ recipient.displayName }}</TableCell>
                        <TableCell class="font-mono text-xs">{{ recipient.login }}</TableCell>
                        <TableCell>
                          <Badge variant="secondary">{{ formatRoleLabel(recipient.role) }}</Badge>
                        </TableCell>
                        <TableCell>{{ recipient.campusName }}</TableCell>
                      </TableRow>
                    </TableBody>
                  </Table>

                  <Alert v-else variant="destructive">
                    <AlertCircleIcon />
                    <AlertTitle>当前交集无匹配收件人</AlertTitle>
                    <AlertDescription>
                      请调整目标校区或目标角色后追加新修订，交集人数至少为 1 人方可确认发布。
                    </AlertDescription>
                  </Alert>

                  <Separator />

                  <div class="flex flex-col gap-2">
                    <span class="text-xs font-medium text-muted-foreground">
                      修订留痕（共 {{ draft.revisions.length }} 版）
                    </span>
                    <div class="flex flex-wrap gap-2">
                      <Badge
                        v-for="rev in draft.revisions"
                        :key="rev.revisionNo"
                        :variant="
                          rev.revisionNo === draft.currentRevisionNo ? 'default' : 'outline'
                        "
                      >
                        v{{ rev.revisionNo }} · {{ rev.editReason || '人工编辑' }}
                      </Badge>
                    </div>
                  </div>
                </template>
              </CardContent>

              <CardFooter v-if="draft" class="flex flex-wrap justify-between gap-2">
                <Button
                  variant="outline"
                  size="sm"
                  :disabled="composeBusy"
                  @click="handleRefreshDraftPreview"
                >
                  <RefreshCwIcon data-icon="inline-start" />
                  {{ correctionTarget ? '刷新原投递名单' : '刷新实时名单' }}
                </Button>
                <Button
                  variant="secondary"
                  :disabled="!canConfirm"
                  @click="handleConfirmDraft"
                >
                  <Spinner v-if="composeBusy" data-icon="inline-start" />
                  <ShieldCheckIcon v-else data-icon="inline-start" />
                  确认正文与名单（生成凭据）
                </Button>
              </CardFooter>
            </Card>

            <!-- Step 3: Confirmation Credential & Idempotent Publish -->
            <Card>
              <CardHeader>
                <CardTitle class="flex items-center gap-2">
                  <SendIcon class="size-4 text-muted-foreground" />
                  <span>步骤 3：凭人工确认正式投递</span>
                </CardTitle>
                <CardDescription>
                  携带 Idempotency-Key 与 confirmationId 原子落库；若网络超时重试，仅返回原唯一回执。
                </CardDescription>
                <CardAction v-if="confirmation">
                  <Badge
                    :variant="
                      confirmation.status === 'EXECUTED'
                        ? 'default'
                        : confirmation.status === 'STALE'
                          ? 'destructive'
                          : 'secondary'
                    "
                  >
                    {{ confirmation.status }}
                  </Badge>
                </CardAction>
              </CardHeader>

              <CardContent class="flex flex-col gap-4">
                <Empty v-if="!confirmation">
                  <EmptyHeader>
                    <EmptyMedia variant="icon">
                      <ClipboardCheckIcon />
                    </EmptyMedia>
                    <EmptyTitle>尚未生成人工确认凭据</EmptyTitle>
                    <EmptyDescription>
                      完成步骤 2 核对名单并点击确认后，凭据将显示在此处。
                    </EmptyDescription>
                  </EmptyHeader>
                </Empty>

                <template v-else>
                  <Alert v-if="hasStaleConfirmation" variant="destructive">
                    <AlertCircleIcon />
                    <AlertTitle>确认凭据已失效，后端已阻断发布</AlertTitle>
                    <AlertDescription>
                      失效原因：{{ confirmation.staleReasons.join(' / ') }}。请刷新实时名单后重新确认。
                    </AlertDescription>
                  </Alert>

                  <dl class="grid grid-cols-1 gap-3 text-sm sm:grid-cols-2">
                    <div class="flex flex-col gap-1 rounded-lg border p-3">
                      <dt class="text-xs text-muted-foreground">确认凭据 ID</dt>
                      <dd class="truncate font-mono text-xs">{{ confirmation.confirmationId }}</dd>
                    </div>
                    <div class="flex flex-col gap-1 rounded-lg border p-3">
                      <dt class="text-xs text-muted-foreground">本次发布幂等键</dt>
                      <dd class="truncate font-mono text-xs">
                        {{ publishIdempotencyKey || confirmation.receipt?.idempotencyKey || '-' }}
                      </dd>
                    </div>
                  </dl>

                  <Alert v-if="publishResult || confirmation.receipt">
                    <CheckCircle2Icon />
                    <AlertTitle>
                      唯一执行回执已落库
                      <Badge v-if="publishResult?.replayed" variant="secondary">幂等重放</Badge>
                    </AlertTitle>
                    <AlertDescription class="flex flex-col gap-1 font-mono text-xs">
                      <span>
                        Receipt ID:
                        {{ publishResult?.receiptId || confirmation.receipt?.receiptId }}
                      </span>
                      <span>
                        Delivery ID:
                        {{ publishResult?.delivery.deliveryId || confirmation.receipt?.resultRef }}
                      </span>
                    </AlertDescription>
                  </Alert>
                </template>
              </CardContent>

              <CardFooter v-if="confirmation" class="flex flex-wrap justify-between gap-2">
                <Button
                  variant="outline"
                  size="sm"
                  :disabled="composeBusy"
                  @click="handleVerifyConfirmation"
                >
                  <RefreshCwIcon data-icon="inline-start" />
                  核实确认回执
                </Button>
                <div class="flex flex-wrap gap-2">
                  <Button
                    v-if="publishResult"
                    variant="secondary"
                    size="sm"
                    @click="jumpToPublishedReceipts"
                  >
                    查看收件人回执
                  </Button>
                  <Button :disabled="!canPublish" @click="handlePublishNotice">
                    <Spinner v-if="composeBusy" data-icon="inline-start" />
                    <SendIcon v-else data-icon="inline-start" />
                    {{ confirmation.status === 'EXECUTED' ? '重试幂等发布（验证回执）' : '正式发布通知' }}
                  </Button>
                </div>
              </CardFooter>
            </Card>
          </div>
        </div>
      </TabsContent>

      <TabsContent value="published" class="flex flex-col gap-6">
        <Alert v-if="noticesError" variant="destructive">
          <AlertCircleIcon />
          <AlertTitle>查询通知失败</AlertTitle>
          <AlertDescription>{{ noticesError }}</AlertDescription>
        </Alert>

        <Card>
          <CardHeader>
            <CardTitle class="flex items-center gap-2">
              <BellRingIcon class="size-4 text-muted-foreground" />
              <span>已发布预警与通知列表</span>
            </CardTitle>
            <CardDescription>
              自动遵循顶部授权校区视野筛选；点击任意通知查看投递版本与每人已读/收悉明细。
            </CardDescription>
            <CardAction class="flex items-center gap-2">
              <Select :model-value="noticeKindFilter" @update:model-value="handleKindFilterChange">
                <SelectTrigger size="sm" class="w-36" aria-label="按通知类型筛选">
                  <SelectValue placeholder="通知类型" />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectLabel>通知类型</SelectLabel>
                    <SelectItem value="ALL">全部类型</SelectItem>
                    <SelectItem value="WARNING">仅预警</SelectItem>
                    <SelectItem value="GENERAL">仅普通通知</SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
              <Button variant="outline" size="sm" :disabled="noticesLoading" @click="loadNotices">
                <Spinner v-if="noticesLoading" data-icon="inline-start" />
                <RefreshCwIcon v-else data-icon="inline-start" />
                刷新
              </Button>
            </CardAction>
          </CardHeader>

          <CardContent>
            <Empty v-if="!noticesLoading && notices.length === 0">
              <EmptyHeader>
                <EmptyMedia variant="icon">
                  <BellRingIcon />
                </EmptyMedia>
                <EmptyTitle>当前授权校区暂无已发布通知</EmptyTitle>
                <EmptyDescription>
                  请切换到“人工拟稿与确认发布”标签页创建并确认发布第一条暴雨预警。
                </EmptyDescription>
              </EmptyHeader>
            </Empty>

            <Table v-else>
              <TableHeader>
                <TableRow>
                  <TableHead>标题</TableHead>
                  <TableHead>类型</TableHead>
                  <TableHead>发布人</TableHead>
                  <TableHead>已读 / 总人数</TableHead>
                  <TableHead>已收悉 / 需确认</TableHead>
                  <TableHead>首次发布时间（UTC）</TableHead>
                  <TableHead class="text-right">操作</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                <TableRow v-for="item in notices" :key="item.noticeId">
                  <TableCell class="font-medium">{{ item.title }}</TableCell>
                  <TableCell>
                    <Badge :variant="item.kind === 'WARNING' ? 'destructive' : 'secondary'">
                      {{ formatKindLabel(item.kind) }}
                    </Badge>
                  </TableCell>
                  <TableCell>{{ item.issuedByName }}</TableCell>
                  <TableCell>{{ item.readCount }} / {{ item.totalRecipients }}</TableCell>
                  <TableCell>
                    <Badge v-if="item.needsAck" variant="outline">
                      {{ item.acknowledgedCount }} / {{ item.totalRecipients }}
                    </Badge>
                    <span v-else class="text-xs text-muted-foreground">无需确认</span>
                  </TableCell>
                  <TableCell class="font-mono text-xs">{{ item.firstPublishedAt }}</TableCell>
                  <TableCell class="text-right">
                    <Button
                      variant="outline"
                      size="sm"
                      @click="openNoticeDetail(item.noticeId, item.latestDeliveryId)"
                    >
                      查看回执
                    </Button>
                  </TableCell>
                </TableRow>
              </TableBody>
            </Table>
          </CardContent>
        </Card>

        <Card v-if="noticeDeliveries">
          <CardHeader>
            <CardTitle>{{ noticeDeliveries.notice.title }} · 收件人回执核对</CardTitle>
            <CardDescription>
              区分“打开正文已读（readAt）”与“主动点击确认收悉（acknowledgedAt）”。
            </CardDescription>
            <CardAction class="flex items-center gap-2">
              <Select
                :model-value="recipientStatusFilter"
                @update:model-value="handleRecipientFilterChange"
              >
                <SelectTrigger size="sm" class="w-40" aria-label="按回执状态筛选">
                  <SelectValue placeholder="回执筛选" />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectLabel>回执状态</SelectLabel>
                    <SelectItem value="ALL">全部收件人</SelectItem>
                    <SelectItem value="UNREAD">未读</SelectItem>
                    <SelectItem value="READ_UNACKED">已读未确认</SelectItem>
                    <SelectItem value="ACKNOWLEDGED">已确认收悉</SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
              <Button
                variant="outline"
                size="sm"
                :disabled="detailLoading"
                @click="
                  selectedNoticeId &&
                  selectedDeliveryId &&
                  loadDeliveryRecipients(selectedNoticeId, selectedDeliveryId)
                "
              >
                <RefreshCwIcon data-icon="inline-start" />
                刷新回执
              </Button>
            </CardAction>
          </CardHeader>

          <CardContent class="flex flex-col gap-4">
            <div
              v-if="noticeDeliveries.items[0]?.kind !== 'RETRACTION'"
              class="flex flex-wrap gap-2"
            >
              <Button variant="outline" @click="startCorrection('CORRECTION')">更正通知</Button>
              <Button variant="outline" @click="startCorrection('RETRACTION')">撤回通知</Button>
            </div>
            <Alert v-if="detailError" variant="destructive">
              <AlertCircleIcon />
              <AlertTitle>回执加载失败</AlertTitle>
              <AlertDescription>{{ detailError }}</AlertDescription>
            </Alert>

            <div
              v-for="delivery in noticeDeliveries.items"
              :key="delivery.deliveryId"
              class="flex flex-col gap-2 rounded-lg border p-4"
            >
              <div class="flex flex-wrap items-center justify-between gap-2">
                <div class="flex items-center gap-2">
                  <Badge variant="outline">第 {{ delivery.seq }} 次投递 · {{ delivery.kind }}</Badge>
                  <span class="text-sm font-medium">{{ delivery.title }}</span>
                </div>
                <span class="font-mono text-xs text-muted-foreground">
                  确认凭据：{{ delivery.confirmationId }}
                </span>
              </div>
              <p class="text-sm text-muted-foreground">{{ delivery.body }}</p>
              <p class="text-xs text-muted-foreground">{{ delivery.publishedByName }} · {{ delivery.publishedAt }}</p>
              <div>
                <Button
                  size="sm"
                  variant="outline"
                  @click="selectDelivery(delivery.noticeId, delivery.deliveryId)"
                  >查看本次名单与回执</Button
                >
              </div>
            </div>

            <div v-if="deliveryRecipients" class="flex flex-wrap gap-2">
              <Badge variant="secondary">
                总收件人：{{ deliveryRecipients.totalRecipients }}
              </Badge>
              <Badge variant="outline">已读：{{ deliveryRecipients.readCount }}</Badge>
              <Badge variant="default">已收悉：{{ deliveryRecipients.acknowledgedCount }}</Badge>
            </div>

            <Table v-if="deliveryRecipients && deliveryRecipients.items.length > 0">
              <TableHeader>
                <TableRow>
                  <TableHead>收件人</TableHead>
                  <TableHead>登录名</TableHead>
                  <TableHead>发布时校区</TableHead>
                  <TableHead>角色</TableHead>
                  <TableHead>已读时间（UTC）</TableHead>
                  <TableHead>收悉确认时间（UTC）</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                <TableRow v-for="row in deliveryRecipients.items" :key="row.accountId">
                  <TableCell class="font-medium">{{ row.displayName }}</TableCell>
                  <TableCell class="font-mono text-xs">{{ row.login }}</TableCell>
                  <TableCell>{{ row.campusName }}</TableCell>
                  <TableCell>
                    <Badge variant="secondary">{{ formatRoleLabel(row.roleAtPublish) }}</Badge>
                  </TableCell>
                  <TableCell class="font-mono text-xs">
                    <Badge v-if="row.readAt" variant="outline">{{ row.readAt }}</Badge>
                    <span v-else class="text-muted-foreground">未读</span>
                  </TableCell>
                  <TableCell class="font-mono text-xs">
                    <Badge v-if="row.acknowledgedAt" variant="default">
                      {{ row.acknowledgedAt }}
                    </Badge>
                    <span v-else class="text-muted-foreground">未确认</span>
                  </TableCell>
                </TableRow>
              </TableBody>
            </Table>

            <Empty v-else-if="deliveryRecipients">
              <EmptyHeader>
                <EmptyTitle>当前筛选条件下暂无收件人记录</EmptyTitle>
              </EmptyHeader>
            </Empty>
          </CardContent>
        </Card>
      </TabsContent>
    </Tabs>
  </section>
</template>
