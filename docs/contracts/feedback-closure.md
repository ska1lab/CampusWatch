# Task Feedback, Review, Cancellation, Closure & Incident Timeline Contract — `/api/v1/tasks/{taskId}/feedback`, `/api/v1/tasks/{taskId}/reviews`, `/api/v1/tasks/{taskId}/cancellations`, `/api/v1/incidents/{incidentId}/closures`, `/api/v1/incidents/{incidentId}/timeline`

- **状态**：已冻结（Frozen）
- **版本**：v1
- **首交切片**：S07（[#13](https://github.com/ska1lab/CampusWatch/issues/13)）
- **涉及端**：`backend/`、`web/`、`mobile/`
- **用途**：冻结协同任务进度与结果反馈、管理员验收/退回、有因撤销（普通撤销 `CANCEL_TASK` 与必办撤销并豁免 `CANCEL_AND_WAIVE`）、经人工确认的正常结案与零任务结案，以及事件基本时间线接口；同时扩展 `DISPATCH_TASKS` 草案与 `POST /api/v1/incidents/{incidentId}/dispatches` 以支持同任务改派（`REASSIGN`）与同事项撤销并接替（`REPLACE`），并补充 `FEEDBACK_ATTACHMENT` / `VERIFICATION_EVIDENCE` 受控文件下载关系。

---

## 1. 通用约定

- **鉴权头**：所有接口均要求携带 `Authorization: Bearer <token>`，服务端实时校验会话有效性与账号启用状态。
- **时间格式**：所有时间字段统一为 ISO-8601 UTC 字符串（如 `"2026-12-05T10:30:00Z"`），业务落库时间戳统一截断至微秒精度。
- **错误信封**：沿用 [README.md](./README.md) 的 `{ code, message, traceId }` 及响应头 `X-Trace-Id`。
- **关键写幂等**：
  - `POST /api/v1/tasks/{taskId}/cancellations` 与 `POST /api/v1/incidents/{incidentId}/closures` **强制要求**请求头 `Idempotency-Key`（1–128 非空白字符，缺失返回 `422 VALIDATION_ERROR`）。
  - `POST /api/v1/tasks/{taskId}/feedback` 与 `POST /api/v1/tasks/{taskId}/reviews` **可选支持**请求头 `Idempotency-Key`（建议客户端每次提交自动携带）。
  - 同操作者、同操作、同 `Idempotency-Key` + 相同请求摘要：经权限复核后安全重放并返回原结果（`200 OK`, `replayed: true`）；同键异内容返回 `409 IDEMPOTENCY_CONFLICT`。
- **全局锁序与并发守卫**：
  - 涉及事件与任务的写事务统一遵循 `incident -> action_confirmation -> incident_task(按 id 升序) -> incident_requirement` 的行锁顺序，消除验收/撤销竞争与派发/结案竞争下的死锁与脏写。
  - 所有失败的鉴权拒绝、版本冲突、确认不匹配与结案前置拦截均在独立事务记录 `operation_attempt`（`outcome = REJECTED`），原任务、事项与事件行保持不变。
- **受控文件下载扩展（对 [knowledge.md](./knowledge.md) §2.2 与 [assistant-tasks.md](./assistant-tasks.md) §1 的补充）**：
  - `purpose = FEEDBACK_ATTACHMENT`：上传者本人始终可下载；已绑定至某条 `task_feedback` 时，对该任务所属事件管辖校区具备管理授权的 `DUTY_ADMIN` 以及当前持有该任务（`incident_task.current_assignee_id = actor.accountId`）的 `RESPONDER` 可下载；其余账号一律返回 `404 NOT_FOUND`。
  - `purpose = VERIFICATION_EVIDENCE`：上传者本人始终可下载；已绑定至某条 `incident_closure`（`closure_attachment`）时，对该事件管辖校区具备管理授权的 `DUTY_ADMIN` 可下载；师生与处置人员一律返回 `404 NOT_FOUND`。

### 枚举定义

| 枚举 | 取值 | 说明 |
| :--- | :--- | :--- |
| `ActionType` | `PUBLISH_NOTICE`、`SET_RISK_LEVEL`、`DISPATCH_TASKS`、`CANCEL_TASK`、`CANCEL_AND_WAIVE`、`CLOSE_INCIDENT` | S07 新增后三种人工确认动作 |
| `TaskDispatchMode` | `NEW`、`REASSIGN`、`REPLACE` | S07 扩展同任务改派 `REASSIGN` 与同事项撤销并接替 `REPLACE` |
| `TaskFeedbackKind` | `PROGRESS`、`FINAL_RESULT` | 处置进度说明或最终结果提交 |
| `TaskReviewResult` | `ACCEPT`、`REJECT` | 管理员对当前待验收最终结果的验收通过或退回补充 |
| `TaskCancellationMode` | `CANCEL_TASK`、`CANCEL_AND_WAIVE` | 可选任务普通撤销，或必办任务撤销并同时豁免必办事项 |
| `ClosureMode` | `NORMAL`、`ZERO_TASK` | 曾派发任务后的正常结案，或从未派发任务的零任务结案 |

### 错误码

| HTTP 状态码 | `code` | 说明 |
| :--- | :--- | :--- |
| `401` | `UNAUTHENTICATED` | 未登录、令牌无效/过期/已注销或账号禁用 |
| `403` | `FORBIDDEN` | 角色无权访问、授权已撤销或挪用他人确认凭据 |
| `404` | `NOT_FOUND` | 事件、任务、反馈、附件或确认凭据不存在，或当前账号无权知晓（含改派后旧负责人再次提交反馈） |
| `409` | `IDEMPOTENCY_CONFLICT` | 同一 `Idempotency-Key` 对应不同请求内容 |
| `409` | `VERSION_CONFLICT` | 事件/任务版本冲突、状态不允许迁移、重复验收旧反馈、普通撤销作用于未豁免必办事项、或对已结案事件执行写操作 |
| `409` | `STALE_CONFIRMATION` | 确认凭据动作类型不匹配（如普通撤销凭据冒充豁免）、目标/事项/版本不匹配、草案已修订/驳回、关键条款失效或凭据已被消耗 |
| `409` | `RESPONDER_INELIGIBLE` | 改派或接替目标负责人不具备该事件管辖校区的有效处置资格 |
| `409` | `CLOSURE_PRECONDITION_FAILED` | 未满足结案条件（存在未通过验收的必办事项、存在在办可选任务、曾派过任务却请求零任务结案、或从未派过任务却请求正常结案） |
| `422` | `VALIDATION_ERROR` | 必填字段缺失（如缺豁免理由 `waiverReason`、退回缺 `reason`、零任务结案缺 `noTaskReason` 或核实材料、缺失 `Idempotency-Key`、附件用途不符） |

---

## 2. 派发草案与整批派发扩展（`REASSIGN` / `REPLACE`）

本节扩展 [assistant-tasks.md](./assistant-tasks.md) §4.1 与 §5.1。

### 2.1 `TaskDraftItem` 扩展字段

| 字段 | 类型 | 必填 | 说明 |
| :--- | :--- | :--- | :--- |
| `itemId` | `string` | 是 | 稳定草案项标识（1–64 字符，同修订内唯一） |
| `mode` | `TaskDispatchMode` | 是 | `NEW`、`REASSIGN` 或 `REPLACE` |
| `targetTaskId` | `string (UUID) \| null` | `REASSIGN` / `REPLACE` 必填 | 待改派或待撤销并接替的在办任务 ID（`NEW` 须为 `null`） |
| `expectedTaskVersion` | `integer \| null` | `REASSIGN` / `REPLACE` 必填 | 所审旧任务的当前版本号（`>= 1`） |
| `reason` | `string \| null` | `REASSIGN` / `REPLACE` 必填 | 改派或接替理由（1–500 字符） |
| `title` | `string` | 是 | 任务标题（1–200 字符） |
| `requirementDescription` | `string` | `NEW` 必填 | 事项说明（`REASSIGN` / `REPLACE` 沿用原任务绑定事项） |
| `required` | `boolean` | 否 | 仅 `NEW` 生效，默认 `true` |
| `assigneeId` | `string (UUID)` | 是 | 新负责人 ID（须实时满足同校区启用 `RESPONDER`） |
| `acceptanceCriteria` | `string` | 是 | 完成与验收要求（1–1000 字符） |

### 2.2 `REASSIGN` 与 `REPLACE` 执行守卫

在 `POST /api/v1/action-drafts/{draftId}/confirmations` 与 `POST /api/v1/incidents/{incidentId}/dispatches` 中：
- 同一批选中项中不得重复指向同一 `targetTaskId`（否则 `422 VALIDATION_ERROR`）。
- `targetTaskId` 必须属于 `incidentId`，状态为 `ASSIGNED` / `IN_PROGRESS` / `SUBMITTED`（终态 `ACCEPTED` / `CANCELLED` 返回 `409 VERSION_CONFLICT`），且 `task.version == expectedTaskVersion`（否则 `409 STALE_CONFIRMATION`）。
- **`REASSIGN`（同任务改派）**：
  - 沿用同一 `incident_task` 行，更新 `current_assignee_id = item.assigneeId`、`status = 'ASSIGNED'`、`title`、`acceptance_criteria`、`last_reassigned_confirmation_id = confirmationId`，递增 `version` 与 `assignment_version`。
  - 保留历任负责人的 `task_feedback`；旧负责人立即失去写权限（后续再提交反馈返回 `404 NOT_FOUND`）；新负责人须重新提交结果。
  - 写入审计事实 `TASK_REASSIGNED`（记录前/后负责人、状态及理由）。
- **`REPLACE`（同事项撤销并接替）**：
  - 同一事务内先将旧任务更新为 `status = 'CANCELLED'`、`cancel_confirmation_id = confirmationId`、递增 `version`；再沿用原 `requirement_id` 插入新任务（`status = 'ASSIGNED'`、`replaces_task_id = oldTask.id`、`dispatch_confirmation_id = confirmationId`、`assignment_version = 1`）。
  - 满足同一事项至多一项未撤销任务约束（`uq_incident_task_active_requirement`）。
  - 写入审计事实 `TASK_CANCELLED`（旧任务）与 `TASK_DISPATCHED`（接替任务，带 `replacesTaskId`），整批记唯一 `command_receipt`。
  - 接替任务未验收通过前，原必办事项仍未满足，结案受阻。

---

## 3. 新增人工确认草案类型（`CANCEL_TASK` / `CANCEL_AND_WAIVE` / `CLOSE_INCIDENT`）

本节扩展 `POST /api/v1/action-drafts`、`POST /api/v1/action-drafts/{draftId}/revisions`、`POST /api/v1/action-drafts/{draftId}/confirmations` 与 `GET /api/v1/confirmations/{confirmationId}`。

### 3.1 `CANCEL_TASK` 与 `CANCEL_AND_WAIVE` 草案

- **`targetRef`**：目标任务 `taskId`。
- **`expectedTargetVersion`（确认时）**：目标任务当前 `task.version`。
- **Payload（`TaskCancellationDraftPayload`）**：

```json
{
  "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
  "expectedIncidentVersion": 4,
  "reason": "现场积水已通过主泵排干，经值班员复核不再需要额外人工导流",
  "waiverReason": "经物业与防汛负责人现场核实，该项必办导流事项已无需履行"
}
```

| 字段 | 类型 | 必填 | 规则 |
| :--- | :--- | :--- | :--- |
| `incidentId` | `string (UUID)` | 是 | 须与任务实际所属事件一致 |
| `expectedIncidentVersion` | `integer` | 是 | 所审事件当前版本号（`>= 1`） |
| `reason` | `string` | 是 | 撤销理由（1–1000 字符） |
| `waiverReason` | `string \| null` | `CANCEL_AND_WAIVE` 必填 | 必办事项豁免理由（1–1000 字符；`CANCEL_AND_WAIVE` 缺失或全空白返回 `422 VALIDATION_ERROR`） |

- **确认守卫**：
  - 任务须处于 `ASSIGNED` / `IN_PROGRESS` / `SUBMITTED`，所属事件未结案，且 `task.version == expectedTargetVersion`、`incident.version == payload.expectedIncidentVersion`。
  - `CANCEL_TASK` 仅适用于可选事项（`requirement.required == false` 或已豁免）；若指向未豁免的必办事项返回 `409 VERSION_CONFLICT`。
  - `CANCEL_AND_WAIVE` 仅适用于尚未豁免的必办事项（`requirement.required == true && waivedAt == null`）；若指向可选事项返回 `409 VERSION_CONFLICT`。
  - 确认快照 `ReviewedTaskCancellationSnapshot` 固定 `incidentId`、`incidentCampusId`、`incidentVersion`、`taskId`、`taskVersion`、`taskTitle`、`taskStatus`、`requirementId`、`requirementDescription`、`required`、`mode`、`reason`、`waiverReason`。

### 3.2 `CLOSE_INCIDENT` 草案

- **`targetRef`**：目标事件 `incidentId`。
- **`expectedTargetVersion`（确认时）**：事件当前 `incident.version`。
- **Payload（`CloseIncidentDraftPayload`）**：

```json
{
  "mode": "ZERO_TASK",
  "conclusion": "经消防值班员到场核查教学楼三层配电间及楼道，未发现明火与烟源，系施工粉尘触发误报。",
  "noTaskReason": "现场核实无火情且无安全隐患，无需派发处置任务。",
  "verifiedEvidenceRefs": [
    {
      "title": "三层配电间现场核查记录",
      "summary": "红外测温与烟感复位正常，无明火无焦糊味",
      "refType": "FIELD_VERIFICATION",
      "refId": null
    }
  ],
  "attachmentIds": ["33333333-3333-4333-8333-000000000099"]
}
```

| 字段 | 类型 | 必填 | 规则 |
| :--- | :--- | :--- | :--- |
| `mode` | `ClosureMode` | 是 | `NORMAL` 或 `ZERO_TASK` |
| `conclusion` | `string` | 是 | 事件核实与结案结论（1–2000 字符） |
| `noTaskReason` | `string \| null` | `ZERO_TASK` 必填 | 无需派发任务理由（1–1000 字符；`ZERO_TASK` 缺失返回 `422 VALIDATION_ERROR`） |
| `verifiedEvidenceRefs` | `ClosureEvidenceRef[]` | 否 | 核实材料摘要列表（最多 20 项；`ZERO_TASK` 时与 `attachmentIds` 至少提供其一，否则 `422 VALIDATION_ERROR`） |
| `attachmentIds` | `string[] (UUID)` | 否 | 最多 10 个，须为当前管理员上传、校验通过且 `purpose = VERIFICATION_EVIDENCE` 的文件 |

- **确认守卫**：实时校验结案前置条件（见 §6.1）；任一条件不满足返回 `409 CLOSURE_PRECONDITION_FAILED`。

---

## 4. 任务反馈与验收接口

### 4.1 当前负责人提交进度或最终结果：`POST /api/v1/tasks/{taskId}/feedback`

- **权限**：仅 `RESPONDER` 且为该任务当前负责人（`current_assignee_id == actor.accountId`）；非处置人员返回 `403 FORBIDDEN`，他人任务或改派后失去负责权的旧负责人返回 `404 NOT_FOUND`。
- **幂等性**：可选请求头 `Idempotency-Key`。
- **状态迁移**：
  - 允许在 `ASSIGNED` 或 `IN_PROGRESS` 提交反馈；`SUBMITTED`、`ACCEPTED`、`CANCELLED` 或事件已 `CLOSED` 返回 `409 VERSION_CONFLICT`。
  - `kind = PROGRESS`：`ASSIGNED -> IN_PROGRESS`，`IN_PROGRESS -> IN_PROGRESS`。
  - `kind = FINAL_RESULT`：`ASSIGNED / IN_PROGRESS -> SUBMITTED`（进入待验收）。
  - `expectedTaskVersion` 须匹配 `task.version`（否则 `409 VERSION_CONFLICT`）。
  - `attachmentIds` 可选（最多 10 个），须由当前负责人上传、`validation_status = PASSED` 且 `purpose = FEEDBACK_ATTACHMENT`。

#### 请求体（`application/json`）

```json
{
  "kind": "FINAL_RESULT",
  "content": "已完成东门地下通道南北两侧警戒线拉设并放置绕行指引牌，现场通行秩序恢复。",
  "expectedTaskVersion": 1,
  "attachmentIds": ["44444444-4444-4444-8444-000000000001"]
}
```

#### 成功响应：`201 Created`（同键重放 `200 OK`）

```json
{
  "replayed": false,
  "feedback": {
    "feedbackId": "f1000000-0000-4000-8000-000000000001",
    "taskId": "90000000-0000-4000-8000-000000000001",
    "authorId": "22222222-2222-4222-8222-000000000007",
    "authorName": "赵强（东校区处置员）",
    "kind": "FINAL_RESULT",
    "content": "已完成东门地下通道南北两侧警戒线拉设并放置绕行指引牌，现场通行秩序恢复。",
    "assignmentVersion": 1,
    "taskVersion": 2,
    "submittedAt": "2026-12-05T09:20:00Z",
    "attachments": [
      {
        "fileId": "44444444-4444-4444-8444-000000000001",
        "originalFilename": "barrier-site.jpg",
        "mediaType": "image/jpeg",
        "size": 102400,
        "createdAt": "2026-12-05T09:20:00Z"
      }
    ],
    "review": null
  },
  "task": {
    "taskId": "90000000-0000-4000-8000-000000000001",
    "status": "SUBMITTED",
    "version": 2,
    "assignmentVersion": 1
  }
}
```

> 注：实际响应中的 `task` 为完整 `TaskDetailResponse`（含扩展字段 `assignmentVersion`、`cancelConfirmationId`、`replacesTaskId`、`requirementWaived`、`requirementWaivedAt`、`requirementWaiverReason`、`feedbacks`）。

---

### 4.2 管理员审核当前待验收结果：`POST /api/v1/tasks/{taskId}/reviews`

- **权限**：仅 `DUTY_ADMIN`，且对任务所属事件管辖校区具备管理授权（非管理员 `403 FORBIDDEN`，跨校区或不存在 `404 NOT_FOUND`）。
- **幂等性**：可选请求头 `Idempotency-Key`。
- **状态迁移与守卫**：
  - 任务须处于 `SUBMITTED` 且所属事件未结案（否则 `409 VERSION_CONFLICT`）。
  - `expectedTaskVersion` 须匹配 `task.version`（否则 `409 VERSION_CONFLICT`）。
  - `feedbackId` 必须是本任务**当前 `assignmentVersion` 下最新一条未评审的 `FINAL_RESULT` 反馈**（尝试验收 `PROGRESS`、旧轮次或已评审反馈均返回 `409 VERSION_CONFLICT`）。
  - `result = ACCEPT`：`SUBMITTED -> ACCEPTED`（终态），`reason` 可选（≤ 1000 字符）；**绝不自动结案事件**。
  - `result = REJECT`：`SUBMITTED -> IN_PROGRESS`，`reason` 必填（1–1000 字符，缺失返回 `422 VALIDATION_ERROR`），处置人员可补充后再次提交结果。

#### 请求体（`application/json`）

```json
{
  "feedbackId": "f1000000-0000-4000-8000-000000000001",
  "result": "ACCEPT",
  "reason": "现场照片与绕行标识核对符合防汛预案完成要求",
  "expectedTaskVersion": 2
}
```

#### 成功响应：`201 Created`（同键重放 `200 OK`）

```json
{
  "replayed": false,
  "review": {
    "reviewId": "e1000000-0000-4000-8000-000000000001",
    "taskId": "90000000-0000-4000-8000-000000000001",
    "feedbackId": "f1000000-0000-4000-8000-000000000001",
    "adminId": "22222222-2222-4222-8222-000000000002",
    "adminName": "李华（东校区值班管理员）",
    "result": "ACCEPT",
    "reason": "现场照片与绕行标识核对符合防汛预案完成要求",
    "reviewedAt": "2026-12-05T09:25:00Z"
  },
  "task": {
    "taskId": "90000000-0000-4000-8000-000000000001",
    "status": "ACCEPTED",
    "version": 3
  }
}
```

---

## 5. 任务撤销与必办豁免接口

### 5.1 经人工确认撤销任务（或撤销并豁免必办事项）：`POST /api/v1/tasks/{taskId}/cancellations`

- **权限**：仅 `DUTY_ADMIN`，实时具备事件管辖校区授权，且必须是 `confirmationId` 的原确认人（挪用他人凭据或权限撤销返回 `403 FORBIDDEN`，不可见任务返回 `404 NOT_FOUND`）。
- **幂等键**：**强制要求**请求头 `Idempotency-Key`（缺失返回 `422 VALIDATION_ERROR`）。
- **核心守卫**：
  1. 若 `mode == CANCEL_AND_WAIVE` 且请求体 `waiverReason` 缺失或全空白，立即返回 `422 VALIDATION_ERROR`，任务与必办事项均不变。
  2. 锁定 `incident -> action_confirmation -> incident_task -> incident_requirement`。
  3. 校验 `confirmation.actionType == mode`（用普通撤销凭据 `CANCEL_TASK` 冒充 `CANCEL_AND_WAIVE` 返回 `409 STALE_CONFIRMATION`，任务与事项两行均不变）。
  4. 校验 `confirmation.targetRef == taskId`、事件与任务版本与确认快照一致、草案未被修订/驳回、关键引用未失效。
  5. 校验任务状态处于 `ASSIGNED` / `IN_PROGRESS` / `SUBMITTED` 且事件未结案（终态任务返回 `409 VERSION_CONFLICT`）。
  6. `CANCEL_TASK` 要求关联事项非必办（或已豁免）；`CANCEL_AND_WAIVE` 要求关联事项为未豁免必办，且 `waiverReason` 与已确认快照一致。
  7. 同一事务内更新任务为 `CANCELLED`（写入 `cancel_confirmation_id`）；若为 `CANCEL_AND_WAIVE` 同步将同一 `confirmationId` 写入 `incident_requirement.waiver_confirmation_id` 及 `waived_at`/`waiver_reason`/`waived_by`；递增事件版本号；写入 `TASK_CANCELLED`（及 `CANCEL_AND_WAIVE` 时第二条事实 `REQUIREMENT_WAIVED`）；仅记**唯一一张** `command_receipt`。

#### 请求头与请求体

- Header: `Idempotency-Key: cancel-waive-001`
- Body (`application/json`):

```json
{
  "mode": "CANCEL_AND_WAIVE",
  "confirmationId": "77777777-7777-4777-8777-000000000021",
  "expectedIncidentVersion": 4,
  "expectedTaskVersion": 1,
  "waiverReason": "经物业与防汛负责人现场核实，该项必办导流事项已无需履行"
}
```

#### 成功响应：`201 Created`（首次执行） / `200 OK`（安全重放）

```json
{
  "replayed": false,
  "receiptId": "88888888-8888-4888-8888-000000000021",
  "confirmationId": "77777777-7777-4777-8777-000000000021",
  "mode": "CANCEL_AND_WAIVE",
  "incidentVersion": 5,
  "cancelledAt": "2026-12-05T09:30:00Z",
  "task": {
    "taskId": "90000000-0000-4000-8000-000000000002",
    "status": "CANCELLED",
    "cancelConfirmationId": "77777777-7777-4777-8777-000000000021",
    "version": 2
  },
  "requirement": {
    "requirementId": "91000000-0000-4000-8000-000000000002",
    "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
    "description": "调派移动抽水泵完成通道积水抽排与排水口清淤",
    "required": true,
    "waived": true,
    "waivedAt": "2026-12-05T09:30:00Z",
    "waiverReason": "经物业与防汛负责人现场核实，该项必办导流事项已无需履行",
    "waivedBy": "22222222-2222-4222-8222-000000000002",
    "waivedByName": "李华（东校区值班管理员）",
    "waiverConfirmationId": "77777777-7777-4777-8777-000000000021"
  }
}
```

#### 失败样例 A：`409 STALE_CONFIRMATION`（普通撤销凭据冒充豁免）

```json
{
  "code": "STALE_CONFIRMATION",
  "message": "确认凭据动作类型不匹配（请求 CANCEL_AND_WAIVE，但凭据为 CANCEL_TASK），任务与必办事项保持不变",
  "traceId": "a1b2c3d4-1111-4222-8333-444455556666"
}
```

#### 失败样例 B：`422 VALIDATION_ERROR`（缺少豁免理由）

```json
{
  "code": "VALIDATION_ERROR",
  "message": "必办事项撤销并豁免（CANCEL_AND_WAIVE）必须填写非空豁免理由 waiverReason",
  "traceId": "b2c3d4e5-1111-4222-8333-444455556666"
}
```

---

## 6. 人工确认结案与事件时间线接口

### 6.1 执行经人工确认的事件结案：`POST /api/v1/incidents/{incidentId}/closures`

- **权限**：仅 `DUTY_ADMIN`，实时具备 `incident.campusId` 管理授权，且必须是 `confirmationId` 的原确认人。
- **幂等键**：**强制要求**请求头 `Idempotency-Key`（缺失返回 `422 VALIDATION_ERROR`）。
- **结案守卫**：
  - 锁定 `incident -> action_confirmation`。
  - 事件尚未结案（已结案且为不同确认凭据返回 `409 VERSION_CONFLICT`；同一确认同内容重试返回原回执 `200 OK`, `replayed: true`）。
  - 校验 `confirmation.actionType == CLOSE_INCIDENT`、`confirmation.targetRef == incidentId`、草案修订未过时/驳回、关键引用有效、`incident.version == expectedIncidentVersion == confirmation.expectedTargetVersion`。
  - 按 `mode` 严格校验：
    - **`NORMAL`**：曾派发过至少 1 项任务；所有未豁免的必办事项均已有一条同事件同事项的 `ACCEPTED` 任务；所有已派发任务（含可选任务）均已进入终态（`ACCEPTED` 或 `CANCELLED`）。任一未满足返回 `409 CLOSURE_PRECONDITION_FAILED`。
    - **`ZERO_TASK`**：从未派发过任何任务（`incident_task` 行数为 0 且事件处于 `ACCEPTED`）；具备非空 `conclusion`、`noTaskReason` 与至少一项核实材料（`verifiedEvidenceRefs` 或 `attachmentIds`）。若曾派过任务返回 `409 CLOSURE_PRECONDITION_FAILED`。
  - 同一事务内：写入 `incident_closure`（每案至多一行）、写入 `closure_attachment`、将 `incident.phase` 推进至 `CLOSED` 并递增 `version`、写入 `audit_fact`（`INCIDENT_CLOSED`）、标记草案为 `EXECUTED`、写入唯一 `command_receipt`（`operation = CLOSE_INCIDENT`）。

#### 请求头与请求体

- Header: `Idempotency-Key: close-rain-001`
- Body (`application/json`):

```json
{
  "confirmationId": "77777777-7777-4777-8777-000000000031",
  "expectedIncidentVersion": 5
}
```

#### 成功响应：`201 Created`（首次执行） / `200 OK`（安全重放）

```json
{
  "replayed": false,
  "receiptId": "88888888-8888-4888-8888-000000000031",
  "confirmationId": "77777777-7777-4777-8777-000000000031",
  "closure": {
    "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
    "mode": "NORMAL",
    "conclusion": "东门地下通道警戒与抽排两项必办任务均已验收通过，现场积水排清、恢复通行，确认结案。",
    "noTaskReason": null,
    "verifiedEvidenceRefs": [
      {
        "title": "东门地下通道复勘记录",
        "summary": "两项任务验收照片核对无积水",
        "refType": "FIELD_VERIFICATION",
        "refId": null
      }
    ],
    "attachments": [],
    "confirmationId": "77777777-7777-4777-8777-000000000031",
    "closedBy": "22222222-2222-4222-8222-000000000002",
    "closedByName": "李华（东校区值班管理员）",
    "closedAt": "2026-12-05T09:40:00Z",
    "factCutoff": "2026-12-05T09:40:00Z"
  },
  "incident": {
    "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
    "phase": "CLOSED",
    "version": 6
  }
}
```

#### 失败样例：`409 CLOSURE_PRECONDITION_FAILED`（仅验收 1/2 项任务时结案受阻）

```json
{
  "code": "CLOSURE_PRECONDITION_FAILED",
  "message": "尚不满足正常结案条件：必办事项「调派移动抽水泵完成通道积水抽排与排水口清淤」尚未验收通过；存在 1 项仍在办任务未进入终态",
  "traceId": "c3d4e5f6-1111-4222-8333-444455556666"
}
```

---

### 6.2 查询事件完整时间线：`GET /api/v1/incidents/{incidentId}/timeline`

- **权限**：仅 `DUTY_ADMIN`，且对 `incident.campusId` 具备管理授权（非管理员 `403 FORBIDDEN`，跨校区或不存在 `404 NOT_FOUND`）。
- **Query 参数**：
  - `page`（默认 `1`，`>= 1`）
  - `size`（默认 `50`，`1–200`）
- **排序**：固定按 `(occurred_at ASC, id ASC)` 顺序返回，完整串联事件受理、归并、主预警核定、定级/调级、整批派发、改派/接替、进度/结果反馈、验收/退回、撤销/豁免与结案事实。

#### 成功响应：`200 OK`

```json
{
  "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
  "campusId": "11111111-1111-4111-8111-000000000001",
  "campusCode": "EAST",
  "campusName": "东校区",
  "phase": "CLOSED",
  "currentRisk": "HIGH",
  "version": 6,
  "page": 1,
  "size": 50,
  "total": 9,
  "items": [
    {
      "factId": "11111111-aaaa-4aaa-8aaa-000000000001",
      "domain": "INCIDENT",
      "kind": "INCIDENT_CLOSED",
      "sourceId": "cccccccc-cccc-4ccc-8ccc-000000000001",
      "sourceVersion": 6,
      "ordinal": 1,
      "actorId": "22222222-2222-4222-8222-000000000002",
      "actorLogin": "admin.east",
      "actorName": "李华（东校区值班管理员）",
      "occurredAt": "2026-12-05T09:40:00Z",
      "fromState": "IN_PROGRESS",
      "toState": "CLOSED",
      "taskId": null,
      "confirmationId": "77777777-7777-4777-8777-000000000031",
      "visibility": "ADMIN",
      "summary": "人工确认事件结案（正常结案）",
      "details": {
        "mode": "NORMAL",
        "conclusion": "东门地下通道警戒与抽排两项必办任务均已验收通过，现场积水排清、恢复通行，确认结案。"
      }
    }
  ]
}
```
