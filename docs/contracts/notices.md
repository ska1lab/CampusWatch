# Notices, Inbox & Manual Confirmation Contract — `/api/v1/action-drafts/*`, `/api/v1/confirmations/*`, `/api/v1/notices/*`, `/api/v1/inbox/*`

- **状态**：已冻结（Frozen）
- **版本**：v1
- **首交切片**：S02（[#8](https://github.com/ska1lab/CampusWatch/issues/8)）
- **涉及端**：`backend/`、`web/`、`mobile/`
- **用途**：冻结人工拟稿、修订留痕、人工确认凭据与回执查询、管理员定向发布预警/通知与回执核对，以及收件人个人消息中心（已读与收悉独立更新）的跨端接口契约。
- **S08 扩展**：更正与撤回的拟稿、固定原名单和版本守卫以 [corrections.md](./corrections.md) 为准；下文实时名单及 `INITIAL` 限制只适用于首次投递。

---

## 1. 通用约定

- **鉴权头**：所有接口均要求携带 `Authorization: Bearer <token>`，服务端实时校验会话有效性与账号启用状态。
- **时间格式**：所有时间字段统一为 ISO-8601 UTC 字符串（如 `"2026-12-05T08:00:00Z"`）。
- **错误信封**：沿用 [README.md](./README.md) 与 [auth.md](./auth.md) 的 `{ code, message, traceId }` 及响应头 `X-Trace-Id`。
- **关键写幂等**：
  - `POST /api/v1/notices/{noticeId}/deliveries` **强制要求**携带请求头 `Idempotency-Key`（长度 1–128 非空白字符串）。
  - `POST /api/v1/action-drafts` 与 `POST /api/v1/action-drafts/{draftId}/confirmations` **可选支持** `Idempotency-Key`。
  - 同一操作者、同一操作与同一 `Idempotency-Key` 绑定规范化请求内容摘要（SHA-256）：同内容重试经权限复核后返回原结果（`200 OK`）；同键异内容返回 `409 IDEMPOTENCY_CONFLICT`。
- **人工确认守卫**：
  - 拟稿、修订与确认阶段**绝不**向 `notice`、`notice_delivery` 或 `notice_recipient` 写入任何正式记录。
  - 确认凭据绑定具体 `draftId`、`revisionNo`、`targetRef`（服务端预留的 `noticeId`）、`expectedTargetVersion`、`reviewedDigest` 与实时收件名单摘要 `audienceDigest`。
  - 执行发布前若管理员校区授权被撤销（`403`）、草案出现新修订（`409 STALE_CONFIRMATION`）、或确认后匹配收件名单/校区目录版本发生变化（`409 STALE_CONFIRMATION`），后端必须拒绝执行并保持正式表与成功回执增量为零。
  - 同一确认凭据成功执行后，同一管理员以相同请求参数重试（无论是否因响应丢失触发），经权限复核后返回已有回执且不重复投递；不同操作者或挪用到其他对象返回 `403` / `409`。
- **收件名单口径**：
  - 仅包含 `active = TRUE` 的模拟账号，按 `home_campus_id IN campusIds AND role IN targetRoles` 取交集并按 `account_id` 去重，固定按 `(login ASC, account_id ASC)` 排序。
- **已读与收悉分离**：
  - `GET /api/v1/inbox/{deliveryId}` 为纯只读查询，不隐式修改回执。
  - 前端打开正文成功展示后调用 `PUT /api/v1/inbox/{deliveryId}/read`，仅写入首次 `readAt`，不修改 `acknowledgedAt`。
  - 收件人点击主动确认按钮后调用 `PUT /api/v1/inbox/{deliveryId}/acknowledgement`，仅写入首次 `acknowledgedAt`，不修改 `readAt`；重复调用保留首次时间。

### 枚举定义

| 枚举 | 取值 | 说明 |
| :--- | :--- | :--- |
| `DraftOrigin` | `MANUAL`、`ASSISTANT` | S02 交付 `MANUAL`，S06 扩展 `ASSISTANT` |
| `ActionType` | `PUBLISH_NOTICE` | S02 交付 `PUBLISH_NOTICE` |
| `DraftStatus` | `DRAFT`、`CONFIRMED`、`EXECUTED`、`DISMISSED` | 草案生命周期状态 |
| `ConfirmationStatus` | `PENDING`、`EXECUTED`、`STALE` | 确认凭据实时校验状态 |
| `NoticeKind` | `WARNING`、`GENERAL` | 预警 / 普通通知 |
| `DeliveryKind` | `INITIAL`、`CORRECTION`、`RETRACTION` | 首次投递、更正和撤回；后两者规则见 S08 契约 |
| `ActorRole` | `STUDENT_STAFF`、`DUTY_ADMIN`、`RESPONDER` | 同 [auth.md](./auth.md) |

### 新增错误码

| HTTP 状态码 | `code` | 说明 |
| :--- | :--- | :--- |
| `401` | `UNAUTHENTICATED` | 未登录、令牌无效/过期/已注销或账号禁用 |
| `403` | `FORBIDDEN` | 角色不匹配、请求包含未授权校区，或越权使用他人确认凭据 |
| `404` | `NOT_FOUND` | 对象不存在，或当前用户无权知晓该对象存在（跨校/非本人收件） |
| `409` | `IDEMPOTENCY_CONFLICT` | 同一 `Idempotency-Key` 对应不同请求内容 |
| `409` | `VERSION_CONFLICT` | 草案修订号或目标通知版本冲突（如重复初始发布） |
| `409` | `STALE_CONFIRMATION` | 确认凭据已失效（名单变化、草案有新修订、凭据与目标/动作不匹配或已被其他请求消耗） |
| `409` | `ACK_NOT_REQUIRED` | 对 `needsAck = false` 的投递调用收悉确认 |
| `422` | `VALIDATION_ERROR` | 必填字段缺失、长度越界、无效枚举、缺失 `Idempotency-Key` 或交集收件人数为 0 |

---

## 2. 共享数据结构

### `NoticeDraftPayload`

| 字段 | 类型 | 必填 | 校验规则 |
| :--- | :--- | :--- | :--- |
| `noticeKind` | `NoticeKind` | 是 | `WARNING` 或 `GENERAL` |
| `deliveryKind` | `DeliveryKind` | 是 | 首次投递为 `INITIAL`；S08 扩展 `CORRECTION` / `RETRACTION` |
| `title` | `string` | 是 | 去首尾空白后长度 1–200 |
| `body` | `string` | 是 | 去首尾空白后长度 1–4000 |
| `campusIds` | `string[] (UUID)` | 是 | 非空数组，全部为有效校区 ID 且均在管理员授权范围内 |
| `targetRoles` | `ActorRole[]` | 是 | 非空数组，去重后按枚举名升序规范化 |
| `needsAck` | `boolean` | 否 | 默认 `true` |

### `AudienceRecipientPreview`

| 字段 | 类型 | 说明 |
| :--- | :--- | :--- |
| `accountId` | `string (UUID)` | 收件账号 ID |
| `login` | `string` | 登录名 |
| `displayName` | `string` | 显示名称 |
| `role` | `ActorRole` | 账号当前角色 |
| `campusId` | `string (UUID)` | 账号所属校区 ID |
| `campusCode` | `string` | 所属校区编码 |
| `campusName` | `string` | 所属校区名称 |

### `AudiencePreview`

| 字段 | 类型 | 说明 |
| :--- | :--- | :--- |
| `totalCount` | `integer` | 交集去重后的活跃收件人数 |
| `audienceDigest` | `string (SHA-256 hex)` | 收件名单与涉及校区目录版本的规范化摘要 |
| `campuses` | `CampusSnapshot[]` | 涉及校区快照（`id`, `code`, `name`, `directoryVersion`） |
| `targetRoles` | `ActorRole[]` | 规范化排序后的目标角色列表 |
| `recipients` | `AudienceRecipientPreview[]` | 按 `(login ASC, accountId ASC)` 排序的完整预览名单 |

### `CommandReceiptSummary`

| 字段 | 类型 | 说明 |
| :--- | :--- | :--- |
| `receiptId` | `string (UUID)` | `command_receipt.id` |
| `operation` | `string` | 操作标识（如 `PUBLISH_NOTICE_DELIVERY`） |
| `idempotencyKey` | `string` | 首次执行时使用的幂等键 |
| `confirmationId` | `string (UUID) \| null` | 关联的人工确认凭据 ID |
| `resultRef` | `string (UUID)` | 产物 ID（初始投递为 `deliveryId`） |
| `executedAt` | `string (ISO-8601 UTC)` | 执行提交时间 |
| `responseSummary` | `object` | 执行结果摘要（含 `noticeId`, `deliveryId`, `seq`, `recipientCount` 等） |

---

## 3. 人工草案与确认凭据接口

### 3.1 创建人工动作草案：`POST /api/v1/action-drafts`

- **权限**：仅 `DUTY_ADMIN`，且 `payload.campusIds` 全部在当前管理员授权校区内（否则 `403 FORBIDDEN`）。
- **幂等性**：可选请求头 `Idempotency-Key`。首次创建返回 `201 Created`；同操作者同键同内容返回 `200 OK`；同键异内容返回 `409 IDEMPOTENCY_CONFLICT`。

#### 请求体（`application/json`）

```json
{
  "actionType": "PUBLISH_NOTICE",
  "payload": {
    "noticeKind": "WARNING",
    "deliveryKind": "INITIAL",
    "title": "东校区暴雨黄色预警",
    "body": "预计未来2小时东校区将出现强降雨，请远离地下通道与低洼积水区域，发现积水请及时上报。",
    "campusIds": ["11111111-1111-4111-8111-000000000001"],
    "targetRoles": ["STUDENT_STAFF", "RESPONDER"],
    "needsAck": true
  },
  "editReason": "值班管理员手工拟稿"
}
```

#### 成功响应：`201 Created`

```json
{
  "draftId": "55555555-5555-4555-8555-000000000001",
  "origin": "MANUAL",
  "actionType": "PUBLISH_NOTICE",
  "targetRef": "66666666-6666-4666-8666-000000000001",
  "status": "DRAFT",
  "currentRevisionNo": 1,
  "authorId": "22222222-2222-4222-8222-000000000002",
  "createdAt": "2026-12-05T08:00:00Z",
  "updatedAt": "2026-12-05T08:00:00Z",
  "currentPayload": {
    "noticeKind": "WARNING",
    "deliveryKind": "INITIAL",
    "title": "东校区暴雨黄色预警",
    "body": "预计未来2小时东校区将出现强降雨，请远离地下通道与低洼积水区域，发现积水请及时上报。",
    "campusIds": ["11111111-1111-4111-8111-000000000001"],
    "targetRoles": ["RESPONDER", "STUDENT_STAFF"],
    "needsAck": true
  },
  "revisions": [
    {
      "revisionNo": 1,
      "editorId": "22222222-2222-4222-8222-000000000002",
      "editReason": "值班管理员手工拟稿",
      "createdAt": "2026-12-05T08:00:00Z",
      "payload": {
        "noticeKind": "WARNING",
        "deliveryKind": "INITIAL",
        "title": "东校区暴雨黄色预警",
        "body": "预计未来2小时东校区将出现强降雨，请远离地下通道与低洼积水区域，发现积水请及时上报。",
        "campusIds": ["11111111-1111-4111-8111-000000000001"],
        "targetRoles": ["RESPONDER", "STUDENT_STAFF"],
        "needsAck": true
      }
    }
  ],
  "audiencePreview": {
    "totalCount": 4,
    "audienceDigest": "a3f1...90e2",
    "campuses": [
      {
        "id": "11111111-1111-4111-8111-000000000001",
        "code": "EAST",
        "name": "东校区",
        "directoryVersion": 1
      }
    ],
    "targetRoles": ["RESPONDER", "STUDENT_STAFF"],
    "recipients": [
      {
        "accountId": "22222222-2222-4222-8222-000000000007",
        "login": "responder.east1",
        "displayName": "赵强（东校区处置员）",
        "role": "RESPONDER",
        "campusId": "11111111-1111-4111-8111-000000000001",
        "campusCode": "EAST",
        "campusName": "东校区"
      }
    ]
  },
  "latestConfirmation": null
}
```

---

### 3.2 查询草案详情与实时名单预览：`GET /api/v1/action-drafts/{draftId}`

- **权限**：仅 `DUTY_ADMIN`，且对该草案当前修订涉及的全部校区拥有管理授权（否则返回 `404 NOT_FOUND`）。
- **幂等性**：只读幂等，每次返回最新实时 `audiencePreview` 与 `latestConfirmation` 实时状态（含 `staleReasons`）。
- **成功响应**：`200 OK`，结构同 `3.1`。

---

### 3.3 追加草案修订：`POST /api/v1/action-drafts/{draftId}/revisions`

- **权限**：仅 `DUTY_ADMIN`，且对草案原校区与新修订 `payload.campusIds` 均拥有管理授权（未授权新校区返回 `403 FORBIDDEN`，不可见草案返回 `404 NOT_FOUND`）。
- **并发与版本控制**：请求体须提供 `expectedRevisionNo`，与数据库 `current_revision_no` 不符或草案已执行/驳回时返回 `409 VERSION_CONFLICT`。新修订追加保存，**不覆盖旧修订**。

#### 请求体（`application/json`）

```json
{
  "expectedRevisionNo": 1,
  "editReason": "补充东门积水绕行提示",
  "payload": {
    "noticeKind": "WARNING",
    "deliveryKind": "INITIAL",
    "title": "东校区暴雨黄色预警（含东门绕行提示）",
    "body": "预计未来2小时东校区将出现强降雨，东门地下通道易积水，请师生绕行北门并及时上报现场情况。",
    "campusIds": ["11111111-1111-4111-8111-000000000001"],
    "targetRoles": ["STUDENT_STAFF"],
    "needsAck": true
  }
}
```

#### 成功响应：`201 Created`

返回更新后的完整 `ActionDraftResponse`（`currentRevisionNo` 递增，`revisions` 包含历次修订，`status` 重置为 `DRAFT`）。

---

### 3.4 人工确认草案：`POST /api/v1/action-drafts/{draftId}/confirmations`

- **权限**：仅 `DUTY_ADMIN`，且对所确认修订涉及的全部校区拥有管理授权（未授权返回 `403 FORBIDDEN`，不可见草案返回 `404 NOT_FOUND`）。
- **幂等性**：可选请求头 `Idempotency-Key`。
- **业务规则**：
  - `revisionNo` 必须等于当前最新 `currentRevisionNo`（否则 `409 STALE_CONFIRMATION`）。
  - 草案不可处于 `EXECUTED` 或 `DISMISSED` 状态（否则 `409 VERSION_CONFLICT`）。
  - 当前交集活跃收件人数必须 `>= 1`（否则 `422 VALIDATION_ERROR`）。
  - 若请求携带 `reviewedAudienceDigest`，须与实时计算值一致（否则 `409 STALE_CONFIRMATION`）。
  - 确认仅生成 `action_confirmation` 凭据并更新草案状态为 `CONFIRMED`，**不执行正式投递**。

#### 请求体（`application/json`）

```json
{
  "revisionNo": 2,
  "expectedTargetVersion": 0,
  "reviewedAudienceDigest": "a3f1...90e2"
}
```

#### 成功响应：`201 Created`

```json
{
  "confirmationId": "77777777-7777-4777-8777-000000000001",
  "actorId": "22222222-2222-4222-8222-000000000002",
  "actionType": "PUBLISH_NOTICE",
  "targetRef": "66666666-6666-4666-8666-000000000001",
  "expectedTargetVersion": 0,
  "draftId": "55555555-5555-4555-8555-000000000001",
  "revisionNo": 2,
  "reviewedDigest": "91c4...7f10",
  "audienceDigest": "a3f1...90e2",
  "confirmedAt": "2026-12-05T08:05:00Z",
  "status": "PENDING",
  "staleReasons": [],
  "reviewedSnapshot": {
    "payload": {
      "noticeKind": "WARNING",
      "deliveryKind": "INITIAL",
      "title": "东校区暴雨黄色预警（含东门绕行提示）",
      "body": "预计未来2小时东校区将出现强降雨，东门地下通道易积水，请师生绕行北门并及时上报现场情况。",
      "campusIds": ["11111111-1111-4111-8111-000000000001"],
      "targetRoles": ["STUDENT_STAFF"],
      "needsAck": true
    },
    "audience": {
      "totalCount": 2,
      "audienceDigest": "a3f1...90e2",
      "campuses": [
        {
          "id": "11111111-1111-4111-8111-000000000001",
          "code": "EAST",
          "name": "东校区",
          "directoryVersion": 1
        }
      ],
      "targetRoles": ["STUDENT_STAFF"],
      "recipients": []
    }
  },
  "receipt": null
}
```

---

### 3.5 查询确认凭据与执行回执：`GET /api/v1/confirmations/{confirmationId}`

- **权限**：仅 `DUTY_ADMIN`，且为原确认人或对快照涉及全部校区具备授权（否则 `404 NOT_FOUND`）。
- **用途**：响应丢失后核实是否已执行；若已执行返回 `status: "EXECUTED"` 与非空 `receipt`；若未执行但实时守卫失败返回 `status: "STALE"` 与 `staleReasons`（如 `["AUDIENCE_CHANGED"]`、`["DRAFT_SUPERSEDED"]`、`["CAMPUS_GRANT_REVOKED"]`、`["TARGET_ALREADY_EXISTS"]`）。
- **成功响应**：`200 OK`，结构同 `3.4`。

---

## 4. 预警与定向通知管理接口（Web 管理端）

### 4.1 正式发布通知投递：`POST /api/v1/notices/{noticeId}/deliveries`

- **权限**：仅 `DUTY_ADMIN`，且实时具备快照中全部校区的管理授权（未授权返回 `403 FORBIDDEN`），并且必须是该 `confirmationId` 的原确认人。
- **幂等键**：**必须**携带请求头 `Idempotency-Key`（缺失返回 `422 VALIDATION_ERROR`）。
- **事务原子性**：同一数据库事务内写入 `notice`、`notice_delivery`、`notice_recipient`（去重名单）、`audit_fact`、`command_receipt` 并将草案标记为 `EXECUTED`。任意校验失败整事务回滚，并在独立事务向 `operation_attempt` 记失败尝试。

#### 请求头与请求体

- Header: `Idempotency-Key: publish-rain-east-001`
- Body (`application/json`):

```json
{
  "deliveryKind": "INITIAL",
  "confirmationId": "77777777-7777-4777-8777-000000000001",
  "expectedNoticeVersion": 0
}
```

#### 成功响应：`201 Created`（首次执行） / `200 OK`（同确认或同幂等键安全重放）

```json
{
  "replayed": false,
  "receiptId": "88888888-8888-4888-8888-000000000001",
  "notice": {
    "noticeId": "66666666-6666-4666-8666-000000000001",
    "kind": "WARNING",
    "title": "东校区暴雨黄色预警（含东门绕行提示）",
    "issuedBy": "22222222-2222-4222-8222-000000000002",
    "issuedByName": "李华（东校区值班管理员）",
    "firstPublishedAt": "2026-12-05T08:06:00Z",
    "version": 1
  },
  "delivery": {
    "deliveryId": "99999999-9999-4999-8999-000000000001",
    "noticeId": "66666666-6666-4666-8666-000000000001",
    "seq": 1,
    "kind": "INITIAL",
    "parentDeliveryId": null,
    "title": "东校区暴雨黄色预警（含东门绕行提示）",
    "body": "预计未来2小时东校区将出现强降雨，东门地下通道易积水，请师生绕行北门并及时上报现场情况。",
    "needsAck": true,
    "confirmationId": "77777777-7777-4777-8777-000000000001",
    "publishedBy": "22222222-2222-4222-8222-000000000002",
    "publishedByName": "李华（东校区值班管理员）",
    "publishedAt": "2026-12-05T08:06:00Z",
    "campusIds": ["11111111-1111-4111-8111-000000000001"],
    "targetRoles": ["STUDENT_STAFF"],
    "totalRecipients": 2,
    "readCount": 0,
    "acknowledgedCount": 0
  }
}
```

#### 失败样例：`409 STALE_CONFIRMATION`（确认后名单变化）

```json
{
  "code": "STALE_CONFIRMATION",
  "message": "确认后收件人名单或校区目录已发生变化，请重新核对名单并确认",
  "traceId": "c1f8a2b3-7d45-4f6a-9871-543210abcdef"
}
```

---

### 4.2 查询授权校区通知列表：`GET /api/v1/notices`

- **权限**：仅 `DUTY_ADMIN`。若传 `campusId` 且不在授权校区内，返回 `403 FORBIDDEN`。
- **Query 参数**：
  - `campusId`（可选 UUID）
  - `kind`（可选 `WARNING` / `GENERAL`）
  - `page`（默认 `1`，`>= 1`）
  - `size`（默认 `20`，`1–100`）
- **排序**：固定按 `(first_published_at DESC, notice.id DESC)`。

#### 成功响应：`200 OK`

```json
{
  "page": 1,
  "size": 20,
  "total": 1,
  "items": [
    {
      "noticeId": "66666666-6666-4666-8666-000000000001",
      "kind": "WARNING",
      "title": "东校区暴雨黄色预警（含东门绕行提示）",
      "issuedBy": "22222222-2222-4222-8222-000000000002",
      "issuedByName": "李华（东校区值班管理员）",
      "firstPublishedAt": "2026-12-05T08:06:00Z",
      "version": 1,
      "latestDeliveryId": "99999999-9999-4999-8999-000000000001",
      "latestSeq": 1,
      "latestDeliveryKind": "INITIAL",
      "needsAck": true,
      "campusIds": ["11111111-1111-4111-8111-000000000001"],
      "targetRoles": ["STUDENT_STAFF"],
      "totalRecipients": 2,
      "readCount": 1,
      "acknowledgedCount": 0
    }
  ]
}
```

---

### 4.3 查询通知的历次投递版本：`GET /api/v1/notices/{noticeId}/deliveries`

- **权限**：仅 `DUTY_ADMIN`，且通知覆盖范围与管理员授权校区有交集（否则返回 `404 NOT_FOUND`）。
- **排序**：固定按 `(seq DESC, delivery.id DESC)`。

#### 成功响应：`200 OK`

```json
{
  "notice": {
    "noticeId": "66666666-6666-4666-8666-000000000001",
    "kind": "WARNING",
    "title": "东校区暴雨黄色预警（含东门绕行提示）",
    "issuedBy": "22222222-2222-4222-8222-000000000002",
    "issuedByName": "李华（东校区值班管理员）",
    "firstPublishedAt": "2026-12-05T08:06:00Z",
    "version": 1
  },
  "items": [
    {
      "deliveryId": "99999999-9999-4999-8999-000000000001",
      "noticeId": "66666666-6666-4666-8666-000000000001",
      "seq": 1,
      "kind": "INITIAL",
      "parentDeliveryId": null,
      "title": "东校区暴雨黄色预警（含东门绕行提示）",
      "body": "预计未来2小时东校区将出现强降雨，东门地下通道易积水，请师生绕行北门并及时上报现场情况。",
      "needsAck": true,
      "confirmationId": "77777777-7777-4777-8777-000000000001",
      "publishedBy": "22222222-2222-4222-8222-000000000002",
      "publishedByName": "李华（东校区值班管理员）",
      "publishedAt": "2026-12-05T08:06:00Z",
      "campusIds": ["11111111-1111-4111-8111-000000000001"],
      "targetRoles": ["STUDENT_STAFF"],
      "totalRecipients": 2,
      "readCount": 1,
      "acknowledgedCount": 0
    }
  ]
}
```

---

### 4.4 核对投递收件名单与每人回执：`GET /api/v1/notices/{noticeId}/deliveries/{deliveryId}/recipients`

- **权限**：仅 `DUTY_ADMIN`；同时校验 `deliveryId` 确属 `noticeId` 且管理员有权查看该通知（否则 `404 NOT_FOUND`）。仅返回属于管理员授权校区的收件人行（若传 `campusId` 越权则返回 `403 FORBIDDEN`）。
- **Query 参数**：
  - `campusId`（可选 UUID）
  - `status`（可选：`ALL` / `UNREAD` / `READ_UNACKED` / `ACKNOWLEDGED`，默认 `ALL`）
  - `page`（默认 `1`，`>= 1`）
  - `size`（默认 `50`，`1–200`）
- **排序**：固定按 `(account.login ASC, account.id ASC)`。

#### 成功响应：`200 OK`

```json
{
  "noticeId": "66666666-6666-4666-8666-000000000001",
  "deliveryId": "99999999-9999-4999-8999-000000000001",
  "seq": 1,
  "needsAck": true,
  "totalRecipients": 2,
  "readCount": 1,
  "acknowledgedCount": 0,
  "page": 1,
  "size": 50,
  "total": 2,
  "items": [
    {
      "accountId": "22222222-2222-4222-8222-000000000004",
      "login": "student.east1",
      "displayName": "陈晨（东校区学生）",
      "campusAtPublish": "11111111-1111-4111-8111-000000000001",
      "campusCode": "EAST",
      "campusName": "东校区",
      "roleAtPublish": "STUDENT_STAFF",
      "readAt": "2026-12-05T08:10:00Z",
      "acknowledgedAt": null
    },
    {
      "accountId": "22222222-2222-4222-8222-000000000005",
      "login": "student.east2",
      "displayName": "林晓（东校区教师）",
      "campusAtPublish": "11111111-1111-4111-8111-000000000001",
      "campusCode": "EAST",
      "campusName": "东校区",
      "roleAtPublish": "STUDENT_STAFF",
      "readAt": null,
      "acknowledgedAt": null
    }
  ]
}
```

---

## 5. 个人消息中心接口（Mobile & Web）

### 5.1 查询本人收件箱：`GET /api/v1/inbox`

- **权限**：所有已登录有效账号，仅返回 `notice_recipient.account_id = 当前账号` 的投递记录。
- **Query 参数**：
  - `status`（可选：`ALL` / `UNREAD` / `NEEDS_ACK` / `ACKNOWLEDGED`，默认 `ALL`）
  - `page`（默认 `1`，`>= 1`）
  - `size`（默认 `20`，`1–100`）
- **排序**：固定按 `(published_at DESC, delivery_id DESC)`。

#### 成功响应：`200 OK`

```json
{
  "page": 1,
  "size": 20,
  "total": 1,
  "unreadCount": 1,
  "pendingAckCount": 1,
  "items": [
    {
      "deliveryId": "99999999-9999-4999-8999-000000000001",
      "noticeId": "66666666-6666-4666-8666-000000000001",
      "noticeKind": "WARNING",
      "deliveryKind": "INITIAL",
      "seq": 1,
      "title": "东校区暴雨黄色预警（含东门绕行提示）",
      "bodyPreview": "预计未来2小时东校区将出现强降雨，东门地下通道易积水，请师生绕行北门并及时上报现场情况。",
      "needsAck": true,
      "publishedAt": "2026-12-05T08:06:00Z",
      "publishedByName": "李华（东校区值班管理员）",
      "campusAtPublish": "11111111-1111-4111-8111-000000000001",
      "campusName": "东校区",
      "roleAtPublish": "STUDENT_STAFF",
      "readAt": null,
      "acknowledgedAt": null
    }
  ]
}
```

---

### 5.2 查询单条消息详情：`GET /api/v1/inbox/{deliveryId}`

- **权限**：仅该投递的实际收件人可查看，非收件人或不存在均返回 `404 NOT_FOUND`。
- **副作用**：无（纯只读查询）。

#### 成功响应：`200 OK`

```json
{
  "deliveryId": "99999999-9999-4999-8999-000000000001",
  "noticeId": "66666666-6666-4666-8666-000000000001",
  "noticeKind": "WARNING",
  "deliveryKind": "INITIAL",
  "seq": 1,
  "title": "东校区暴雨黄色预警（含东门绕行提示）",
  "body": "预计未来2小时东校区将出现强降雨，东门地下通道易积水，请师生绕行北门并及时上报现场情况。",
  "needsAck": true,
  "publishedAt": "2026-12-05T08:06:00Z",
  "publishedByName": "李华（东校区值班管理员）",
  "campusAtPublish": "11111111-1111-4111-8111-000000000001",
  "campusName": "东校区",
  "roleAtPublish": "STUDENT_STAFF",
  "readAt": null,
  "acknowledgedAt": null
}
```

---

### 5.3 记录已读：`PUT /api/v1/inbox/{deliveryId}/read`

- **权限**：仅该投递的实际收件人可调用（否则 `404 NOT_FOUND`）。
- **幂等性**：按自然唯一键 `(deliveryId, accountId)` 幂等；首次调用记录 `readAt = now`，重复调用保留首次 `readAt`。**绝不修改 `acknowledgedAt`**。

#### 成功响应：`200 OK`

```json
{
  "deliveryId": "99999999-9999-4999-8999-000000000001",
  "noticeId": "66666666-6666-4666-8666-000000000001",
  "needsAck": true,
  "readAt": "2026-12-05T08:10:00Z",
  "acknowledgedAt": null
}
```

---

### 5.4 主动确认收悉：`PUT /api/v1/inbox/{deliveryId}/acknowledgement`

- **权限**：仅该投递的实际收件人可调用（否则 `404 NOT_FOUND`）。
- **幂等性**：按自然唯一键 `(deliveryId, accountId)` 幂等；首次调用记录 `acknowledgedAt = now` 并写入审计事实，重复调用保留首次 `acknowledgedAt`。**绝不修改 `readAt`**。
- **错误响应**：若该投递 `needsAck = false`，返回 `409 ACK_NOT_REQUIRED`。

#### 成功响应：`200 OK`

```json
{
  "deliveryId": "99999999-9999-4999-8999-000000000001",
  "noticeId": "66666666-6666-4666-8666-000000000001",
  "needsAck": true,
  "readAt": "2026-12-05T08:10:00Z",
  "acknowledgedAt": "2026-12-05T08:12:30Z"
}
```
