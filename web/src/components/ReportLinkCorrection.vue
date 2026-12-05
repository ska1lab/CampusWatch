<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import {
  correctReportLink,
  fetchIncidents,
  fetchReportLinkHistory,
  generateIdempotencyKey,
  type IncidentSummary,
  type ReportDetailResponse,
  type ReportLinkCorrectionRequest,
  type ReportLinkHistoryResponse,
} from '@/api/incidents'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Field, FieldGroup, FieldLabel } from '@/components/ui/field'
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Textarea } from '@/components/ui/textarea'
import { useAuthStore } from '@/stores/auth'

const props = defineProps<{ report: ReportDetailResponse }>()
const emit = defineEmits<{ changed: [] }>()
const auth = useAuthStore()
const kind = ref<'EXISTING' | 'NEW'>('EXISTING')
const targetId = ref('')
const campusId = ref('')
const reason = ref('')
const incidents = ref<IncidentSummary[]>([])
const history = ref<ReportLinkHistoryResponse | null>(null)
const busy = ref(false)
const error = ref<string | null>(null)
const success = ref<string | null>(null)
let attempt: { content: string; key: string } | null = null
const targets = computed(() =>
  incidents.value.filter(
    (item) => item.phase !== 'CLOSED' && item.incidentId !== props.report.currentLink?.incidentId,
  ),
)

async function loadHistory() {
  try {
    const first = await fetchReportLinkHistory(props.report.reportId)
    const items = [...first.items]
    let page = 2
    while (items.length < first.total) {
      const next = await fetchReportLinkHistory(props.report.reportId, page++)
      if (next.items.length === 0) break
      items.push(...next.items)
    }
    history.value = { ...first, items }
  } catch (err) {
    error.value = err instanceof Error ? err.message : '无法加载归属历史'
  }
}

async function loadTargets() {
  try {
    const all: IncidentSummary[] = []
    let page = 1
    let total: number
    do {
      const result = await fetchIncidents({ page, size: 100 })
      all.push(...result.items)
      total = result.total
      page++
      if (result.items.length === 0) break
    } while (all.length < total)
    incidents.value = all
  } catch (err) {
    error.value = err instanceof Error ? err.message : '无法加载目标事件'
  }
}

function setKind(value: unknown) {
  if (value === 'EXISTING' || value === 'NEW') kind.value = value
}

async function submit() {
  if (!props.report.currentLink || !reason.value.trim()) {
    error.value = '请填写归属纠正理由'
    return
  }
  const common = {
    expectedReportVersion: props.report.version,
    expectedCurrentIncidentId: props.report.currentLink.incidentId,
    reason: reason.value.trim(),
  }
  let payload: ReportLinkCorrectionRequest
  if (kind.value === 'EXISTING') {
    const target = targets.value.find((item) => item.incidentId === targetId.value)
    if (!target) {
      error.value = '请选择未结案的目标事件'
      return
    }
    payload = {
      ...common,
      targetKind: 'EXISTING',
      targetIncidentId: target.incidentId,
      targetCampusId: null,
      expectedTargetIncidentVersion: target.version,
    }
  } else {
    if (!campusId.value) {
      error.value = '请选择新事件校区'
      return
    }
    payload = {
      ...common,
      targetKind: 'NEW',
      targetIncidentId: null,
      targetCampusId: campusId.value,
      expectedTargetIncidentVersion: null,
    }
  }
  const content = JSON.stringify(payload)
  if (!attempt || attempt.content !== content)
    attempt = { content, key: generateIdempotencyKey('link-correction') }
  busy.value = true
  error.value = null
  try {
    const result = await correctReportLink(props.report.reportId, payload, attempt.key)
    success.value = `归属已更新，目标事件 ${result.incidentId}`
    emit('changed')
  } catch (err) {
    error.value = err instanceof Error ? err.message : '归属纠正失败'
  } finally {
    busy.value = false
  }
}

onMounted(() => {
  void loadHistory()
  void loadTargets()
})
</script>

<template>
  <div class="flex flex-col gap-4">
    <h4 class="font-medium">纠正上报归属</h4>
    <p class="text-sm text-muted-foreground">
      原案的任务和反馈会保留；需要同时拥有两侧校区的管理权限。
    </p>
    <Alert v-if="error" variant="destructive"
      ><AlertTitle>操作未完成</AlertTitle><AlertDescription>{{ error }}</AlertDescription></Alert
    >
    <Alert v-if="success"
      ><AlertTitle>已完成</AlertTitle><AlertDescription>{{ success }}</AlertDescription></Alert
    >
    <FieldGroup>
      <Field>
        <FieldLabel>纠正目标</FieldLabel>
        <Select :model-value="kind" @update:model-value="setKind">
          <SelectTrigger aria-label="纠正目标类型"><SelectValue /></SelectTrigger>
          <SelectContent
            ><SelectGroup>
              <SelectItem value="EXISTING">已有未结案事件</SelectItem>
              <SelectItem value="NEW">新建事件</SelectItem>
            </SelectGroup></SelectContent
          >
        </Select>
      </Field>
      <Field v-if="kind === 'EXISTING'">
        <FieldLabel>目标事件</FieldLabel>
        <Select v-model="targetId">
          <SelectTrigger aria-label="目标事件"
            ><SelectValue placeholder="选择目标事件"
          /></SelectTrigger>
          <SelectContent
            ><SelectGroup>
              <SelectItem v-for="item in targets" :key="item.incidentId" :value="item.incidentId">
                {{ item.campusName }} · {{ item.locationSummary || item.incidentId }}
              </SelectItem>
            </SelectGroup></SelectContent
          >
        </Select>
      </Field>
      <Field v-else>
        <FieldLabel>新事件校区</FieldLabel>
        <Select v-model="campusId">
          <SelectTrigger aria-label="新事件校区"
            ><SelectValue placeholder="选择校区"
          /></SelectTrigger>
          <SelectContent
            ><SelectGroup>
              <SelectItem
                v-for="campus in auth.availableCampuses"
                :key="campus.id"
                :value="campus.id"
                >{{ campus.name }}</SelectItem
              >
            </SelectGroup></SelectContent
          >
        </Select>
      </Field>
      <Field
        ><FieldLabel for="correction-reason">纠正理由</FieldLabel
        ><Textarea id="correction-reason" v-model="reason" maxlength="1000"
      /></Field>
    </FieldGroup>
    <div><Button :disabled="busy" @click="submit">确认纠正归属</Button></div>
    <div v-if="history" class="flex flex-col gap-2">
      <h4 class="font-medium">归属历史</h4>
      <div v-for="item in history.items" :key="item.linkId" class="text-sm">
        {{ item.incidentId }} · {{ item.validFrom }} — {{ item.validTo || '当前' }} ·
        {{ item.reason || '未填写理由' }} · 办理人 {{ item.operatorId }}
      </div>
    </div>
  </div>
</template>
