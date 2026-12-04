<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import {
  AlertCircleIcon,
  BookOpenIcon,
  CheckCircle2Icon,
  DownloadIcon,
  FileTextIcon,
  LogInIcon,
  RefreshCwIcon,
  RotateCcwIcon,
  SearchIcon,
  ShieldCheckIcon,
  UploadIcon,
} from '@lucide/vue'
import { ApiError } from '@/api/http'
import {
  PUBLIC_PREPLAN_TEMPLATES,
  createKnowledgeSource,
  createKnowledgeVersion,
  downloadControlledFile,
  fetchKnowledgeClauseDetail,
  fetchKnowledgeSources,
  fetchKnowledgeVersionDetail,
  generateKnowledgeIdempotencyKey,
  retryKnowledgeVersionIndex,
  reviewKnowledgeVersion,
  searchKnowledge,
  uploadControlledFile,
  type KnowledgeClauseDetailResponse,
  type KnowledgeIndexStatus,
  type KnowledgeScopeType,
  type KnowledgeSearchHit,
  type KnowledgeSourceItem,
  type KnowledgeVersionDetailResponse,
  type KnowledgeVersionStatus,
  type PublicPreplanTemplate,
} from '@/api/knowledge'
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

const activeTab = ref<'ingest' | 'review' | 'search'>('ingest')
const errorMessage = ref<string | null>(null)
const feedbackMessage = ref<string | null>(null)

// Sources catalog state
const sources = ref<KnowledgeSourceItem[]>([])
const loadingSources = ref(false)
const sourceKeyword = ref('')

// New source form
const sourceCodeInput = ref('')
const sourceTitleInput = ref('')
const publisherInput = ref('')
const publicOriginInput = ref('')
const summaryInput = ref('')
const creatingSource = ref(false)

// Version upload & ingest form
const selectedSourceId = ref('')
const editionInput = ref('2026.1')
const scopeTypeInput = ref<KnowledgeScopeType>('SPECIFIC_CAMPUSES')
const selectedCampusIds = ref<string[]>([])
const validFromInput = ref('')
const validUntilInput = ref('')
const changeSummaryInput = ref('')
const filenameInput = ref('public-preplan.md')
const markdownDraftInput = ref('')
const pickedFile = ref<File | null>(null)
const ingestingVersion = ref(false)

// Version review & index diagnosis
const activeVersion = ref<KnowledgeVersionDetailResponse | null>(null)
const loadingVersion = ref(false)
const retryingIndex = ref(false)
const reviewingVersion = ref(false)
const reviewReasonInput = ref('核对发布单位、适用校区及条款原文无误，准予启用')
const materialChangedKeys = ref<string[]>([])

// Search & clause detail
const searchQueryInput = ref('东门地下通道暴雨积水警戒与抽排')
const searchSourceIdInput = ref('ALL')
const searching = ref(false)
const searchResults = ref<KnowledgeSearchHit[]>([])
const searchAsOf = ref<string | null>(null)
const activeClause = ref<KnowledgeClauseDetailResponse | null>(null)
const loadingClause = ref(false)

const authorizedCampuses = computed(() => authStore.availableCampuses)

const effectiveCampusFilter = computed(() =>
  authStore.selectedCampusId && authStore.selectedCampusId !== ALL_CAMPUSES_SCOPE
    ? authStore.selectedCampusId
    : undefined,
)

function clearMessages() {
  errorMessage.value = null
  feedbackMessage.value = null
}

function formatError(err: unknown, fallback: string): string {
  if (err instanceof ApiError) {
    return err.code ? `[${err.code}] ${err.message}` : err.message
  }
  return err instanceof Error ? err.message : fallback
}

function statusVariant(status: KnowledgeVersionStatus): 'default' | 'secondary' | 'destructive' {
  if (status === 'ACTIVE') return 'default'
  if (status === 'WITHDRAWN') return 'destructive'
  return 'secondary'
}

function indexStatusVariant(
  status: KnowledgeIndexStatus,
): 'default' | 'secondary' | 'destructive' | 'outline' {
  if (status === 'READY') return 'default'
  if (status === 'FAILED') return 'destructive'
  if (status === 'PENDING') return 'outline'
  return 'secondary'
}

function syncDefaultCampuses() {
  if (selectedCampusIds.value.length === 0 && authorizedCampuses.value.length > 0) {
    const first = authorizedCampuses.value[0]
    if (first) {
      selectedCampusIds.value = [first.id]
    }
  }
}

function toggleCampus(campusId: string, checked: boolean | 'indeterminate') {
  const isChecked = checked === true
  const set = new Set(selectedCampusIds.value)
  if (isChecked) {
    set.add(campusId)
  } else {
    set.delete(campusId)
  }
  selectedCampusIds.value = Array.from(set)
}

function toggleMaterialClause(clauseKey: string, checked: boolean | 'indeterminate') {
  const isChecked = checked === true
  const set = new Set(materialChangedKeys.value)
  if (isChecked) {
    set.add(clauseKey)
  } else {
    set.delete(clauseKey)
  }
  materialChangedKeys.value = Array.from(set)
}

