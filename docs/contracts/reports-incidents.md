# Reports, Incident Intake & Risk Decisions Contract — `/api/v1/reports/*`, `/api/v1/incidents/*`

- **状态**：已冻结（Frozen）
- **版本**：v1
- **首交切片**：S04（[#10](https://github.com/ska1lab/CampusWatch/issues/10)）
- **涉及端**：`backend/`、`web/`、`mobile/`
- **用途**：冻结师生现场上报（含预警来源与独立初报）、本人补充材料与进度摘要、管理员审核（要求补充 / 不予受理 / 新建事件 / 归入已有未结案事件）、事件列表与已授权上下文详情、主预警核定，以及经人工确认的风险定级/调级接口契约，并扩展受控文件对上报附件的可见关系及 `action-drafts` / `confirmations` 对 `SET_RISK_LEVEL` 动作的支持。
- **S08 扩展**：已受理上报的跨案归属纠正与历史查询见 [corrections.md](./corrections.md)。

---

## 1. 通用约定

- **鉴权头**：所有接口均要求携带 `Authorization: Bearer <token>`，服务端实时校验会话有效性与账号启用状态。
- **时间格式**：所有时间字段统一为 ISO-8601 UTC 字符串（如 `"2026-12-05T08:30:00Z"`），业务落库时间戳统一截断至微秒精度。
- **错误信封**：沿用 [README.md](./README.md) 的 `{ code, message, traceId }` 及响应头 `X-Trace-Id`。
- **关键写幂等**：
  - `POST /api/v1/incidents/{incidentId}/risk-decisions` **强制要求**携带请求头 `Idempotency-Key`（长度 1–128 非空白字符串，缺失返回 `422 VALIDATION_ERROR`）。
  - `POST /api/v1/reports`、`POST /api/v1/reports/{reportId}/supplements`、`POST /api/v1/reports/{reportId}/reviews` **可选支持**请求头 `Idempotency-Key`。
  - 同一操作者、同一操作与同一 `Idempotency-Key` 绑定规范化请求内容摘要（SHA-256）：同内容重试经权限复核后返回原结果（`200 OK`）；同键异内容返回 `409 IDEMPOTENCY_CONFLICT`。
- **原始上报与事件分离计数**：
  - 师生每次提交创建一条独立 `incident_report`，保留原始 `location`、`description`、`observedAt`、`submittedAt` 与可选 `sourceDeliveryId`，后续补充记录追加至 `report_supplement`，绝不覆盖原始提交。
  - 多份上报归入同一 `incident` 时，每份上报各自通过 `report_incident_link`（当前有效 `valid_to IS NULL` 至多一条）关联；补归较早上报不改写已受理事件的 `firstReportedAt`。
  - 受理前被 `DECLINE` 的上报仅计上报量，不创建事件。
- **角色与跨校区可见性边界**：
  - `STUDENT_STAFF`：可向任意有效校区发起上报（支持跨校区上报）；仅可查询/补充/跟踪本人提交的上报及本人所关联事件的非敏感进度摘要；访问他人上报或下载他人上传的 `REPORT_ATTACHMENT` 均返回 `404 NOT_FOUND`。
  - `DUTY_ADMIN`：仅可查询、审核与办理 `occurredCampusId` / `incident.campusId` 属于当前授权校区集合的上报与事件；列表显式传未授权 `campusId` 返回 `403 FORBIDDEN`，访问未授权单条上报、事件或附件返回 `404 NOT_FOUND`。
  - `RESPONDER`：本切片接口（上报列表/详情/审核、事件列表/详情/定级）均拒绝并返回 `403 FORBIDDEN`；处置人员仅在 S06 起通过本人任务入口获取执行所需材料，下载未授权的 `REPORT_ATTACHMENT` 返回 `404 NOT_FOUND`。
- **受控文件权限扩展（对 [knowledge.md](./knowledge.md) §2.2 的补充）**：
  - `purpose = REPORT_ATTACHMENT` 的校验通过文件：上传者本人始终可下载；已绑定至某条 `incident_report` 时，对该上报发生校区（或当前关联事件管辖校区）具备管理授权的 `DUTY_ADMIN` 可下载；其他上报人、未授权校区管理员及未分配任务的处置人员一律返回 `404 NOT_FOUND`。
- **人工确认扩展（对 [notices.md](./notices.md) §3 的扩展）**：
  - `POST /api/v1/action-drafts`、`GET /api/v1/action-drafts/{draftId}`、`POST /api/v1/action-drafts/{draftId}/revisions`、`POST /api/v1/action-drafts/{draftId}/confirmations` 与 `GET /api/v1/confirmations/{confirmationId}` 扩展支持 `actionType = "SET_RISK_LEVEL"`。
  - 创建 `SET_RISK_LEVEL` 草案时须提供 `targetRef`（即 `incidentId`）和 `payload`（`RiskDecisionDraftPayload`）；`audiencePreview` 返回 `null`、`audienceDigest` 为 `null`。
  - 确认凭据绑定 `incidentId`、`expectedTargetVersion`（必须匹配事件当前 `version`）、`draftId`、`revisionNo` 与 `reviewedDigest`；执行前若事件版本变化（如归入新上报、主预警变更、已被其他定级修改）、事件已结案、草案被修订或管理员校区授权被撤销，均拒绝执行（`409 STALE_CONFIRMATION` / `403 FORBIDDEN`），并保留事件风险等级与决策记录不变。

### 枚举定义

| 枚举 | 取值 | 说明 |
| :--- | :--- | :--- |
| `ReportReviewStatus` | `PENDING_REVIEW`、`NEEDS_INFO`、`ACCEPTED`、`DECLINED` | 上报审核状态 |
| `ReportReviewDecision` | `REQUEST_INFO`、`DECLINE`、`ACCEPT_NEW_INCIDENT`、`MERGE_INTO_INCIDENT` | 管理员审核动作四选一 |
| `IncidentPhase` | `ACCEPTED`、`IN_PROGRESS`、`CLOSED` | 事件生命周期阶段（S04 处于 `ACCEPTED`） |
| `RiskLevel` | `LOW`、`MEDIUM`、`HIGH` | 风险等级（事件受理初期可为 `null` 即待定级） |
| `RiskFilter` | `UNSET`、`LOW`、`MEDIUM`、`HIGH` | 事件列表筛选参数 |
| `ActionType` | `PUBLISH_NOTICE`、`SET_RISK_LEVEL` | S04 新增 `SET_RISK_LEVEL` |

### 错误码

| HTTP 状态码 | `code` | 说明 |
| :--- | :--- | :--- |
| `401` | `UNAUTHENTICATED` | 未登录、令牌无效/过期/已注销或账号禁用 |
| `403` | `FORBIDDEN` | 角色无权访问、列表显式传未授权校区、权限被撤销或挪用他人确认凭据 |
| `404` | `NOT_FOUND` | 上报、事件、来源投递、主预警、附件或确认凭据不存在或当前账号无权知晓 |
| `409` | `IDEMPOTENCY_CONFLICT` | 同一 `Idempotency-Key` 对应不同请求内容 |
| `409` | `VERSION_CONFLICT` | 上报/事件乐观锁版本冲突、重复受理、对已结案/已不予受理对象执行非法迁移 |
| `409` | `STALE_CONFIRMATION` | 风险定级确认凭据已过期（事件版本变更、草案被修订、目标/动作不匹配或已被消耗） |
| `422` | `VALIDATION_ERROR` | 缺发生校区/可定位地点/描述、缺失 `Idempotency-Key`、主预警非 `WARNING` 类型、跨校归并或附件用途不合法 |

---

## 2. 共享数据结构

### `ReportAttachmentVO`

| 字段 | 类型 | 说明 |
| :--- | :--- | :--- |
| `fileId` | `string (UUID)` | 受控文件 ID（对应 `GET /api/v1/files/{fileId}`） |
| `originalFilename` | `string` | 校验清洗后的原始文件名 |
| `mediaType` | `string` | MIME 类型 |
| `size` | `integer` | 文件字节大小 |
| `createdAt` | `string (ISO-8601 UTC)` | 关联时间 |

### `ReportSupplementVO`

| 字段 | 类型 | 说明 |
| :--- | :--- | :--- |
| `supplementId` | `string (UUID)` | 补充记录 ID |
| `authorId` | `string (UUID)` | 补充人账号 ID |
| `authorName` | `string` | 补充人显示名称 |
| `content` | `string` | 补充说明（纯补交附件时可为空串 `""`） |
| `createdAt` | `string (ISO-8601 UTC)` | 补充提交时间 |
| `attachments` | `ReportAttachmentVO[]` | 本次补充附带的文件列表 |

### `RiskBasisRef`

| 字段 | 类型 | 必填 | 说明 |
| :--- | :--- | :--- | :--- |
| `clauseVersionId` | `string (UUID) \| null` | 否 | 关联公开知识条款版本 ID（选填，传入时校验存在且可见） |
| `clauseKey` | `string \| null` | 否 | 条款编号（如 `ART-1`） |
| `locator` | `string \| null` | 否 | 条款原文定位 |
| `edition` | `string \| null` | 否 | 预案版本号 |
| `sourceTitle` | `string \| null` | 否 | 预案或制度标题 |
| `note` | `string \| null` | 否 | 管理员对本条依据的简短摘录（≤ 300 字符） |

### `RiskDecisionDraftPayload`（用于 `actionType = "SET_RISK_LEVEL"`）

| 字段 | 类型 | 必填 | 校验规则 |
| :--- | :--- | :--- | :--- |
| `newRisk` | `RiskLevel` | 是 | `LOW`、`MEDIUM` 或 `HIGH` |
| `facts` | `string` | 是 | 去首尾空白后 1–2000 字符（现场核实事实） |
| `basisRefs` | `RiskBasisRef[]` | 否 | 默认 `[]`，最多 20 项 |
| `reason` | `string` | 是 | 去首尾空白后 1–1000 字符（定级或调级理由） |

---

## 3. 上报与本人进度接口

### 3.1 提交现场上报：`POST /api/v1/reports`

- **权限**：仅 `STUDENT_STAFF`（`DUTY_ADMIN` / `RESPONDER` 返回 `403 FORBIDDEN`）。支持选择任意有效校区（含异校区上报）。
- **幂等性**：可选请求头 `Idempotency-Key`。首次提交返回 `201 Created`；同操作者同键同内容重放返回 `200 OK`；同键异内容返回 `409 IDEMPOTENCY_CONFLICT`。
- **校验规则**：
  - `occurredCampusId` 必须为有效校区 ID（否则 `422 VALIDATION_ERROR`）。
  - `location` 去首尾空白后 1–200 字符（缺失或全空白返回 `422 VALIDATION_ERROR`）。
  - `description` 去首尾空白后 1–4000 字符（缺失或全空白返回 `422 VALIDATION_ERROR`）。
  - `sourceDeliveryId` 可选；若提供，必须为当前登录账号实际收到的一条 `notice_recipient` 投递（否则 `404 NOT_FOUND`）。
  - `attachmentIds` 可选（允许无照片初报，最多 10 个）；每个文件须由当前账号上传、状态 `PASSED` 且 `purpose = REPORT_ATTACHMENT`（他人文件或不存在返回 `404 NOT_FOUND`，用途不符返回 `422 VALIDATION_ERROR`）。

#### 请求体（`application/json`）

```json
{
  "occurredCampusId": "11111111-1111-4111-8111-000000000001",
  "location": "东校区东门地下通道北侧入口",
  "description": "强降雨导致地下通道积水漫过脚踝，部分通行师生滞留。",
  "observedAt": "2026-12-05T08:25:00Z",
  "sourceDeliveryId": "99999999-9999-4999-8999-000000000001",
  "attachmentIds": []
}
```

#### 成功响应：`201 Created`（或同键重放 `200 OK`）

返回 `ReportDetailResponse`（结构见 `3.3`）。

#### 失败样例：`422 VALIDATION_ERROR`（缺少可定位地点）

```json
{
  "code": "VALIDATION_ERROR",
  "message": "可定位地点 location 不能为空",
  "traceId": "7d1a4b5c-1111-4222-8333-444455556666"
}
```

---

### 3.2 查询上报列表：`GET /api/v1/reports`

- **权限**：
  - `STUDENT_STAFF`：仅返回本人提交的上报（`reporter_id = 当前账号`）。
  - `DUTY_ADMIN`：仅返回 `occurred_campus_id` 在授权校区集合内的上报；若显式传未授权 `campusId` 返回 `403 FORBIDDEN`。
  - `RESPONDER`：`403 FORBIDDEN`。
- **Query 参数**：
  - `campusId`（可选 UUID）
  - `reviewStatus`（可选：`PENDING_REVIEW` / `NEEDS_INFO` / `ACCEPTED` / `DECLINED`）
  - `incidentId`（可选 UUID，仅管理员按当前归属事件筛选）
  - `page`（默认 `1`，`>= 1`）
  - `size`（默认 `20`，`1–100`）
- **排序**：固定按 `(submitted_at DESC, id DESC)`。

#### 成功响应：`200 OK`

```json
{
  "page": 1,
  "size": 20,
  "total": 1,
  "items": [
    {
      "reportId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000001",
      "reporterId": "22222222-2222-4222-8222-000000000004",
      "reporterName": "陈晨（东校区学生）",
      "occurredCampusId": "11111111-1111-4111-8111-000000000001",
      "occurredCampusCode": "EAST",
      "occurredCampusName": "东校区",
      "location": "东校区东门地下通道北侧入口",
      "description": "强降雨导致地下通道积水漫过脚踝，部分通行师生滞留。",
      "observedAt": "2026-12-05T08:25:00Z",
      "submittedAt": "2026-12-05T08:30:00Z",
      "sourceDeliveryId": "99999999-9999-4999-8999-000000000001",
      "sourceNoticeId": "66666666-6666-4666-8666-000000000001",
      "sourceNoticeTitle": "东校区暴雨黄色预警（东门积水提醒）",
      "sourceNoticeKind": "WARNING",
      "reviewStatus": "PENDING_REVIEW",
      "reviewReason": null,
      "reviewedAt": null,
      "currentIncidentId": null,
      "attachmentCount": 0,
      "supplementCount": 0,
      "version": 1
    }
  ]
}
```

---

### 3.3 查询单份上报详情：`GET /api/v1/reports/{reportId}`

- **权限**：
  - `STUDENT_STAFF`：仅本人上报可见，查看他人上报返回 `404 NOT_FOUND`。
  - `DUTY_ADMIN`：仅发生校区在授权范围内的上报可见，跨校区返回 `404 NOT_FOUND`。
  - `RESPONDER`：`403 FORBIDDEN`。

#### 成功响应：`200 OK`

```json
{
  "reportId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000001",
  "reporterId": "22222222-2222-4222-8222-000000000004",
  "reporterName": "陈晨（东校区学生）",
  "occurredCampusId": "11111111-1111-4111-8111-000000000001",
  "occurredCampusCode": "EAST",
  "occurredCampusName": "东校区",
  "location": "东校区东门地下通道北侧入口",
  "description": "强降雨导致地下通道积水漫过脚踝，部分通行师生滞留。",
  "observedAt": "2026-12-05T08:25:00Z",
  "submittedAt": "2026-12-05T08:30:00Z",
  "sourceDelivery": {
    "deliveryId": "99999999-9999-4999-8999-000000000001",
    "noticeId": "66666666-6666-4666-8666-000000000001",
    "noticeKind": "WARNING",
    "seq": 1,
    "title": "东校区暴雨黄色预警（东门积水提醒）",
    "publishedAt": "2026-12-05T08:06:00Z"
  },
  "reviewStatus": "ACCEPTED",
  "reviewReason": "核实为东门地下通道积水，开立新事件受理",
  "reviewedBy": "22222222-2222-4222-8222-000000000002",
  "reviewedByName": "李华（东校区值班管理员）",
  "reviewedAt": "2026-12-05T08:35:00Z",
  "currentLink": {
    "linkId": "bbbbbbbb-bbbb-4bbb-8bbb-000000000001",
    "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
    "incidentCampusId": "11111111-1111-4111-8111-000000000001",
    "incidentPhase": "ACCEPTED",
    "currentRisk": null,
    "linkedAt": "2026-12-05T08:35:00Z",
    "reason": "核实为东门地下通道积水，开立新事件受理"
  },
  "attachments": [],
  "supplements": [],
  "version": 2
}
```

---

### 3.4 本人补充材料或补传照片：`POST /api/v1/reports/{reportId}/supplements`

- **权限**：仅 `STUDENT_STAFF` 且为原上报人（非本人返回 `404 NOT_FOUND`，其他角色返回 `403 FORBIDDEN`）。
- **幂等性**：可选 `Idempotency-Key`。
- **行为与状态迁移**：
  - `content` 与 `attachmentIds` 至少提供其一（两者均为空返回 `422 VALIDATION_ERROR`）。
  - 保留原 `location`、`description`、`submittedAt` 不变，新内容与附件追加为 `report_supplement` 与 `report_attachment`。
  - 若当前 `reviewStatus == NEEDS_INFO`，自动迁回 `PENDING_REVIEW`；若为 `PENDING_REVIEW` 或 `ACCEPTED`，保持原 `reviewStatus`；若为 `DECLINED`，返回 `409 VERSION_CONFLICT`。
  - 每次成功补充递增 `report.version`。

#### 请求体（`application/json`）

```json
{
  "content": "补拍了东门通道入口积水照片，水面已淹没第一级台阶。",
  "attachmentIds": ["33333333-3333-4333-8333-000000000011"]
}
```

#### 成功响应：`201 Created`（同键重放 `200 OK`）

返回更新后的 `ReportDetailResponse`。

---

### 3.5 查询本人上报进度摘要：`GET /api/v1/reports/{reportId}/progress`

- **权限**：仅 `STUDENT_STAFF` 且为原上报人（他人上报返回 `404 NOT_FOUND`，非师生角色返回 `403 FORBIDDEN`）。
- **隔离原则**：仅返回本人上报状态及所关联事件的非敏感进度摘要，**绝不暴露**同事件下其他上报人的身份、描述、补充或附件。

#### 成功响应：`200 OK`

```json
{
  "reportId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000001",
  "occurredCampusId": "11111111-1111-4111-8111-000000000001",
  "occurredCampusName": "东校区",
  "location": "东校区东门地下通道北侧入口",
  "submittedAt": "2026-12-05T08:30:00Z",
  "reviewStatus": "ACCEPTED",
  "reviewReason": "核实为东门地下通道积水，开立新事件受理",
  "reviewedAt": "2026-12-05T08:35:00Z",
  "supplementCount": 1,
  "attachmentCount": 1,
  "statusSummary": "您的上报已受理并进入事件跟踪（当前阶段：已受理，风险等级：待定级）",
  "linkedIncident": {
    "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
    "campusId": "11111111-1111-4111-8111-000000000001",
    "campusName": "东校区",
    "phase": "ACCEPTED",
    "currentRisk": null,
    "riskDecided": false,
    "acceptedAt": "2026-12-05T08:35:00Z",
    "primaryWarningTitle": "东校区暴雨黄色预警（东门积水提醒）"
  }
}
```

---

### 3.6 管理员审核与受理上报：`POST /api/v1/reports/{reportId}/reviews`

- **权限**：仅 `DUTY_ADMIN`，且对 `report.occurredCampusId` 具备管理授权（越权跨校区返回 `404 NOT_FOUND`，同时在 `operation_attempt` 记录拒绝尝试）。
- **幂等性**：可选 `Idempotency-Key`（同键同内容返回 `200 OK`，同键异内容返回 `409 IDEMPOTENCY_CONFLICT`）。
- **并发与状态守卫**：
  - 须提交 `expectedVersion` 匹配当前 `report.version`（否则 `409 VERSION_CONFLICT`）。
  - 仅允许对 `PENDING_REVIEW` 或 `NEEDS_INFO` 状态的上报执行审核；对已 `ACCEPTED` 或 `DECLINED` 的上报重复受理返回 `409 VERSION_CONFLICT`。
  - `REQUEST_INFO` / `DECLINE` 必须提供非空 `reason`（1–1000 字符，否则 `422 VALIDATION_ERROR`）。
  - `ACCEPT_NEW_INCIDENT`：新建 `incident`（`phase = ACCEPTED`、`currentRisk = null`、`firstReportedAt = report.submittedAt`、`intakeReportId = report.id`）并写入有效 `report_incident_link`；可选传 `primaryWarningId`（须为可见的 `WARNING` 通知），若未传且 `adoptSourceWarning = true` 且 `sourceDelivery` 属 `WARNING` 通知则自动关联该主预警。
  - `MERGE_INTO_INCIDENT`：必须提供 `targetIncidentId`；锁上报与目标事件，校验目标事件处于未结案状态（`phase != CLOSED`）且与 `report.occurredCampusId` 同校区（不可见返回 `404 NOT_FOUND`，跨授权校区返回 `422 VALIDATION_ERROR`，已结案返回 `409 VERSION_CONFLICT`）；仅追加 `report_incident_link` 并递增目标事件 `version`，**不改写目标事件 `firstReportedAt`**。

#### 请求体样例（新建事件 / 归并入已有事件）

```json
{
  "decision": "MERGE_INTO_INCIDENT",
  "expectedVersion": 1,
  "targetIncidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
  "reason": "与陈晨上报的东门地下通道积水为同一处现场，归入已有事件统一跟踪"
}
```

#### 成功响应：`200 OK`

```json
{
  "replayed": false,
  "decision": "MERGE_INTO_INCIDENT",
  "report": {
    "reportId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000002",
    "reviewStatus": "ACCEPTED",
    "version": 2
  },
  "incident": {
    "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
    "campusId": "11111111-1111-4111-8111-000000000001",
    "campusCode": "EAST",
    "campusName": "东校区",
    "phase": "ACCEPTED",
    "currentRisk": null,
    "primaryWarningId": "66666666-6666-4666-8666-000000000001",
    "primaryWarningTitle": "东校区暴雨黄色预警（东门积水提醒）",
    "acceptedAt": "2026-12-05T08:35:00Z",
    "intakeReportId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000001",
    "firstReportedAt": "2026-12-05T08:30:00Z",
    "reportCount": 2,
    "version": 2
  }
}
```

> 注：实际响应中的 `report` 为完整 `ReportDetailResponse`，`incident` 在 `REQUEST_INFO` / `DECLINE` 时为 `null`，在受理时为完整 `IncidentSummaryVO`。

---

## 4. 事件管理与人工定级接口（Web 管理端）

### 4.1 查询受理事件列表：`GET /api/v1/incidents`

- **权限**：仅 `DUTY_ADMIN`；显式传未授权 `campusId` 返回 `403 FORBIDDEN`。
- **Query 参数**：
  - `campusId`（可选 UUID）
  - `phase`（可选：`ACCEPTED` / `IN_PROGRESS` / `CLOSED`）
  - `riskLevel`（可选：`UNSET` / `LOW` / `MEDIUM` / `HIGH`）
  - `page`（默认 `1`，`>= 1`）
  - `size`（默认 `20`，`1–100`）
- **排序**：固定按 `(accepted_at DESC, id DESC)`。

#### 成功响应：`200 OK`

```json
{
  "page": 1,
  "size": 20,
  "total": 1,
  "items": [
    {
      "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
      "campusId": "11111111-1111-4111-8111-000000000001",
      "campusCode": "EAST",
      "campusName": "东校区",
      "locationSummary": "东校区东门地下通道北侧入口",
      "phase": "ACCEPTED",
      "currentRisk": null,
      "primaryWarningId": "66666666-6666-4666-8666-000000000001",
      "primaryWarningTitle": "东校区暴雨黄色预警（东门积水提醒）",
      "acceptedAt": "2026-12-05T08:35:00Z",
      "acceptedBy": "22222222-2222-4222-8222-000000000002",
      "acceptedByName": "李华（东校区值班管理员）",
      "intakeReportId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000001",
      "firstReportedAt": "2026-12-05T08:30:00Z",
      "reportCount": 2,
      "riskDecisionCount": 0,
      "version": 2
    }
  ]
}
```

---

### 4.2 查询事件详情与已授权上下文：`GET /api/v1/incidents/{incidentId}`

- **权限**：仅 `DUTY_ADMIN`，且对 `incident.campusId` 具备管理授权（跨校区返回 `404 NOT_FOUND`）。
- **用途**：返回事件状态、风险等级、版本、主预警、全部当前关联的原始上报（含补充与附件元数据，作为 S06 智能体可读取的已授权事件上下文），以及历次风险定级/调级决定。

#### 成功响应：`200 OK`

```json
{
  "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
  "campusId": "11111111-1111-4111-8111-000000000001",
  "campusCode": "EAST",
  "campusName": "东校区",
  "locationSummary": "东校区东门地下通道北侧入口",
  "phase": "ACCEPTED",
  "currentRisk": "HIGH",
  "primaryWarning": {
    "noticeId": "66666666-6666-4666-8666-000000000001",
    "kind": "WARNING",
    "title": "东校区暴雨黄色预警（东门积水提醒）",
    "firstPublishedAt": "2026-12-05T08:06:00Z"
  },
  "acceptedAt": "2026-12-05T08:35:00Z",
  "acceptedBy": "22222222-2222-4222-8222-000000000002",
  "acceptedByName": "李华（东校区值班管理员）",
  "intakeReportId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000001",
  "firstReportedAt": "2026-12-05T08:30:00Z",
  "predecessorId": null,
  "relationKind": null,
  "version": 3,
  "linkedReports": [
    {
      "linkId": "bbbbbbbb-bbbb-4bbb-8bbb-000000000001",
      "reportId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000001",
      "reporterId": "22222222-2222-4222-8222-000000000004",
      "reporterName": "陈晨（东校区学生）",
      "location": "东校区东门地下通道北侧入口",
      "description": "强降雨导致地下通道积水漫过脚踝，部分通行师生滞留。",
      "observedAt": "2026-12-05T08:25:00Z",
      "submittedAt": "2026-12-05T08:30:00Z",
      "sourceDeliveryId": "99999999-9999-4999-8999-000000000001",
      "sourceNoticeId": "66666666-6666-4666-8666-000000000001",
      "sourceNoticeTitle": "东校区暴雨黄色预警（东门积水提醒）",
      "linkedAt": "2026-12-05T08:35:00Z",
      "linkReason": "核实为东门地下通道积水，开立新事件受理",
      "attachments": [],
      "supplements": []
    }
  ],
  "riskDecisions": [
    {
      "decisionId": "dddddddd-dddd-4ddd-8ddd-000000000001",
      "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
      "previousRisk": null,
      "newRisk": "HIGH",
      "facts": "两份现场上报均指向东门地下通道积水漫过排水沟且影响通行。",
      "basisRefs": [
        {
          "clauseVersionId": "66666666-6666-4666-8666-000000000002",
          "clauseKey": "ART-2",
          "locator": "第2章 现场处置 > 第2条 东门地下通道积水警戒与排水",
          "edition": "2026.1",
          "sourceTitle": "东校区暴雨防汛应急预案",
          "note": "积水漫过排水沟需立即警戒封控并组织抽排"
        }
      ],
      "reason": "现场积水已阻断主出入口通行，综合预案与现场核实定为高风险。",
      "confirmationId": "eeeeeeee-eeee-4eee-8eee-000000000001",
      "decidedBy": "22222222-2222-4222-8222-000000000002",
      "decidedByName": "李华（东校区值班管理员）",
      "decidedAt": "2026-12-05T08:40:00Z"
    }
  ]
}
```

---

### 4.3 核实、变更或清除主预警：`PUT /api/v1/incidents/{incidentId}/primary-warning`

- **权限**：仅 `DUTY_ADMIN`，且对 `incident.campusId` 具备管理授权（跨校区返回 `404 NOT_FOUND`）。
- **规则**：
  - `expectedVersion` 须匹配 `incident.version`（否则 `409 VERSION_CONFLICT`）；事件已结案返回 `409 VERSION_CONFLICT`。
  - `primaryWarningId` 非空时，校验该通知存在、对当前管理员可见且 `kind = WARNING`（普通通知 `GENERAL` 返回 `422 VALIDATION_ERROR`，不可见或不存在返回 `404 NOT_FOUND`）。
  - `primaryWarningId` 为 `null` 时清除事件主预警。
  - **绝不修改**任何上报原始的 `source_delivery_id`。
  - 成功后递增 `incident.version` 并写入审计事实 `INCIDENT_PRIMARY_WARNING_UPDATED`。

#### 请求体（`application/json`）

```json
{
  "primaryWarningId": "66666666-6666-4666-8666-000000000001",
  "expectedVersion": 2,
  "reason": "经核实本次积水与东校区暴雨黄色预警直接相关"
}
```

#### 成功响应：`200 OK`

返回更新后的 `IncidentDetailResponse`。

---

### 4.4 执行经人工确认的风险定级或调级：`POST /api/v1/incidents/{incidentId}/risk-decisions`

- **权限**：仅 `DUTY_ADMIN`，实时具备 `incident.campusId` 管理授权，且必须是该 `confirmationId` 的原确认人（挪用他人凭据或授权被撤销返回 `403 FORBIDDEN`，不可见事件返回 `404 NOT_FOUND`）。
- **幂等键**：**强制要求**请求头 `Idempotency-Key`（缺失返回 `422 VALIDATION_ERROR`）。
- **前置流程**：管理员先通过 `POST /api/v1/action-drafts`（`actionType: "SET_RISK_LEVEL"`, `targetRef: incidentId`）拟定风险定级/调级草案并经 `POST /api/v1/action-drafts/{draftId}/confirmations` 人工确认，再提交 `confirmationId` 与 `expectedIncidentVersion` 执行。
- **事务原子性**：
  - 锁定 `incident` 与 `action_confirmation`；复核操作者、校区授权、动作类型 `SET_RISK_LEVEL`、目标 `incidentId`、草案修订未过时、事件未结案且 `incident.version == expectedIncidentVersion == confirmation.expectedTargetVersion`（否则 `409 STALE_CONFIRMATION` / `409 VERSION_CONFLICT`，并在独立事务记 `operation_attempt`）。
  - 同一事务内：追加写入 `risk_decision`（保留 `previousRisk` 与 `newRisk`，**调级绝不覆盖历史决定**）、更新 `incident.current_risk` 并递增 `incident.version`、写入 `audit_fact`（`RISK_DECIDED` / `RISK_ADJUSTED`）、写入 `command_receipt`（`operation = DECIDE_INCIDENT_RISK`）并将草案置为 `EXECUTED`。
  - 同操作者同 `Idempotency-Key` 同请求内容重放或同确认凭据同内容重放返回 `200 OK`（`replayed: true`）及原回执，不产生重复决定；同键异内容返回 `409 IDEMPOTENCY_CONFLICT`。

#### 请求头与请求体

- Header: `Idempotency-Key: risk-decide-001`
- Body (`application/json`):

```json
{
  "confirmationId": "eeeeeeee-eeee-4eee-8eee-000000000001",
  "expectedIncidentVersion": 2
}
```

#### 成功响应：`201 Created`（首次执行） / `200 OK`（安全重放）

```json
{
  "replayed": false,
  "receiptId": "ffffffff-ffff-4fff-8fff-000000000001",
  "decision": {
    "decisionId": "dddddddd-dddd-4ddd-8ddd-000000000001",
    "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
    "previousRisk": null,
    "newRisk": "HIGH",
    "facts": "两份现场上报均指向东门地下通道积水漫过排水沟且影响通行。",
    "basisRefs": [],
    "reason": "现场积水已阻断主出入口通行，综合预案与现场核实定为高风险。",
    "confirmationId": "eeeeeeee-eeee-4eee-8eee-000000000001",
    "decidedBy": "22222222-2222-4222-8222-000000000002",
    "decidedByName": "李华（东校区值班管理员）",
    "decidedAt": "2026-12-05T08:40:00Z"
  },
  "incident": {
    "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
    "campusId": "11111111-1111-4111-8111-000000000001",
    "campusCode": "EAST",
    "campusName": "东校区",
    "locationSummary": "东校区东门地下通道北侧入口",
    "phase": "ACCEPTED",
    "currentRisk": "HIGH",
    "primaryWarningId": "66666666-6666-4666-8666-000000000001",
    "primaryWarningTitle": "东校区暴雨黄色预警（东门积水提醒）",
    "acceptedAt": "2026-12-05T08:35:00Z",
    "acceptedBy": "22222222-2222-4222-8222-000000000002",
    "acceptedByName": "李华（东校区值班管理员）",
    "intakeReportId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000001",
    "firstReportedAt": "2026-12-05T08:30:00Z",
    "reportCount": 2,
    "riskDecisionCount": 1,
    "version": 3
  }
}
```

#### 失败样例：`409 STALE_CONFIRMATION`（确认后事件版本已变更）

```json
{
  "code": "STALE_CONFIRMATION",
  "message": "确认后事件状态或版本已发生变化，请刷新事件详情并重新核对确认",
  "traceId": "8f2b1c4d-5e6f-4a7b-9c8d-0123456789ab"
}
```
