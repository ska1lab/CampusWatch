# Agent Assistance, Action Drafts & Task Dispatch Contract — `/api/v1/assistant/*`, `/api/v1/action-drafts/*`, `/api/v1/campuses/{campusId}/responders`, `/api/v1/incidents/{incidentId}/dispatches`, `/api/v1/tasks/*`

- **状态**：已冻结（Frozen）
- **版本**：v1
- **首交切片**：S06（[#12](https://github.com/ska1lab/CampusWatch/issues/12)）
- **涉及端**：`backend/`、`web/`、`mobile/`
- **用途**：冻结智能体只读编排运行（SSE 流式与非流式 JSON 双模式、断流恢复与工具步骤留痕）、行动草案队列与驳回、关键条款版本失效守卫、校区合格处置人员目录、经人工确认的整批协同任务派发，以及管理员/处置人员任务查询的跨端接口契约。

---

## 1. 通用约定

- **鉴权头**：所有接口均要求携带 `Authorization: Bearer <token>`，服务端实时校验会话有效性与账号启用状态。
- **时间格式**：所有时间字段统一为 ISO-8601 UTC 字符串（如 `"2026-12-05T09:00:00Z"`），业务落库时间戳统一截断至微秒精度。
- **错误信封**：沿用 [README.md](./README.md) 的 `{ code, message, traceId }` 与响应头 `X-Trace-Id`（含前置 4xx 校验错误，即使请求携带 `Accept: text/event-stream` 也返回标准 JSON 错误信封）。
- **只读智能体与零越权写入红线**：
  - 智能体工具集严格限定为只读查询与草案生成（`get_incident_summary`、`get_report_summary`、`search_active_clauses`、`list_campus_responders`），**绝不**直接写入 `notice`、`notice_delivery`、`incident_requirement`、`incident_task`、`risk_decision` 或 `incident_closure`。
  - 仅生成草案或确认草案时，正式通知与正式任务增量为零；必须由值班管理员分别审阅、确认并通过对应确定性执行接口提交后，才在事务内写入正式业务记录与唯一回执。
  - 智能体在 `DRAFT_NOTICE` 与 `DRAFT_TASKS` 模式下**分别**生成独立 `PUBLISH_NOTICE` 与 `DISPATCH_TASKS` 草案，绝不将通知发布与任务派发混在同一确认凭据中。
  - 智能体绝不代替管理员作出风险定级或结案决定。
- **双模式与断流恢复（遵守 [README.md](./README.md) 第 2 节）**：
  - `POST /api/v1/assistant/runs` 根据 `Accept` 请求头选择传输模式：
    - `Accept: text/event-stream`：返回 `200 OK`、`Content-Type: text/event-stream; charset=utf-8`、`Cache-Control: no-cache`、`Location: /api/v1/assistant/runs/{runId}`（CORS 已暴露 `Location`）。
    - `Accept: application/json` 或未指定 SSE：返回 `201 Created`（幂等重放返回 `200 OK`）、`Location: /api/v1/assistant/runs/{runId}`，响应体为完整的 `AssistantRunResponse`。
  - 流式响应统一使用 `event: delta`、`event: done`、`event: error` 与单行 JSON `data:`，正常或异常只发一个终帧。`delta` 为过程预览，完整工具调用日志、缺失事实追问、已核实材料与生成草案引用以 `GET /api/v1/assistant/runs/{runId}` 为单一事实源。
- **关键条款失效守卫**：
  - 草案修订支持附带 `citations`（写入 `draft_citation`），快照每条引用的 `clauseVersionId`、`clauseId`、`materialRevision`、`isCritical`、`supportedStatement`、`locator`、`edition`、`sourceTitle`。
  - 实时查询草案、人工确认与正式执行前，后端核验所有 `isCritical = true` 的引用：若对应知识版本不再为 `ACTIVE` + `READY`、条款已撤回（`withdrawn_at IS NOT NULL`）、已超出效期（`valid_from > now` 或 `valid_until <= now`），或逻辑条款 `kb_clause.material_revision` 已递增，则判定关键条款失效（`CRITICAL_CLAUSE_INVALIDATED`），拒绝确认或执行并返回 `409 STALE_CONFIRMATION`，要求管理员重新检索、修订并确认。
  - **已执行的任务或通知**：历史草案与确认记录永久保留执行当时的 `draft_citation` 快照，条款换版或撤回后仍可准确定位当时所用版本与原文位置。
- **关键写幂等**：
  - `POST /api/v1/incidents/{incidentId}/dispatches` **强制要求**请求头 `Idempotency-Key`（1–128 非空白字符，缺失返回 `422 VALIDATION_ERROR`）。
  - `POST /api/v1/assistant/runs`、`POST /api/v1/action-drafts`、`POST /api/v1/action-drafts/{draftId}/confirmations` **可选支持** `Idempotency-Key`。
  - 同操作者、同操作、同 `Idempotency-Key` + 相同请求摘要：安全重放并返回原结果（`200 OK`，不重复写入）；同键异内容返回 `409 IDEMPOTENCY_CONFLICT`。
- **受控文件下载扩展（对 [reports-incidents.md](./reports-incidents.md) §1 的补充）**：
  - `purpose = REPORT_ATTACHMENT` 且已关联到某 `incident` 的文件：除上传者本人和该事件管辖校区授权 `DUTY_ADMIN` 外，当前持有该事件未撤销任务（`incident_task.current_assignee_id = actor.accountId AND status <> 'CANCELLED'`）的 `RESPONDER` 也可下载；其他处置人员仍返回 `404 NOT_FOUND`。

### 枚举定义

| 枚举 | 取值 | 说明 |
| :--- | :--- | :--- |
| `AssistantContextType` | `INCIDENT`、`REPORT` | 智能体运行绑定的授权业务上下文 |
| `AssistantRunMode` | `INCIDENT_TRIAGE`、`DRAFT_NOTICE`、`DRAFT_TASKS`、`REPORT_FOLLOW_UP` | 运行模式：现场整理、拟定通知草案、拟定任务草案、本人上报追问 |
| `AssistantRunStatus` | `COMPLETED`、`NEEDS_CLARIFICATION`、`FAILED` | 运行终态 |
| `ToolCallOutcome` | `SUCCEEDED`、`FAILED` | 工具调用步骤结果 |
| `ActionType` | `PUBLISH_NOTICE`、`SET_RISK_LEVEL`、`DISPATCH_TASKS` | S06 新增 `DISPATCH_TASKS` |
| `DraftOrigin` | `MANUAL`、`ASSISTANT` | S06 正式启用 `ASSISTANT` |
| `TaskDispatchMode` | `NEW` | S06 交付新派 `NEW`（S07 扩展 `REASSIGN` / `REPLACE`） |
| `TaskStatus` | `ASSIGNED`、`IN_PROGRESS`、`SUBMITTED`、`ACCEPTED`、`CANCELLED` | 协同任务生命周期状态（S06 派发进入 `ASSIGNED`） |

### 错误码

| HTTP 状态码 | `code` | 说明 |
| :--- | :--- | :--- |
| `401` | `UNAUTHENTICATED` | 未登录、令牌无效/过期/已注销或账号禁用 |
| `403` | `FORBIDDEN` | 角色无权访问、显式传入未授权校区、权限已撤销或挪用他人确认凭据 |
| `404` | `NOT_FOUND` | 校区、事件、上报、运行、草案、确认凭据或任务不存在，或当前账号无权知晓 |
| `409` | `IDEMPOTENCY_CONFLICT` | 同一 `Idempotency-Key` 对应不同请求内容 |
| `409` | `VERSION_CONFLICT` | 草案/事件版本冲突、重复操作终态对象或状态不允许迁移 |
| `409` | `INCIDENT_NOT_GRADED` | 尝试对尚未人工定级（`currentRisk == null`）的事件确认或执行任务派发 |
| `409` | `RESPONDER_INELIGIBLE` | 所选派发清单中存在停用、非处置角色或不属于事件管辖校区的负责人（整批回滚，增量为零） |
| `409` | `STALE_CONFIRMATION` | 确认凭据已失效（草案新修订、事件版本变化、关键条款失效 `CRITICAL_CLAUSE_INVALIDATED`、动作/目标不匹配或已被其他请求消耗） |
| `422` | `VALIDATION_ERROR` | 必填字段缺失、空勾选清单、非法 `selectedItemIds`、缺失 `Idempotency-Key` 或无效枚举 |
| SSE `error` / `FAILED` | `LLM_TIMEOUT` | 模型调用超时，运行持久化为 `FAILED` 并保留已执行工具与核实材料 |
| SSE `error` / `FAILED` | `TOOL_TIMEOUT` | 只读工具调用超时，运行持久化为 `FAILED` 并标注 `failureStep` |
| SSE `error` / `FAILED` | `LLM_PROVIDER_ERROR` | 外部模型异常或结构化输出不可解析 |

---

## 2. 校区合格处置人员目录

### 2.1 查询校区有资格处置人员：`GET /api/v1/campuses/{campusId}/responders`

- **权限**：仅 `DUTY_ADMIN`，且对 `{campusId}` 具备管理授权（非管理员或无该校区授权返回 `403 FORBIDDEN`；校区不存在返回 `404 NOT_FOUND`）。
- **口径**：仅返回 `role = 'RESPONDER' AND active = TRUE AND home_campus_id = campusId` 的模拟账号，按 `(login ASC, id ASC)` 排序。
- **用途**：管理员在拟稿或修改派发清单时选择负责人；确认与正式派发时后端再次实时核验资格。

#### 成功响应：`200 OK`

```json
{
  "campusId": "11111111-1111-4111-8111-000000000001",
  "campusCode": "EAST",
  "campusName": "东校区",
  "directoryVersion": 1,
  "items": [
    {
      "accountId": "22222222-2222-4222-8222-000000000007",
      "login": "responder.east1",
      "displayName": "赵强（东校区处置员）",
      "homeCampusId": "11111111-1111-4111-8111-000000000001",
      "active": true
    },
    {
      "accountId": "22222222-2222-4222-8222-000000000008",
      "login": "responder.east2",
      "displayName": "孙伟（东校区处置员）",
      "homeCampusId": "11111111-1111-4111-8111-000000000001",
      "active": true
    }
  ]
}
```

---

## 3. Agent 运行接口（SSE / JSON 双模式）

### 3.1 发起智能体运行：`POST /api/v1/assistant/runs`

- **权限**：
  - `INCIDENT_TRIAGE`、`DRAFT_NOTICE`、`DRAFT_TASKS`：仅 `DUTY_ADMIN`，且 `contextType = INCIDENT` 并对目标 `incident.campusId` 具备管理授权（非管理员 `403 FORBIDDEN`，事件不存在或跨校区 `404 NOT_FOUND`）。
  - `REPORT_FOLLOW_UP`：`STUDENT_STAFF` 仅可对本人提交的上报发起（`contextType = REPORT`，访问他人上报返回 `404 NOT_FOUND`）；`DUTY_ADMIN` 可对授权校区内的上报发起（跨校区返回 `404 NOT_FOUND`）；`RESPONDER` 返回 `403 FORBIDDEN`。
- **幂等性**：支持可选请求头 `Idempotency-Key`。同操作者、同键同内容重放不重复创建 `assistant_run` 或草案（JSON 返回 `200 OK`，SSE 回放已有摘要并以 `replayed: true` 发终帧）；同键异内容返回 `409 IDEMPOTENCY_CONFLICT`。
- **重试与补充**：可传 `parentRunId` 指向同一上下文的前一次运行（用于补充追问事实或工具超时后重试）。

#### 请求体（`application/json`）

```json
{
  "contextType": "INCIDENT",
  "contextId": "cccccccc-cccc-4ccc-8ccc-000000000001",
  "mode": "DRAFT_TASKS",
  "instruction": "请结合东校区防汛预案与现场两份上报，拟定可执行的协同处置任务清单草案。",
  "parentRunId": null,
  "supplementFacts": {}
}
```

| 字段 | 类型 | 必填 | 说明 |
| :--- | :--- | :--- | :--- |
| `contextType` | `AssistantContextType` | 是 | `INCIDENT` 或 `REPORT` |
| `contextId` | UUID | 是 | 事件 ID 或上报 ID |
| `mode` | `AssistantRunMode` | 是 | `INCIDENT_TRIAGE`、`DRAFT_NOTICE`、`DRAFT_TASKS` 或 `REPORT_FOLLOW_UP` |
| `instruction` | string | 否 | 管理员指令或上报人补充说明（≤ 2000 字符） |
| `parentRunId` | UUID | 否 | 前次运行 ID（须同属该上下文且当前账号可见） |
| `supplementFacts` | `Record<string, string>` | 否 | 结构化补充事实（最多 20 项） |

#### SSE 模式成功响应：`200 OK`（`Accept: text/event-stream`）

响应头包含：`Content-Type: text/event-stream; charset=utf-8`、`Cache-Control: no-cache`、`Location: /api/v1/assistant/runs/{runId}`、`X-Trace-Id: <traceId>`。

正常完成事件流示例：

```text
event: delta
data: {"runId":"10000000-0000-4000-8000-000000000001","content":"已完成事件材料整理与东校区现行防汛预案检索，"}

event: delta
data: {"runId":"10000000-0000-4000-8000-000000000001","content":"并拟定 1 份含 2 项任务建议的派发草案供人工审核确认。"}

event: done
data: {"runId":"10000000-0000-4000-8000-000000000001","status":"COMPLETED","replayed":false,"generatedDraftIds":["55555555-5555-4555-8555-000000000010"],"usage":{"promptTokens":260,"completionTokens":148}}

```

工具或模型超时失败事件流示例（单终帧）：

```text
event: error
data: {"runId":"10000000-0000-4000-8000-000000000099","code":"TOOL_TIMEOUT","failureStep":"search_active_clauses","message":"知识检索工具调用超时，已保留已获取的现场核实材料，可重试或直接手工拟稿"}

```

#### JSON 兜底模式成功响应：`201 Created`（重放 `200 OK`）

响应头包含 `Location: /api/v1/assistant/runs/{runId}`，响应体与 `3.2 GET /api/v1/assistant/runs/{runId}` 同构。

---

### 3.2 查询智能体运行详情与断流恢复：`GET /api/v1/assistant/runs/{runId}`

- **权限**：发起人本人，或对该运行所属 `campusId` 具备管理授权的 `DUTY_ADMIN`；其余一律返回 `404 NOT_FOUND`。

#### 成功响应：`200 OK`

```json
{
  "runId": "10000000-0000-4000-8000-000000000001",
  "actorId": "22222222-2222-4222-8222-000000000002",
  "parentRunId": null,
  "contextType": "INCIDENT",
  "contextId": "cccccccc-cccc-4ccc-8ccc-000000000001",
  "campusId": "11111111-1111-4111-8111-000000000001",
  "mode": "DRAFT_TASKS",
  "status": "COMPLETED",
  "summaryText": "已整理东校区东门地下通道积水事件的 2 份现场上报，检索到现行有效防汛预案第 2 条，生成包含 2 项任务的派发草案（草案阶段正式任务增量为 0）。",
  "missingFacts": [],
  "verifiedMaterials": [
    {
      "kind": "INCIDENT_SUMMARY",
      "refId": "cccccccc-cccc-4ccc-8ccc-000000000001",
      "title": "东校区东门地下通道北侧入口（2 份上报，风险等级：HIGH）",
      "excerpt": "强降雨导致地下通道积水漫过脚踝，部分通行师生滞留。"
    }
  ],
  "toolCalls": [
    {
      "sequence": 1,
      "toolName": "get_incident_summary",
      "sanitizedArgs": { "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001" },
      "outcome": "SUCCEEDED",
      "resultSummary": { "campusCode": "EAST", "reportCount": 2, "currentRisk": "HIGH" },
      "errorCode": null,
      "errorMessage": null,
      "occurredAt": "2026-12-05T09:00:01Z"
    },
    {
      "sequence": 2,
      "toolName": "search_active_clauses",
      "sanitizedArgs": { "campusId": "11111111-1111-4111-8111-000000000001", "topK": 4 },
      "outcome": "SUCCEEDED",
      "resultSummary": { "hitCount": 2 },
      "errorCode": null,
      "errorMessage": null,
      "occurredAt": "2026-12-05T09:00:02Z"
    },
    {
      "sequence": 3,
      "toolName": "list_campus_responders",
      "sanitizedArgs": { "campusId": "11111111-1111-4111-8111-000000000001" },
      "outcome": "SUCCEEDED",
      "resultSummary": { "responderCount": 2 },
      "errorCode": null,
      "errorMessage": null,
      "occurredAt": "2026-12-05T09:00:03Z"
    }
  ],
  "generatedDraftIds": ["55555555-5555-4555-8555-000000000010"],
  "modelName": "deterministic-assistant-v1",
  "promptVersion": "assistant-s06-v1",
  "usage": { "promptTokens": 260, "completionTokens": 148 },
  "failureStep": null,
  "errorCode": null,
  "errorMessage": null,
  "createdAt": "2026-12-05T09:00:00Z",
  "completedAt": "2026-12-05T09:00:04Z"
}
```

---

## 4. 草案队列、任务派发草案扩展、关键条款引用与驳回

本节扩展 [notices.md](./notices.md) §3 与 [reports-incidents.md](./reports-incidents.md) §1，新增 `actionType = "DISPATCH_TASKS"`、`draft_citation` 关键条款守卫、`GET /api/v1/action-drafts` 与 `POST /api/v1/action-drafts/{draftId}/dismissals`。

### 4.1 共享数据结构：`TaskDispatchDraftPayload` 与 `DraftCitation`

#### `TaskDraftItem`

| 字段 | 类型 | 必填 | 校验规则 |
| :--- | :--- | :--- | :--- |
| `itemId` | `string` | 是 | 稳定草案项标识（1–64 字符，同修订内唯一，供确认时按 `selectedItemIds` 勾选） |
| `mode` | `TaskDispatchMode` | 是 | S06 固定为 `NEW` |
| `title` | `string` | 是 | 任务标题（去空白后 1–200 字符） |
| `requirementDescription` | `string` | 是 | 对应事件事项说明（1–500 字符） |
| `required` | `boolean` | 否 | 是否必办事项，默认 `true` |
| `assigneeId` | `string (UUID)` | 是 | 建议或选定负责人 ID（执行前与确认时校验实时校区与启用资格） |
| `acceptanceCriteria` | `string` | 是 | 完成与验收要求（1–1000 字符） |

#### `TaskDispatchDraftPayload`（用于 `actionType = "DISPATCH_TASKS"`，`targetRef = incidentId`）

```json
{
  "note": "暴雨积水现场先行封控并同步抽排",
  "items": [
    {
      "itemId": "task-item-1",
      "mode": "NEW",
      "title": "东门地下通道警戒线与绕行标识布设",
      "requirementDescription": "完成东门地下通道出入口警戒封控与北门绕行引导",
      "required": true,
      "assigneeId": "22222222-2222-4222-8222-000000000007",
      "acceptanceCriteria": "现场拉设警戒线并摆放绕行指示牌，回传现场确认照片"
    },
    {
      "itemId": "task-item-2",
      "mode": "NEW",
      "title": "东门地下通道移动抽水泵清淤抽排",
      "requirementDescription": "调派移动抽水泵完成通道积水抽排与排水口清淤",
      "required": true,
      "assigneeId": "22222222-2222-4222-8222-000000000008",
      "acceptanceCriteria": "通道积水降至路面以下且排水口畅通，回传抽排完成说明"
    }
  ]
}
```

#### `DraftCitationInput`（创建草案或追加修订时可选传入 `citations`）

| 字段 | 类型 | 必填 | 说明 |
| :--- | :--- | :--- | :--- |
| `clauseVersionId` | `string (UUID)` | 是 | 引用的现行条款版本 ID |
| `isCritical` | `boolean` | 否 | 默认 `true`；为 `true` 时受关键条款失效守卫约束 |
| `supportedStatement` | `string` | 是 | 该条款支持的拟稿/派发陈述（1–500 字符） |

#### `ActionDraftResponse` 扩展字段

在原有字段基础上新增（向后兼容）：
- `sourceRunId`: `string (UUID) | null`（若由 Agent 生成，指向 `assistant_run.id`）
- `dismissedBy`: `string (UUID) | null`、`dismissedAt`: `string | null`、`dismissReason`: `string | null`
- `citations`: `DraftCitationVO[]`（当前最新修订的条款引用列表，含实时 `validNow`、`invalidReason`、`recordedMaterialRevision`、`currentMaterialRevision`）
- `hasInvalidCriticalCitations`: `boolean`
- `eligibleResponders`: `CampusResponderVO[] | null`（仅 `DISPATCH_TASKS` 返回该事件管辖校区的实时合格处置人员目录，便于 Web 审阅与改选）

#### `ConfirmActionDraftRequest` 扩展字段

- `selectedItemIds`: `string[]`（`DISPATCH_TASKS` 必填，非空且每项均须属于当前修订 `items[].itemId`；`PUBLISH_NOTICE` / `SET_RISK_LEVEL` 可省略）。
- 确认 `DISPATCH_TASKS` 时：
  - 校验事件未结案且已人工定级（`currentRisk != null`，否则 `409 INCIDENT_NOT_GRADED`）；
  - 校验 `expectedTargetVersion == incident.version`（否则 `409 VERSION_CONFLICT`）；
  - 校验所有关键引用有效（否则 `409 STALE_CONFIRMATION`）；
  - 校验**所有已勾选 `selectedItemIds`** 的 `assigneeId` 均实时满足 `active = true && role = RESPONDER && homeCampusId == incident.campusId`（任一失格返回 `409 RESPONDER_INELIGIBLE`；未勾选项不阻断）。

---

### 4.2 查询管理员草案队列：`GET /api/v1/action-drafts`

- **权限**：仅 `DUTY_ADMIN`。仅返回当前管理员有权办理（涉及校区全部在授权范围内）的草案；显式传未授权 `campusId` 返回 `403 FORBIDDEN`。
- **Query 参数**：
  - `actionType`（可选：`PUBLISH_NOTICE` / `SET_RISK_LEVEL` / `DISPATCH_TASKS`）
  - `status`（可选：`DRAFT` / `CONFIRMED` / `EXECUTED` / `DISMISSED`）
  - `origin`（可选：`MANUAL` / `ASSISTANT`）
  - `targetRef`（可选 UUID，如按事件 ID 筛选）
  - `campusId`（可选 UUID）
  - `page`（默认 `1`，`>= 1`）
  - `size`（默认 `20`，`1–100`）
- **排序**：固定按 `(updated_at DESC, id DESC)`。

#### 成功响应：`200 OK`

```json
{
  "page": 1,
  "size": 20,
  "total": 1,
  "items": [
    {
      "draftId": "55555555-5555-4555-8555-000000000010",
      "sourceRunId": "10000000-0000-4000-8000-000000000001",
      "origin": "ASSISTANT",
      "actionType": "DISPATCH_TASKS",
      "targetRef": "cccccccc-cccc-4ccc-8ccc-000000000001",
      "status": "DRAFT",
      "currentRevisionNo": 1,
      "authorId": "22222222-2222-4222-8222-000000000002",
      "titleSummary": "任务派发草案（2 项）",
      "citationCount": 1,
      "hasInvalidCriticalCitations": false,
      "createdAt": "2026-12-05T09:00:04Z",
      "updatedAt": "2026-12-05T09:00:04Z"
    }
  ]
}
```

---

### 4.3 管理员驳回草案：`POST /api/v1/action-drafts/{draftId}/dismissals`

- **权限**：仅 `DUTY_ADMIN`，且对该草案具备可见与办理范围（不可见返回 `404 NOT_FOUND`）。
- **规则**：
  - 须提交 `expectedRevisionNo` 匹配当前 `currentRevisionNo` 且草案状态为 `DRAFT` 或 `CONFIRMED`（已执行或已驳回返回 `409 VERSION_CONFLICT`）。
  - `reason` 必填（1–500 字符）。
  - 成功后将草案置为 `DISMISSED`、记录 `dismissedBy`/`dismissedAt`/`dismissReason`，并写入审计事实 `ACTION_DRAFT_DISMISSED`。已关联的未执行确认凭据实时变为 `STALE`（`DRAFT_DISMISSED`）。

#### 请求体（`application/json`）

```json
{
  "expectedRevisionNo": 1,
  "reason": "现场核实未见火情，无需下发处置任务"
}
```

#### 成功响应：`200 OK`

返回更新后的完整 `ActionDraftResponse`（`status: "DISMISSED"`）。

---

## 5. 整批任务派发与任务查询接口

### 5.1 经人工确认整批派发任务：`POST /api/v1/incidents/{incidentId}/dispatches`

- **权限**：仅 `DUTY_ADMIN`，实时具备 `incident.campusId` 管理授权，且必须是该 `confirmationId` 的原确认人（挪用他人凭据或授权被撤销返回 `403 FORBIDDEN`，不可见事件返回 `404 NOT_FOUND`）。
- **幂等键**：**强制要求**请求头 `Idempotency-Key`（缺失返回 `422 VALIDATION_ERROR`）。
- **整批原子性与守卫**：
  1. 锁定 `incident` 与 `action_confirmation`；同操作者同 `Idempotency-Key` 同内容或同确认凭据同内容重试，经权限复核后返回已有回执与任务清单（`200 OK`, `replayed: true`）；同键异内容返回 `409 IDEMPOTENCY_CONFLICT`。
  2. 核验 `confirmation.actionType == DISPATCH_TASKS`、`confirmation.targetRef == incidentId`、草案修订未被新修订覆盖或驳回、`incident.phase != CLOSED`。
  3. 核验事件已人工定级（`incident.currentRisk != null`，否则 `409 INCIDENT_NOT_GRADED`）。
  4. 核验 `incident.version == expectedIncidentVersion == confirmation.expectedTargetVersion`（否则 `409 STALE_CONFIRMATION`）。
  5. 核验该草案修订的所有 `isCritical = true` 引用仍现行有效且 `material_revision` 未变更（否则 `409 STALE_CONFIRMATION`）。
  6. 逐项核验所选清单中的全部 `assigneeId` 均实时满足 `active = true && role = RESPONDER && homeCampusId == incident.campusId`；**任一失格则拒绝并整事务回滚（`409 RESPONDER_INELIGIBLE`），正式任务、事项、事件阶段与成功回执增量为零**。
  7. 全部通过后在同一事务内：为每个勾选项写入 `incident_requirement` 与 `incident_task`（`status = ASSIGNED`）、将 `incident.phase` 由 `ACCEPTED` 推进至 `IN_PROGRESS` 并递增 `incident.version`、标记草案为 `EXECUTED`、写入审计事实与唯一批次 `command_receipt`（`operation = DISPATCH_INCIDENT_TASKS`）。

#### 请求头与请求体

- Header: `Idempotency-Key: dispatch-rain-east-001`
- Body (`application/json`):

```json
{
  "confirmationId": "77777777-7777-4777-8777-000000000010",
  "expectedIncidentVersion": 3
}
```

#### 成功响应：`201 Created`（首次执行） / `200 OK`（安全重放）

```json
{
  "replayed": false,
  "receiptId": "88888888-8888-4888-8888-000000000010",
  "confirmationId": "77777777-7777-4777-8777-000000000010",
  "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
  "incidentPhase": "IN_PROGRESS",
  "incidentVersion": 4,
  "dispatchedAt": "2026-12-05T09:05:00Z",
  "tasks": [
    {
      "taskId": "90000000-0000-4000-8000-000000000001",
      "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
      "requirementId": "91000000-0000-4000-8000-000000000001",
      "campusId": "11111111-1111-4111-8111-000000000001",
      "campusCode": "EAST",
      "campusName": "东校区",
      "title": "东门地下通道警戒线与绕行标识布设",
      "requirementDescription": "完成东门地下通道出入口警戒封控与北门绕行引导",
      "required": true,
      "currentAssigneeId": "22222222-2222-4222-8222-000000000007",
      "currentAssigneeLogin": "responder.east1",
      "currentAssigneeName": "赵强（东校区处置员）",
      "status": "ASSIGNED",
      "acceptanceCriteria": "现场拉设警戒线并摆放绕行指示牌，回传现场确认照片",
      "sourceDraftItemId": "55555555-5555-4555-8555-000000000010:task-item-1",
      "dispatchConfirmationId": "77777777-7777-4777-8777-000000000010",
      "dispatchedAt": "2026-12-05T09:05:00Z",
      "version": 1
    }
  ]
}
```

#### 失败样例 A：`409 RESPONDER_INELIGIBLE`（整批回滚，正式任务增量为零）

```json
{
  "code": "RESPONDER_INELIGIBLE",
  "message": "所选派发清单中存在无资格负责人（task-item-2: responder.west1 不属于东校区或已停用），整批派发已取消，未生成任何正式任务",
  "traceId": "d4e5f6a7-1111-4222-8333-444455556666"
}
```

#### 失败样例 B：`409 STALE_CONFIRMATION`（关键条款已失效或实质变更）

```json
{
  "code": "STALE_CONFIRMATION",
  "message": "确认凭据依赖的关键条款已失效或发生实质变更，请重新检索现行预案、修订草案并重新确认",
  "traceId": "e5f6a7b8-1111-4222-8333-444455556666"
}
```

---

### 5.2 查询协同任务列表：`GET /api/v1/tasks`

- **权限**：
  - `DUTY_ADMIN`：仅返回 `incident.campus_id` 在授权校区内的任务；显式传未授权 `campusId` 返回 `403 FORBIDDEN`，传不可见 `incidentId` 返回 `404 NOT_FOUND`。
  - `RESPONDER`：仅返回 `current_assignee_id = 当前账号` 的本人任务；若显式传入非本人 `assigneeId` 或越权 `campusId` 返回 `403 FORBIDDEN`。
  - `STUDENT_STAFF`：`403 FORBIDDEN`。
- **Query 参数**：
  - `incidentId`（可选 UUID）
  - `campusId`（可选 UUID）
  - `assigneeId`（可选 UUID）
  - `status`（可选：`ASSIGNED` / `IN_PROGRESS` / `SUBMITTED` / `ACCEPTED` / `CANCELLED`）
  - `page`（默认 `1`，`>= 1`）
  - `size`（默认 `20`，`1–100`）
- **排序**：固定按 `(dispatched_at DESC, id DESC)`。

#### 成功响应：`200 OK`

```json
{
  "page": 1,
  "size": 20,
  "total": 1,
  "items": [
    {
      "taskId": "90000000-0000-4000-8000-000000000001",
      "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
      "requirementId": "91000000-0000-4000-8000-000000000001",
      "campusId": "11111111-1111-4111-8111-000000000001",
      "campusCode": "EAST",
      "campusName": "东校区",
      "incidentLocationSummary": "东校区东门地下通道北侧入口",
      "incidentPhase": "IN_PROGRESS",
      "incidentRisk": "HIGH",
      "title": "东门地下通道警戒线与绕行标识布设",
      "requirementDescription": "完成东门地下通道出入口警戒封控与北门绕行引导",
      "required": true,
      "currentAssigneeId": "22222222-2222-4222-8222-000000000007",
      "currentAssigneeLogin": "responder.east1",
      "currentAssigneeName": "赵强（东校区处置员）",
      "status": "ASSIGNED",
      "acceptanceCriteria": "现场拉设警戒线并摆放绕行指示牌，回传现场确认照片",
      "sourceDraftItemId": "55555555-5555-4555-8555-000000000010:task-item-1",
      "dispatchConfirmationId": "77777777-7777-4777-8777-000000000010",
      "dispatchedAt": "2026-12-05T09:05:00Z",
      "version": 1
    }
  ]
}
```

---

### 5.3 查询单条任务详情：`GET /api/v1/tasks/{taskId}`

- **权限**：
  - `DUTY_ADMIN`：对任务所属事件校区具备管理授权（否则 `404 NOT_FOUND`）。
  - `RESPONDER`：仅 `current_assignee_id == 当前账号` 可查看（他人任务或不存在均返回 `404 NOT_FOUND`）。
  - `STUDENT_STAFF`：`403 FORBIDDEN`。
- **内容**：返回任务本身、必办事项说明、完成要求、必要事件摘要（不暴露无关上报人隐私细节）、可下载的关联现场附件清单，以及派发时所依据的历史条款引用快照（换版后仍可定位当时依据）。

#### 成功响应：`200 OK`

```json
{
  "taskId": "90000000-0000-4000-8000-000000000001",
  "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
  "requirementId": "91000000-0000-4000-8000-000000000001",
  "campusId": "11111111-1111-4111-8111-000000000001",
  "campusCode": "EAST",
  "campusName": "东校区",
  "title": "东门地下通道警戒线与绕行标识布设",
  "requirementDescription": "完成东门地下通道出入口警戒封控与北门绕行引导",
  "required": true,
  "currentAssigneeId": "22222222-2222-4222-8222-000000000007",
  "currentAssigneeLogin": "responder.east1",
  "currentAssigneeName": "赵强（东校区处置员）",
  "status": "ASSIGNED",
  "acceptanceCriteria": "现场拉设警戒线并摆放绕行指示牌，回传现场确认照片",
  "sourceDraftItemId": "55555555-5555-4555-8555-000000000010:task-item-1",
  "dispatchConfirmationId": "77777777-7777-4777-8777-000000000010",
  "dispatchedBy": "22222222-2222-4222-8222-000000000002",
  "dispatchedByName": "李华（东校区值班管理员）",
  "dispatchedAt": "2026-12-05T09:05:00Z",
  "version": 1,
  "incidentSummary": {
    "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
    "campusId": "11111111-1111-4111-8111-000000000001",
    "campusCode": "EAST",
    "campusName": "东校区",
    "locationSummary": "东校区东门地下通道北侧入口",
    "phase": "IN_PROGRESS",
    "currentRisk": "HIGH",
    "primaryWarningTitle": "东校区暴雨黄色预警（东门积水提醒）",
    "acceptedAt": "2026-12-05T08:35:00Z"
  },
  "attachments": [],
  "basisCitations": [
    {
      "clauseVersionId": "66666666-6666-4666-8666-000000000002",
      "clauseId": "77777777-7777-4777-8777-000000000002",
      "recordedMaterialRevision": 1,
      "isCritical": true,
      "supportedStatement": "东门地下通道积水需先拉设警戒线并引导绕行北门",
      "locator": "第2章 现场处置 > 第2条 东门地下通道积水警戒与排水",
      "edition": "2026.1",
      "sourceTitle": "东校区暴雨防汛应急预案"
    }
  ]
}
```