function applyTemplate(template: PublicPreplanTemplate) {
  clearMessages()
  sourceCodeInput.value = template.sourceCode
  sourceTitleInput.value = template.title
  publisherInput.value = template.publisher
  publicOriginInput.value = template.publicOrigin
  summaryInput.value = template.summary
  editionInput.value = template.edition
  filenameInput.value = template.filename
  markdownDraftInput.value = template.markdownContent
  pickedFile.value = null
  changeSummaryInput.value = `首次录入${template.title}`

  if (template.scopeType === 'ALL_CAMPUSES' && authorizedCampuses.value.length > 1) {
    scopeTypeInput.value = 'ALL_CAMPUSES'
  } else {
    scopeTypeInput.value = 'SPECIFIC_CAMPUSES'
    const first = authorizedCampuses.value[0]
    if (first) {
      selectedCampusIds.value = [first.id]
    }
  }
  feedbackMessage.value = `已填入「${template.label}」字段与公开 Markdown 正文，请先登记来源再提交版本入库。`
}

function handleFileInputChange(event: Event) {
  const target = event.target as HTMLInputElement | null
  const file = target?.files?.[0] ?? null
  pickedFile.value = file
  if (file) {
    filenameInput.value = file.name
  }
}

function handleScopeChange(value: unknown) {
  if (value === 'ALL_CAMPUSES' || value === 'SPECIFIC_CAMPUSES') {
    scopeTypeInput.value = value
  }
}

function handleSelectedSourceChange(value: unknown) {
  if (typeof value === 'string') {
    selectedSourceId.value = value
  }
}

function handleSearchSourceChange(value: unknown) {
  if (typeof value === 'string') {
    searchSourceIdInput.value = value
  }
}

async function loadSources() {
  if (!authStore.isDutyAdmin) {
    return
  }
  loadingSources.value = true
  try {
    const resp = await fetchKnowledgeSources({
      campusId: effectiveCampusFilter.value,
      keyword: sourceKeyword.value.trim() || undefined,
      page: 1,
      size: 50,
    })
    sources.value = resp.items
    if (!selectedSourceId.value && resp.items[0]) {
      selectedSourceId.value = resp.items[0].sourceId
    }
  } catch (err) {
    errorMessage.value = formatError(err, '加载知识来源目录失败')
  } finally {
    loadingSources.value = false
  }
}

async function handleCreateSource() {
  clearMessages()
  if (
    !sourceCodeInput.value.trim() ||
    !sourceTitleInput.value.trim() ||
    !publisherInput.value.trim() ||
    !publicOriginInput.value.trim()
  ) {
    errorMessage.value = '请完整填写来源编码、资料标题、发布单位与公开来源说明。'
    return
  }
  creatingSource.value = true
  try {
    const created = await createKnowledgeSource(
      {
        sourceCode: sourceCodeInput.value.trim(),
        title: sourceTitleInput.value.trim(),
        publisher: publisherInput.value.trim(),
        publicOrigin: publicOriginInput.value.trim(),
        summary: summaryInput.value.trim() || undefined,
      },
      generateKnowledgeIdempotencyKey('kb-source'),
    )
    selectedSourceId.value = created.sourceId
    feedbackMessage.value = `已登记公开知识来源：${created.title}（${created.sourceCode}）`
    await loadSources()
  } catch (err) {
    errorMessage.value = formatError(err, '登记知识来源失败')
  } finally {
    creatingSource.value = false
  }
}

function inferUploadMediaType(file: File): string {
  const lower = file.name.toLowerCase()
  if (lower.endsWith('.md') || lower.endsWith('.markdown')) return 'text/markdown'
  if (lower.endsWith('.txt')) return 'text/plain'
  if (lower.endsWith('.pdf')) return 'application/pdf'
  return file.type || 'application/octet-stream'
}

async function handleUploadAndIngestVersion() {
  clearMessages()
  if (!selectedSourceId.value) {
    errorMessage.value = '请先选择或登记一个公开知识来源。'
    return
  }
  if (!editionInput.value.trim()) {
    errorMessage.value = '请填写版本号（如 2026.1）。'
    return
  }
  if (scopeTypeInput.value === 'SPECIFIC_CAMPUSES' && selectedCampusIds.value.length === 0) {
    errorMessage.value = '限定校区范围时，请至少选择一个授权校区。'
    return
  }

  let uploadFile: File
  if (pickedFile.value) {
    const mediaType = inferUploadMediaType(pickedFile.value)
    uploadFile = new File([pickedFile.value], pickedFile.value.name, { type: mediaType })
  } else if (markdownDraftInput.value.trim()) {
    const safeName = filenameInput.value.trim().endsWith('.md')
      ? filenameInput.value.trim()
      : `${filenameInput.value.trim() || 'preplan'}.md`
    uploadFile = new File([markdownDraftInput.value], safeName, { type: 'text/markdown' })
  } else {
    errorMessage.value = '请选择本地文件（.md/.txt/.pdf）或填写 Markdown 正文。'
    return
  }

  ingestingVersion.value = true
  try {
    const fileResp = await uploadControlledFile(
      uploadFile,
      'KNOWLEDGE_SOURCE',
      generateKnowledgeIdempotencyKey('kb-file'),
    )
    const versionDetail = await createKnowledgeVersion(
      selectedSourceId.value,
      {
        edition: editionInput.value.trim(),
        fileId: fileResp.fileId,
        scopeType: scopeTypeInput.value,
        campusIds: scopeTypeInput.value === 'SPECIFIC_CAMPUSES' ? selectedCampusIds.value : undefined,
        validFrom: validFromInput.value.trim() || undefined,
        validUntil: validUntilInput.value.trim() || null,
        changeSummary: changeSummaryInput.value.trim() || undefined,
      },
      generateKnowledgeIdempotencyKey('kb-ver'),
    )
    activeVersion.value = versionDetail
    materialChangedKeys.value = []
    activeTab.value = 'review'
    feedbackMessage.value =
      versionDetail.indexStatus === 'READY'
        ? `版本 ${versionDetail.edition} 已完成解析与 pgvector 索引（${versionDetail.clauseCount} 条款 / ${versionDetail.chunkCount} 分块），请核对后审核启用。`
        : `版本 ${versionDetail.edition} 索引失败（步骤：${versionDetail.failureStep ?? 'UNKNOWN'}），既有有效版本不受影响。`
    await loadSources()
  } catch (err) {
    errorMessage.value = formatError(err, '文件上传或版本入库失败')
  } finally {
    ingestingVersion.value = false
  }
}

async function openVersionReview(versionId: string) {
  clearMessages()
  loadingVersion.value = true
  activeTab.value = 'review'
  try {
    activeVersion.value = await fetchKnowledgeVersionDetail(versionId)
    materialChangedKeys.value = []
  } catch (err) {
    errorMessage.value = formatError(err, '获取版本详情失败')
  } finally {
    loadingVersion.value = false
  }
}

async function handleRetryIndex() {
  if (!activeVersion.value) return
  clearMessages()
  retryingIndex.value = true
  try {
    const updated = await retryKnowledgeVersionIndex(
      activeVersion.value.versionId,
      generateKnowledgeIdempotencyKey('kb-retry'),
    )
    activeVersion.value = updated
    feedbackMessage.value =
      updated.indexStatus === 'READY'
        ? `重试索引成功（累计 ${updated.indexAttemptCount} 次，${updated.chunkCount} 个确定性分块，无重复）。`
        : `重试索引仍失败（步骤：${updated.failureStep ?? 'UNKNOWN'}）。`
    await loadSources()
  } catch (err) {
    errorMessage.value = formatError(err, '重试索引失败')
  } finally {
    retryingIndex.value = false
  }
}

async function handleReviewDecision(decision: 'APPROVE' | 'WITHDRAW') {
  if (!activeVersion.value) return
  clearMessages()
  if (!reviewReasonInput.value.trim()) {
    errorMessage.value = '请填写审核理由。'
    return
  }
  reviewingVersion.value = true
  try {
    const updated = await reviewKnowledgeVersion(
      activeVersion.value.versionId,
      {
        decision,
        expectedVersion: activeVersion.value.version,
        reason: reviewReasonInput.value.trim(),
        materialChangedClauseKeys: decision === 'APPROVE' ? materialChangedKeys.value : undefined,
      },
      generateKnowledgeIdempotencyKey('kb-review'),
    )
    activeVersion.value = updated
    feedbackMessage.value =
      decision === 'APPROVE'
        ? `版本 ${updated.edition} 已审核启用（ACTIVE），现已对适用校区开放检索。`
        : `版本 ${updated.edition} 已撤回（WITHDRAWN），已从现行检索中移除。`
    await loadSources()
  } catch (err) {
    errorMessage.value = formatError(err, '提交审核决定失败')
  } finally {
    reviewingVersion.value = false
  }
}

async function handleDownloadFile(fileId: string, filename: string) {
  clearMessages()
  try {
    const blob = await downloadControlledFile(fileId)
    const objectUrl = URL.createObjectURL(blob)
    const anchor = document.createElement('a')
    anchor.href = objectUrl
    anchor.download = filename || 'knowledge-file'
    anchor.click()
    URL.revokeObjectURL(objectUrl)
  } catch (err) {
    errorMessage.value = formatError(err, '授权下载文件失败')
  }
}

async function handleSearch() {
  clearMessages()
  if (!searchQueryInput.value.trim()) {
    errorMessage.value = '请输入检索问题或条款关键词。'
    return
  }
  searching.value = true
  try {
    const resp = await searchKnowledge({
      query: searchQueryInput.value.trim(),
      campusId: effectiveCampusFilter.value ?? null,
      sourceId: searchSourceIdInput.value === 'ALL' ? null : searchSourceIdInput.value,
      topK: 8,
    })
    searchResults.value = resp.items
    searchAsOf.value = resp.asOf
    if (resp.items.length === 0) {
      activeClause.value = null
    }
  } catch (err) {
    errorMessage.value = formatError(err, '条款检索失败')
  } finally {
    searching.value = false
  }
}

async function openClauseDetail(clauseVersionId: string) {
  clearMessages()
  loadingClause.value = true
  activeTab.value = 'search'
  try {
    activeClause.value = await fetchKnowledgeClauseDetail(clauseVersionId)
  } catch (err) {
    errorMessage.value = formatError(err, '加载条款原文与定位失败')
  } finally {
    loadingClause.value = false
  }
}

watch(
  () => [authStore.isDutyAdmin, authStore.selectedCampusId],
  () => {
    syncDefaultCampuses()
    if (authStore.isDutyAdmin) {
      void loadSources()
    }
  },
)

onMounted(async () => {
  if (!authStore.initialized) {
    await authStore.hydrateSession()
  }
  syncDefaultCampuses()
  if (authStore.isDutyAdmin) {
    await loadSources()
  }
})
</script>

<template>
  <div class="mx-auto flex max-w-6xl flex-col gap-6">
    <!-- Guard for unauthenticated or non-admin users -->
    <Card v-if="!authStore.isAuthenticated || !authStore.isDutyAdmin">
      <CardHeader>
        <CardTitle class="flex items-center gap-2">
          <BookOpenIcon />
          公开知识库管理台
        </CardTitle>
        <CardDescription>
          资料来源登记、版本解析与 pgvector 索引审核仅向已登录的值班管理员（DUTY_ADMIN）开放。
        </CardDescription>
      </CardHeader>
      <CardContent>
        <Alert>
          <ShieldCheckIcon />
          <AlertTitle>需要值班管理员身份</AlertTitle>
          <AlertDescription>
            请使用 `admin.all`（双校区授权）或 `admin.east` / `admin.west` 登录 Web 控制台。
          </AlertDescription>
        </Alert>
      </CardContent>
      <CardFooter>
        <Button as-child>
          <RouterLink to="/login">
            <LogInIcon data-icon="inline-start" />
            前往模拟账号登录
          </RouterLink>
        </Button>
      </CardFooter>
    </Card>

    <!-- Authenticated DUTY_ADMIN workbench -->
    <template v-else>
      <Alert v-if="errorMessage" variant="destructive">
        <AlertCircleIcon />
        <AlertTitle>操作提示</AlertTitle>
        <AlertDescription>{{ errorMessage }}</AlertDescription>
      </Alert>

      <Alert v-if="feedbackMessage">
        <CheckCircle2Icon />
        <AlertTitle>执行结果</AlertTitle>
        <AlertDescription>{{ feedbackMessage }}</AlertDescription>
      </Alert>

      <Tabs v-model="activeTab" class="flex flex-col gap-4">
        <div class="flex flex-wrap items-center justify-between gap-3">
          <TabsList>
            <TabsTrigger value="ingest">资料入库与目录</TabsTrigger>
            <TabsTrigger value="review">版本审核与索引诊断</TabsTrigger>
            <TabsTrigger value="search">条款检索与原文定位</TabsTrigger>
          </TabsList>

          <Button variant="outline" size="sm" :disabled="loadingSources" @click="loadSources">
            <Spinner v-if="loadingSources" data-icon="inline-start" />
            <RefreshCwIcon v-else data-icon="inline-start" />
            刷新目录
          </Button>
        </div>

        <!-- TAB 1: Ingest & Catalog -->
        <TabsContent value="ingest" class="flex flex-col gap-6">
          <Card>
            <CardHeader>
              <CardTitle>快速填充公开预案示例</CardTitle>
              <CardDescription>
                一键填入 R雨（东校区暴雨防汛预案）或 R火（全校教学楼消防预案）公开 Markdown 样本，用于快速入库验证。
              </CardDescription>
            </CardHeader>
            <CardContent class="flex flex-wrap gap-2">
              <Button
                v-for="tpl in PUBLIC_PREPLAN_TEMPLATES"
                :key="tpl.key"
                variant="outline"
                size="sm"
                @click="applyTemplate(tpl)"
              >
                <FileTextIcon data-icon="inline-start" />
                {{ tpl.label }}
              </Button>
            </CardContent>
          </Card>

          <div class="grid gap-6 lg:grid-cols-2">
            <!-- Step 1: Register Source -->
            <Card>
              <CardHeader>
                <CardTitle>1. 登记公开知识来源</CardTitle>
                <CardDescription>
                  登记文档唯一编码、标题、发布单位与公开出处（对应 POST /api/v1/knowledge/sources）。
                </CardDescription>
              </CardHeader>
              <CardContent>
                <FieldGroup>
                  <Field>
                    <FieldLabel for="kb-source-code">来源编码</FieldLabel>
                    <Input
                      id="kb-source-code"
                      v-model="sourceCodeInput"
                      placeholder="例如 FLOOD-EAST-PLAN"
                    />
                  </Field>
                  <Field>
                    <FieldLabel for="kb-source-title">资料标题</FieldLabel>
                    <Input
                      id="kb-source-title"
                      v-model="sourceTitleInput"
                      placeholder="例如 东校区暴雨防汛应急预案"
                    />
                  </Field>
                  <Field>
                    <FieldLabel for="kb-source-publisher">发布单位</FieldLabel>
                    <Input
                      id="kb-source-publisher"
                      v-model="publisherInput"
                      placeholder="例如 校园安全保卫处"
                    />
                  </Field>
                  <Field>
                    <FieldLabel for="kb-source-origin">公开来源说明</FieldLabel>
                    <Input
                      id="kb-source-origin"
                      v-model="publicOriginInput"
                      placeholder="例如 校务公开栏 · 2026 年修订版"
                    />
                  </Field>
                  <Field>
                    <FieldLabel for="kb-source-summary">资料摘要（可选）</FieldLabel>
                    <Textarea
                      id="kb-source-summary"
                      v-model="summaryInput"
                      rows="2"
                      placeholder="简述适用场景与核心条款内容"
                    />
                  </Field>
                </FieldGroup>
              </CardContent>
              <CardFooter>
                <Button :disabled="creatingSource" @click="handleCreateSource">
                  <Spinner v-if="creatingSource" data-icon="inline-start" />
                  <BookOpenIcon v-else data-icon="inline-start" />
                  登记知识来源
                </Button>
              </CardFooter>
            </Card>

            <!-- Step 2: Upload & Index Version -->
            <Card>
              <CardHeader>
                <CardTitle>2. 上传受控文件并触发解析索引</CardTitle>
                <CardDescription>
                  上传经安全校验的公开预案文件，分段生成确定性分块并写入 pgvector（初始为 DRAFT 待审核）。
                </CardDescription>
              </CardHeader>
              <CardContent>
                <FieldGroup>
                  <Field>
                    <FieldLabel>目标知识来源</FieldLabel>
                    <Select
                      :model-value="selectedSourceId"
                      @update:model-value="handleSelectedSourceChange"
                    >
                      <SelectTrigger aria-label="选择知识来源">
                        <SelectValue placeholder="请选择已登记的知识来源" />
                      </SelectTrigger>
                      <SelectContent>
                        <SelectGroup>
                          <SelectLabel>授权范围内来源</SelectLabel>
                          <SelectItem
                            v-for="src in sources"
                            :key="src.sourceId"
                            :value="src.sourceId"
                          >
                            {{ src.title }}（{{ src.sourceCode }}）
                          </SelectItem>
                        </SelectGroup>
                      </SelectContent>
                    </Select>
                  </Field>

                  <div class="grid gap-4 sm:grid-cols-2">
                    <Field>
                      <FieldLabel for="kb-edition">版本号（edition）</FieldLabel>
                      <Input id="kb-edition" v-model="editionInput" placeholder="如 2026.1" />
                    </Field>

                    <Field>
                      <FieldLabel>适用范围</FieldLabel>
                      <Select
                        :model-value="scopeTypeInput"
                        @update:model-value="handleScopeChange"
                      >
                        <SelectTrigger aria-label="适用范围类型">
                          <SelectValue placeholder="选择适用范围" />
                        </SelectTrigger>
                        <SelectContent>
                          <SelectGroup>
                            <SelectLabel>校区适用口径</SelectLabel>
                            <SelectItem value="SPECIFIC_CAMPUSES">限定授权校区</SelectItem>
                            <SelectItem value="ALL_CAMPUSES">全校通用（需全校区授权）</SelectItem>
                          </SelectGroup>
                        </SelectContent>
                      </Select>
                    </Field>
                  </div>

                  <FieldSet v-if="scopeTypeInput === 'SPECIFIC_CAMPUSES'">
                    <FieldLegend>适用校区（仅限本人授权校区）</FieldLegend>
                    <div class="flex flex-wrap gap-4">
                      <label
                        v-for="campus in authorizedCampuses"
                        :key="campus.id"
                        class="flex items-center gap-2 text-sm"
                      >
                        <Checkbox
                          :model-value="selectedCampusIds.includes(campus.id)"
                          @update:model-value="toggleCampus(campus.id, $event)"
                        />
                        <span>{{ campus.name }}（{{ campus.code }}）</span>
                      </label>
                    </div>
                  </FieldSet>

                  <Field>
                    <FieldLabel for="kb-file-input">上传本地文件（.md / .txt / .pdf）</FieldLabel>
                    <Input
                      id="kb-file-input"
                      type="file"
                      accept=".md,.markdown,.txt,.pdf"
                      @change="handleFileInputChange"
                    />
                    <FieldDescription>
                      也可不选本地文件，直接在下方编辑公开 Markdown 正文后自动打包上传。
                    </FieldDescription>
                  </Field>

                  <Field>
                    <FieldLabel for="kb-filename">文件名</FieldLabel>
                    <Input id="kb-filename" v-model="filenameInput" placeholder="preplan.md" />
                  </Field>

                  <Field>
                    <FieldLabel for="kb-markdown">在线 Markdown 正文（未选本地文件时使用）</FieldLabel>
                    <Textarea
                      id="kb-markdown"
                      v-model="markdownDraftInput"
                      rows="5"
                      placeholder="# 第1章 ...\n## 第1条 ...\n条款正文"
                    />
                  </Field>

                  <Field>
                    <FieldLabel for="kb-change-summary">变更说明（可选）</FieldLabel>
                    <Input
                      id="kb-change-summary"
                      v-model="changeSummaryInput"
                      placeholder="如：首次入库或修订条款说明"
                    />
                  </Field>
                </FieldGroup>
              </CardContent>
              <CardFooter>
                <Button :disabled="ingestingVersion" @click="handleUploadAndIngestVersion">
                  <Spinner v-if="ingestingVersion" data-icon="inline-start" />
                  <UploadIcon v-else data-icon="inline-start" />
                  上传文件并提交版本索引
                </Button>
              </CardFooter>
            </Card>
          </div>

          <!-- Sources & Versions Table -->
          <Card>
            <CardHeader>
              <CardTitle>已登记公开知识来源与版本</CardTitle>
              <CardDescription>
                点击具体版本进入审核与索引诊断；未启用或索引失败的版本不会进入师生检索结果。
              </CardDescription>
              <CardAction>
                <div class="flex items-center gap-2">
                  <Input
                    v-model="sourceKeyword"
                    placeholder="按标题或编码筛选..."
                    class="w-48"
                    @keyup.enter="loadSources"
                  />
                  <Button variant="outline" size="sm" @click="loadSources">筛选</Button>
                </div>
              </CardAction>
            </CardHeader>
            <CardContent>
              <Empty v-if="sources.length === 0">
                <EmptyHeader>
                  <EmptyMedia variant="icon">
                    <BookOpenIcon />
                  </EmptyMedia>
                  <EmptyTitle>暂无已登记的公开知识资料</EmptyTitle>
                  <EmptyDescription>
                    可点击上方「公开防汛应急预案示例」或「公开教学楼消防预案示例」快速入库。
                  </EmptyDescription>
                </EmptyHeader>
              </Empty>

              <Table v-else>
                <TableHeader>
                  <TableRow>
                    <TableHead>来源与发布单位</TableHead>
                    <TableHead>版本清单与状态</TableHead>
                    <TableHead>适用范围</TableHead>
                    <TableHead class="text-right">操作</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  <TableRow v-for="src in sources" :key="src.sourceId">
                    <TableCell>
                      <div class="flex flex-col gap-1">
                        <span class="font-medium">{{ src.title }}</span>
                        <span class="font-mono text-xs text-muted-foreground">
                          {{ src.sourceCode }} · {{ src.publisher }}
                        </span>
                      </div>
                    </TableCell>
                    <TableCell>
                      <div v-if="src.versions.length === 0" class="text-xs text-muted-foreground">
                        尚未提交版本
                      </div>
                      <div v-else class="flex flex-col gap-2">
                        <div
                          v-for="ver in src.versions"
                          :key="ver.versionId"
                          class="flex flex-wrap items-center gap-2"
                        >
                          <Badge variant="outline">v{{ ver.edition }}</Badge>
                          <Badge :variant="statusVariant(ver.status)">{{ ver.status }}</Badge>
                          <Badge :variant="indexStatusVariant(ver.indexStatus)">
                            索引:{{ ver.indexStatus }}
                          </Badge>
                          <Badge v-if="ver.failureStep" variant="destructive">
                            失败:{{ ver.failureStep }}
                          </Badge>
                          <span class="text-xs text-muted-foreground">
                            {{ ver.clauseCount }} 条款 / {{ ver.chunkCount }} 分块
                          </span>
                        </div>
                      </div>
                    </TableCell>
                    <TableCell>
                      <div
                        v-for="ver in src.versions"
                        :key="`scope-${ver.versionId}`"
                        class="text-xs text-muted-foreground"
                      >
                        {{
                          ver.scopeType === 'ALL_CAMPUSES'
                            ? '全校通用'
                            : ver.campuses.map((c) => c.name).join('、')
                        }}
                      </div>
                    </TableCell>
                    <TableCell class="text-right">
                      <div class="flex flex-wrap justify-end gap-2">
                        <Button
                          v-for="ver in src.versions"
                          :key="`btn-${ver.versionId}`"
                          variant="outline"
                          size="sm"
                          @click="openVersionReview(ver.versionId)"
                        >
                          审核/诊断 v{{ ver.edition }}
                        </Button>
                      </div>
                    </TableCell>
                  </TableRow>
                </TableBody>
              </Table>
            </CardContent>
          </Card>
        </TabsContent>

        <!-- TAB 2: Version Review & Index Diagnosis -->
        <TabsContent value="review" class="flex flex-col gap-6">
          <Empty v-if="!activeVersion && !loadingVersion">
            <EmptyHeader>
              <EmptyMedia variant="icon">
                <FileTextIcon />
              </EmptyMedia>
              <EmptyTitle>尚未选择待查看的知识版本</EmptyTitle>
              <EmptyDescription>
                请在「资料入库与目录」页签中选择一个版本，查看其条款切片、索引诊断与审核操作。
              </EmptyDescription>
            </EmptyHeader>
          </Empty>

          <Card v-else-if="activeVersion">
            <CardHeader>
              <CardTitle>
                {{ activeVersion.sourceTitle }} · 版本 {{ activeVersion.edition }}
              </CardTitle>
              <CardDescription>
                {{ activeVersion.publisher }} · {{ activeVersion.publicOrigin }} · 文件：{{
                  activeVersion.originalFilename
                }}
              </CardDescription>
              <CardAction class="flex flex-wrap gap-2">
                <Badge :variant="statusVariant(activeVersion.status)">
                  {{ activeVersion.status }}
                </Badge>
                <Badge :variant="indexStatusVariant(activeVersion.indexStatus)">
                  索引: {{ activeVersion.indexStatus }}
                </Badge>
                <Badge variant="outline">
                  重试累计 {{ activeVersion.indexAttemptCount }} 次
                </Badge>
              </CardAction>
            </CardHeader>

            <CardContent class="flex flex-col gap-4">
              <Alert v-if="activeVersion.indexStatus === 'FAILED'" variant="destructive">
                <AlertCircleIcon />
                <AlertTitle>
                  索引失败步骤：{{ activeVersion.failureStep ?? 'UNKNOWN' }}
                </AlertTitle>
                <AlertDescription>
                  {{ activeVersion.failureMessage || '请排查源文件格式或重试入库，同来源既有有效版本不受影响。' }}
                </AlertDescription>
              </Alert>

              <div class="flex flex-wrap items-center gap-3 text-sm text-muted-foreground">
                <span>
                  适用范围：{{
                    activeVersion.scopeType === 'ALL_CAMPUSES'
                      ? '全校通用'
                      : activeVersion.campuses.map((c) => c.name).join('、')
                  }}
                </span>
                <span>·</span>
                <span>生效起点：{{ activeVersion.validFrom }}</span>
                <span>·</span>
                <span>失效时间：{{ activeVersion.validUntil ?? '长期有效' }}</span>
                <span>·</span>
                <span>
                  {{ activeVersion.clauseCount }} 条款 / {{ activeVersion.chunkCount }} 确定性分块
                </span>
              </div>

              <div class="flex flex-wrap gap-2">
                <Button
                  variant="outline"
                  size="sm"
                  :disabled="retryingIndex || activeVersion.status === 'WITHDRAWN'"
                  @click="handleRetryIndex"
                >
                  <Spinner v-if="retryingIndex" data-icon="inline-start" />
                  <RotateCcwIcon v-else data-icon="inline-start" />
                  重试解析与索引（不重复分块）
                </Button>
                <Button
                  variant="outline"
                  size="sm"
                  @click="
                    handleDownloadFile(activeVersion.fileId, activeVersion.originalFilename)
                  "
                >
                  <DownloadIcon data-icon="inline-start" />
                  授权下载原文件
                </Button>
              </div>

              <Separator />

              <!-- Review Actions -->
              <FieldGroup>
                <Field>
                  <FieldLabel for="kb-review-reason">审核理由</FieldLabel>
                  <Input
                    id="kb-review-reason"
                    v-model="reviewReasonInput"
                    placeholder="请填写启用或撤回该版本的审核说明"
                  />
                </Field>

                <FieldSet v-if="activeVersion.clauses.length > 0 && activeVersion.status !== 'WITHDRAWN'">
                  <FieldLegend>标注存在实质性改动的条款（可选，递增 materialRevision）</FieldLegend>
                  <div class="flex flex-wrap gap-4">
                    <label
                      v-for="clause in activeVersion.clauses"
                      :key="clause.clauseVersionId"
                      class="flex items-center gap-2 text-xs"
                    >
                      <Checkbox
                        :model-value="materialChangedKeys.includes(clause.clauseKey)"
                        @update:model-value="toggleMaterialClause(clause.clauseKey, $event)"
                      />
                      <span>{{ clause.clauseKey }}（{{ clause.clauseTitle }}）</span>
                    </label>
                  </div>
                </FieldSet>
              </FieldGroup>

              <div class="flex flex-wrap gap-2">
                <Button
                  :disabled="
                    reviewingVersion ||
                    activeVersion.indexStatus !== 'READY' ||
                    activeVersion.status === 'WITHDRAWN'
                  "
                  @click="handleReviewDecision('APPROVE')"
                >
                  <Spinner v-if="reviewingVersion" data-icon="inline-start" />
                  <CheckCircle2Icon v-else data-icon="inline-start" />
                  审核启用（APPROVE）
                </Button>
                <Button
                  variant="destructive"
                  :disabled="reviewingVersion || activeVersion.status === 'WITHDRAWN'"
                  @click="handleReviewDecision('WITHDRAW')"
                >
                  撤回版本（WITHDRAW）
                </Button>
              </div>

              <Separator />

              <!-- Parsed Clauses Table -->
              <Table v-if="activeVersion.clauses.length > 0">
                <TableHeader>
                  <TableRow>
                    <TableHead>条款编码</TableHead>
                    <TableHead>层级定位（Locator）</TableHead>
                    <TableHead>分块 / 实质版本</TableHead>
                    <TableHead class="text-right">原文</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  <TableRow v-for="clause in activeVersion.clauses" :key="clause.clauseVersionId">
                    <TableCell class="font-mono text-xs">{{ clause.clauseKey }}</TableCell>
                    <TableCell>
                      <div class="flex flex-col gap-1">
                        <span class="text-sm font-medium">{{ clause.locator }}</span>
                        <span class="line-clamp-2 text-xs text-muted-foreground">
                          {{ clause.originalText }}
                        </span>
                      </div>
                    </TableCell>
                    <TableCell class="text-xs text-muted-foreground">
                      {{ clause.chunkCount }} 块 · rev {{ clause.materialRevision }}
                    </TableCell>
                    <TableCell class="text-right">
                      <Button
                        variant="outline"
                        size="sm"
                        @click="openClauseDetail(clause.clauseVersionId)"
                      >
                        定位原文
                      </Button>
                    </TableCell>
                  </TableRow>
                </TableBody>
              </Table>
            </CardContent>
          </Card>
        </TabsContent>

        <!-- TAB 3: Scope-Filtered Search & Clause Provenance -->
        <TabsContent value="search" class="flex flex-col gap-6">
          <Card>
            <CardHeader>
              <CardTitle>范围过滤条款检索（pgvector）</CardTitle>
              <CardDescription>
                自动遵循顶部授权校区筛选，仅命中已审核启用（ACTIVE）、索引就绪（READY）且在有效期内的条款。
              </CardDescription>
            </CardHeader>
            <CardContent>
              <div class="grid gap-4 md:grid-cols-[1fr_220px_auto]">
                <Input
                  v-model="searchQueryInput"
                  placeholder="输入应急情景或条款关键词，如：东门地下通道积水警戒"
                  @keyup.enter="handleSearch"
                />
                <Select
                  :model-value="searchSourceIdInput"
                  @update:model-value="handleSearchSourceChange"
                >
                  <SelectTrigger aria-label="按来源筛选检索">
                    <SelectValue placeholder="全部公开来源" />
                  </SelectTrigger>
                  <SelectContent>
                    <SelectGroup>
                      <SelectLabel>知识来源</SelectLabel>
                      <SelectItem value="ALL">全部公开来源</SelectItem>
                      <SelectItem
                        v-for="src in sources"
                        :key="src.sourceId"
                        :value="src.sourceId"
                      >
                        {{ src.title }}
                      </SelectItem>
                    </SelectGroup>
                  </SelectContent>
                </Select>
                <Button :disabled="searching" @click="handleSearch">
                  <Spinner v-if="searching" data-icon="inline-start" />
                  <SearchIcon v-else data-icon="inline-start" />
                  检索条款
                </Button>
              </div>
            </CardContent>
          </Card>

          <div class="grid gap-6 lg:grid-cols-2">
            <!-- Hit List -->
            <Card>
              <CardHeader>
                <CardTitle>命中条款列表（{{ searchResults.length }}）</CardTitle>
                <CardDescription v-if="searchAsOf">
                  检索时点：{{ searchAsOf }}
                </CardDescription>
              </CardHeader>
              <CardContent class="flex flex-col gap-3">
                <Empty v-if="searchResults.length === 0">
                  <EmptyHeader>
                    <EmptyMedia variant="icon">
                      <SearchIcon />
                    </EmptyMedia>
                    <EmptyTitle>暂无匹配的现行有效条款</EmptyTitle>
                    <EmptyDescription>
                      请确认对应预案已完成入库索引并审核启用（ACTIVE），且适用范围覆盖当前校区。
                    </EmptyDescription>
                  </EmptyHeader>
                </Empty>

                <Card
                  v-for="hit in searchResults"
                  :key="hit.chunkId"
                  class="cursor-pointer transition-colors hover:bg-accent/40"
                  @click="openClauseDetail(hit.clauseVersionId)"
                >
                  <CardHeader>
                    <CardTitle class="text-sm">{{ hit.locator }}</CardTitle>
                    <CardDescription>
                      {{ hit.sourceTitle }} · v{{ hit.edition }} · {{ hit.publisher }}
                    </CardDescription>
                    <CardAction class="flex gap-1.5">
                      <Badge variant="secondary">相关度 {{ hit.score.toFixed(3) }}</Badge>
                      <Badge variant="outline">{{ hit.clauseKey }}</Badge>
                    </CardAction>
                  </CardHeader>
                  <CardContent class="text-xs text-muted-foreground">
                    {{ hit.snippet }}
                  </CardContent>
                </Card>
              </CardContent>
            </Card>

            <!-- Clause Provenance Detail -->
            <Card>
              <CardHeader>
                <CardTitle>条款原文与出处定位</CardTitle>
                <CardDescription>
                  支持溯源到具体文档版本、适用校区、效期、前后文及原始公开文件。
                </CardDescription>
              </CardHeader>
              <CardContent class="flex flex-col gap-4">
                <Empty v-if="!activeClause && !loadingClause">
                  <EmptyHeader>
                    <EmptyMedia variant="icon">
                      <FileTextIcon />
                    </EmptyMedia>
                    <EmptyTitle>点击左侧命中条款查看原文</EmptyTitle>
                    <EmptyDescription>
                      将展示完整条款原文、文档版本、适用校区与原文件下载入口。
                    </EmptyDescription>
                  </EmptyHeader>
                </Empty>

                <template v-else-if="activeClause">
                  <div class="flex flex-wrap items-center gap-2">
                    <Badge>{{ activeClause.clauseKey }}</Badge>
                    <Badge variant="outline">v{{ activeClause.version.edition }}</Badge>
                    <Badge :variant="statusVariant(activeClause.version.status)">
                      {{ activeClause.version.status }}
                    </Badge>
                    <Badge variant="secondary">
                      {{
                        activeClause.version.scopeType === 'ALL_CAMPUSES'
                          ? '全校通用'
                          : activeClause.version.campuses.map((c) => c.name).join('、')
                      }}
                    </Badge>
                  </div>

                  <div class="flex flex-col gap-1">
                    <h3 class="text-base font-semibold">{{ activeClause.locator }}</h3>
                    <p class="text-xs text-muted-foreground">
                      {{ activeClause.source.title }} · {{ activeClause.source.publisher }} ·
                      {{ activeClause.source.publicOrigin }}
                    </p>
                  </div>

                  <div class="rounded-lg border bg-muted/40 p-4 text-sm leading-relaxed whitespace-pre-wrap">
                    {{ activeClause.originalText }}
                  </div>

                  <div class="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
                    <span>生效时间：{{ activeClause.validFrom }}</span>
                    <span>失效时间：{{ activeClause.validUntil ?? '长期有效' }}</span>
                  </div>

                  <Separator />

                  <div class="flex flex-wrap items-center justify-between gap-2">
                    <div class="flex gap-2">
                      <Button
                        v-if="activeClause.prevClause"
                        variant="outline"
                        size="sm"
                        @click="openClauseDetail(activeClause.prevClause.clauseVersionId)"
                      >
                        上一条：{{ activeClause.prevClause.clauseKey }}
                      </Button>
                      <Button
                        v-if="activeClause.nextClause"
                        variant="outline"
                        size="sm"
                        @click="openClauseDetail(activeClause.nextClause.clauseVersionId)"
                      >
                        下一条：{{ activeClause.nextClause.clauseKey }}
                      </Button>
                    </div>
                    <Button
                      variant="outline"
                      size="sm"
                      @click="
                        handleDownloadFile(
                          activeClause.version.fileId,
                          activeClause.version.originalFilename,
                        )
                      "
                    >
                      <DownloadIcon data-icon="inline-start" />
                      下载原文件
                    </Button>
                  </div>
                </template>
              </CardContent>
            </Card>
          </div>
        </TabsContent>
      </Tabs>
    </template>
  </div>
</template>
