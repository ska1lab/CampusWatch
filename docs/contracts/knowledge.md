# Files & Knowledge Base Contract — `/api/v1/files/*`, `/api/v1/knowledge/*`

- **状态**：已冻结（Frozen）
- **版本**：v1
- **首交切片**：S03（[#9](https://github.com/ska1lab/CampusWatch/issues/9)）
- **涉及端**：`backend/`、`web/`、`mobile/`
- **用途**：冻结受控文件上传/授权下载、公开知识来源登记、版本解析与 pgvector 索引、版本审核（启用/撤回/效期/实质变更）、失败重试、范围过滤检索以及条款原文定位的跨端接口契约。

---

## 1. 通用约定

- **鉴权头**：所有接口均要求携带 `Authorization: Bearer <token>`，服务端实时校验会话有效性与账号启用状态。
- **时间格式**：所有时间字段统一为 ISO-8601 UTC 字符串（如 `"2026-12-05T00:00:00Z"`）。
- **错误信封**：沿用 [README.md](./README.md) 的 `{ code, message, traceId }` 及响应头 `X-Trace-Id`。
- **幂等性**：
  - `POST /api/v1/files`、`POST /api/v1/knowledge/sources`、`POST /api/v1/knowledge/sources/{sourceId}/versions`、`POST /api/v1/knowledge/versions/{versionId}/reviews`、`POST /api/v1/knowledge/versions/{versionId}/index-attempts` 均支持可选请求头 `Idempotency-Key`（长度 1–128 非空白字符串）。
  - 同一操作者、同一操作与同一 `Idempotency-Key` 绑定请求内容摘要（SHA-256）：同内容重放返回原结果（`200 OK`）；同键异内容返回 `409 IDEMPOTENCY_CONFLICT`。
- **稳定分块与无重复索引**：
  - 每个条款在来源内具有稳定 `clauseKey`，每版条款具有唯一 `kb_clause_version(version_id, clause_id)`。
  - 每个分块 ID 为基于 `(versionId, clauseKey, ordinal)` 派生的确定性 UUID，`vector_store` 以同一 `chunkId` 作为主键幂等 upsert。对同一文件/版本重试入库**绝不产生重复的有效分块或重复向量行**。
- **现行检索与失败隔离**：
  - `POST /api/v1/knowledge/search` 仅检索同时满足以下条件的条款：`version.status = ACTIVE`、`version.indexStatus = READY`、`clauseVersion.withdrawnAt IS NULL`、`validFrom <= asOf`、`(validUntil IS NULL OR validUntil > asOf)`，且适用校区匹配当前查询范围。
  - 新版本入库解析或嵌入失败时，仅将该版本标记为 `indexStatus = FAILED` 并记录 `failureStep` 与 `failureMessage`，**不影响同一来源既有 `ACTIVE` 版本的检索与查阅**。
- **可见性与跨校区权限边界**：
  - `DUTY_ADMIN`：写操作（建版、审核、重试索引）要求对版本覆盖的全部校区拥有管理授权（`ALL_CAMPUSES` 要求具备全部校区授权，否则 `403 FORBIDDEN`）；读操作（版本详情、条款详情、文件下载）要求与授权校区有交集，越权具体对象返回 `404 NOT_FOUND`，检索显式传未授权 `campusId` 返回 `403 FORBIDDEN`。
  - `RESPONDER`：仅限本人所属校区（`homeCampusId`），检索显式传其他 `campusId` 返回 `403 FORBIDDEN`，访问非本人所属校区或未就绪条款/文件返回 `404 NOT_FOUND`。
  - `STUDENT_STAFF`：检索默认按 `homeCampusId` 过滤，可显式切换 `campusId` 核对目标校区公开有效预案；未启用、未就绪、已撤回或已过期版本的条款与文件均返回 `404 NOT_FOUND`。
  - 暂存文件（未关联至有效公开知识版本，或 `REPORT_ATTACHMENT` 等暂存用途）仅对上传者本人可见，其他账号下载返回 `404 NOT_FOUND`。

### 枚举定义

| 枚举 | 取值 | 说明 |
| :--- | :--- | :--- |
| `FilePurpose` | `KNOWLEDGE_SOURCE`、`REPORT_ATTACHMENT`、`FEEDBACK_ATTACHMENT`、`VERIFICATION_EVIDENCE` | 文件用途 |
| `FileValidationStatus` | `PASSED`、`REJECTED` | 安全校验状态（仅 `PASSED` 持久化并可关联） |
| `KnowledgeScopeType` | `ALL_CAMPUSES`、`SPECIFIC_CAMPUSES` | 适用范围类型 |
| `KnowledgeVersionStatus` | `DRAFT`、`ACTIVE`、`WITHDRAWN` | 版本审核与生效状态 |
| `KnowledgeIndexStatus` | `PENDING`、`PARSING`、`EMBEDDING`、`READY`、`FAILED` | 解析与向量索引状态 |
| `KnowledgeFailureStep` | `FETCH_FILE`、`PARSE_DOCUMENT`、`CHUNK_CLAUSES`、`EMBED_CHUNKS`、`WRITE_VECTOR_STORE` | 索引失败步骤诊断标识 |
| `KnowledgeReviewDecision` | `APPROVE`、`WITHDRAW` | 版本审核决定 |

### 错误码

| HTTP 状态码 | `code` | 说明 |
| :--- | :--- | :--- |
| `401` | `UNAUTHENTICATED` | 未登录、令牌无效/过期/已注销或账号禁用 |
| `403` | `FORBIDDEN` | 角色不匹配或请求包含未授权校区 |
| `404` | `NOT_FOUND` | 对象不存在，或当前用户无权知晓该对象存在 |
| `409` | `IDEMPOTENCY_CONFLICT` | 同一 `Idempotency-Key` 对应不同请求内容 |
| `409` | `VERSION_CONFLICT` | 来源编码重复、同来源版本号重复、乐观锁 `expectedVersion` 冲突或版本已撤回 |
| `409` | `INDEX_NOT_READY` | 尝试审核启用尚未索引就绪（`indexStatus != READY`）的版本 |
| `422` | `VALIDATION_ERROR` | 必填字段缺失、效期非法、无有效校区等输入校验失败 |
| `422` | `FILE_NAME_INVALID` | 文件名包含路径穿越、非法字符或缺少扩展名 |
| `422` | `FILE_SIZE_INVALID` | 文件为空或超过 10MB 限制 |
| `422` | `FILE_TYPE_NOT_ALLOWED` | MIME 类型不在用途白名单中，或扩展名与声明类型不匹配 |
| `422` | `FILE_SIGNATURE_MISMATCH` | 文件二进制魔数或 UTF-8 内容与声明类型不匹配 |

---

## 2. 受控文件接口

### 2.1 上传暂存文件：`POST /api/v1/files`

- **权限**：
  - `KNOWLEDGE_SOURCE` / `VERIFICATION_EVIDENCE`：仅 `DUTY_ADMIN`；
  - `REPORT_ATTACHMENT`：`STUDENT_STAFF`、`DUTY_ADMIN`；
  - `FEEDBACK_ATTACHMENT`：`RESPONDER`、`DUTY_ADMIN`。
- **允许媒体类型**：
  - `KNOWLEDGE_SOURCE`：`text/markdown`（`.md`/`.markdown`）、`text/plain`（`.txt`）、`application/pdf`（`.pdf`）。
  - 其余用途：上述文本/PDF 及 `image/png`、`image/jpeg`、`image/webp`。
- **幂等性**：可选 `Idempotency-Key`。首次上传返回 `201 Created`，同键同摘要重放返回 `200 OK`。

#### 请求（`multipart/form-data`）

| 字段 | 类型 | 必填 | 说明 |
| :--- | :--- | :--- | :--- |
| `file` | binary | 是 | 待校验文件内容（最大 10MB） |
| `purpose` | `FilePurpose` | 是 | 文件用途 |

#### 成功响应：`201 Created`

```json
{
  "fileId": "33333333-3333-4333-8333-000000000001",
  "uploaderId": "22222222-2222-4222-8222-000000000002",
  "purpose": "KNOWLEDGE_SOURCE",
  "originalFilename": "east-campus-flood-plan-v1.md",
  "mediaType": "text/markdown",
  "size": 1248,
  "digest": "6f8c2a9b41d0f3e1c9d7a8b123456789abcdef0123456789abcdef0123456789",
  "validationStatus": "PASSED",
  "createdAt": "2026-12-05T08:00:00Z"
}
```

#### 失败样例：`422 FILE_SIGNATURE_MISMATCH`

```json
{
  "code": "FILE_SIGNATURE_MISMATCH",
  "message": "File binary signature does not match declared media type application/pdf",
  "traceId": "9a1f2b3c-4d5e-6f70-8192-a3b4c5d6e7f8"
}
```

---

### 2.2 授权下载文件：`GET /api/v1/files/{fileId}`

- **权限**：按业务关联实时鉴权（见第 1 节）；无权访问或不存在统一返回 `404 NOT_FOUND`。
- **成功响应**：`200 OK`，返回文件原始字节流及以下响应头：
  - `Content-Type: <mediaType>`
  - `Content-Disposition: attachment; filename*=UTF-8''<encodedFilename>`
  - `X-Content-Type-Options: nosniff`
  - `ETag: "<sha256>"`

---

## 3. 公开知识来源与版本管理接口

### 3.1 查询知识来源目录：`GET /api/v1/knowledge/sources`

- **权限**：所有已登录账号。
  - `DUTY_ADMIN`：返回授权范围内可维护来源及全部可见版本（含草稿/失败/撤回版本）；若传未授权 `campusId` 返回 `403 FORBIDDEN`。
  - `STUDENT_STAFF` / `RESPONDER`：仅返回在目标校区存在 `ACTIVE` + `READY` + 当前有效版本的公开来源及对应有效版本。
- **Query 参数**：
  - `campusId`（可选 UUID）
  - `keyword`（可选字符串，按标题/来源编码/发布单位模糊匹配）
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
      "sourceId": "44444444-4444-4444-8444-000000000001",
      "sourceCode": "FLOOD-EAST-PLAN",
      "title": "东校区暴雨防汛应急预案",
      "publisher": "校园安全保卫处",
      "publicOrigin": "校务公开栏 · 2026 年修订版",
      "summary": "明确东校区暴雨积水预警响应、低洼区域警戒与排水排险分工。",
      "createdBy": "22222222-2222-4222-8222-000000000002",
      "createdAt": "2026-12-05T08:00:00Z",
      "updatedAt": "2026-12-05T08:05:00Z",
      "versions": [
        {
          "versionId": "55555555-5555-4555-8555-000000000001",
          "edition": "2026.1",
          "fileId": "33333333-3333-4333-8333-000000000001",
          "originalFilename": "east-campus-flood-plan-v1.md",
          "status": "ACTIVE",
          "indexStatus": "READY",
          "failureStep": null,
          "scopeType": "SPECIFIC_CAMPUSES",
          "campuses": [
            {
              "id": "11111111-1111-4111-8111-000000000001",
              "code": "EAST",
              "name": "东校区"
            }
          ],
          "validFrom": "2026-01-01T00:00:00Z",
          "validUntil": null,
          "clauseCount": 3,
          "chunkCount": 3,
          "version": 2,
          "createdAt": "2026-12-05T08:01:00Z"
        }
      ]
    }
  ]
}
```

---

### 3.2 登记公开知识来源：`POST /api/v1/knowledge/sources`

- **权限**：仅 `DUTY_ADMIN`。
- **幂等性**：可选 `Idempotency-Key`。

#### 请求体（`application/json`）

```json
{
  "sourceCode": "FLOOD-EAST-PLAN",
  "title": "东校区暴雨防汛应急预案",
  "publisher": "校园安全保卫处",
  "publicOrigin": "校务公开栏 · 2026 年修订版",
  "summary": "明确东校区暴雨积水预警响应、低洼区域警戒与排水排险分工。"
}
```

#### 成功响应：`201 Created`

返回 `KnowledgeSourceVO`（`versions` 为空数组 `[]`）。

---

### 3.3 提交资料版本并触发解析与索引：`POST /api/v1/knowledge/sources/{sourceId}/versions`

- **权限**：仅 `DUTY_ADMIN`，且具备 `scopeType` / `campusIds` 覆盖的全部校区授权（否则 `403 FORBIDDEN`）。
- **幂等性**：可选 `Idempotency-Key`。同一 `sourceId` 下 `edition` 不可重复（冲突返回 `409 VERSION_CONFLICT`）。
- **行为**：
  - 校验 `fileId` 为已通过校验的 `KNOWLEDGE_SOURCE` 文件。
  - 创建 `kb_version`（初始 `status = DRAFT`）并执行文档解析、条款切片、确定性分块、向量嵌入与 `vector_store` 写入。
  - 成功时 `indexStatus = READY`；失败时保留该版本并标记 `indexStatus = FAILED`、`failureStep` 与 `failureMessage`，同时不影响同来源已生效版本。

#### 请求体（`application/json`）

```json
{
  "edition": "2026.1",
  "fileId": "33333333-3333-4333-8333-000000000001",
  "scopeType": "SPECIFIC_CAMPUSES",
  "campusIds": ["11111111-1111-4111-8111-000000000001"],
  "validFrom": "2026-01-01T00:00:00Z",
  "validUntil": null,
  "changeSummary": "首次入库 2026 年东校区防汛应急预案"
}
```

#### 成功响应：`201 Created`

返回 `KnowledgeVersionDetailResponse`（结构见 `3.4`）。

---

### 3.4 查询版本详情、索引状态与条款清单：`GET /api/v1/knowledge/versions/{versionId}`

- **权限**：仅 `DUTY_ADMIN`，且版本适用范围与管理员授权校区存在交集（否则 `404 NOT_FOUND`）。

#### 成功响应：`200 OK`

```json
{
  "versionId": "55555555-5555-4555-8555-000000000001",
  "sourceId": "44444444-4444-4444-8444-000000000001",
  "sourceCode": "FLOOD-EAST-PLAN",
  "sourceTitle": "东校区暴雨防汛应急预案",
  "publisher": "校园安全保卫处",
  "publicOrigin": "校务公开栏 · 2026 年修订版",
  "edition": "2026.1",
  "fileId": "33333333-3333-4333-8333-000000000001",
  "originalFilename": "east-campus-flood-plan-v1.md",
  "mediaType": "text/markdown",
  "digest": "6f8c2a9b41d0f3e1c9d7a8b123456789abcdef0123456789abcdef0123456789",
  "status": "DRAFT",
  "indexStatus": "READY",
  "failureStep": null,
  "failureMessage": null,
  "indexAttemptCount": 1,
  "scopeType": "SPECIFIC_CAMPUSES",
  "campuses": [
    {
      "id": "11111111-1111-4111-8111-000000000001",
      "code": "EAST",
      "name": "东校区"
    }
  ],
  "validFrom": "2026-01-01T00:00:00Z",
  "validUntil": null,
  "changeSummary": "首次入库 2026 年东校区防汛应急预案",
  "supersedesVersionId": null,
  "reviewedBy": null,
  "reviewedAt": null,
  "reviewReason": null,
  "version": 1,
  "clauseCount": 3,
  "chunkCount": 3,
  "createdBy": "22222222-2222-4222-8222-000000000002",
  "createdAt": "2026-12-05T08:01:00Z",
  "updatedAt": "2026-12-05T08:01:00Z",
  "clauses": [
    {
      "clauseVersionId": "66666666-6666-4666-8666-000000000001",
      "clauseId": "77777777-7777-4777-8777-000000000001",
      "clauseKey": "ART-1",
      "locator": "第1章 预警响应 > 第1条 预警颜色与事件定级分离",
      "clauseTitle": "第1条 预警颜色与事件定级分离",
      "originalText": "气象或校内暴雨预警颜色仅用于预防提示与分级警戒，具体校园积水事件风险等级须由值班管理员核实积水深度及通行影响后人工定级。",
      "materialRevision": 1,
      "chunkCount": 1,
      "validFrom": "2026-01-01T00:00:00Z",
      "validUntil": null,
      "withdrawnAt": null
    }
  ]
}
```

---

### 3.5 审核启用或撤回版本：`POST /api/v1/knowledge/versions/{versionId}/reviews`

- **权限**：仅 `DUTY_ADMIN`，且对版本覆盖的全部校区拥有管理授权（跨多校区/全校版本需相应范围授权，否则 `403 FORBIDDEN`；不可见版本返回 `404 NOT_FOUND`）。
- **并发与约束**：
  - `expectedVersion` 须匹配 `kb_version.version`（否则 `409 VERSION_CONFLICT`）。
  - `decision = APPROVE` 要求 `indexStatus == READY`（否则 `409 INDEX_NOT_READY`）且当前 `status != WITHDRAWN`。
  - `decision = WITHDRAW` 将版本置为 `WITHDRAWN` 并为该版本所有条款写入 `withdrawnAt`。
  - `materialChangedClauseKeys` 中声明的条款将递增对应逻辑条款的 `material_revision`。

#### 请求体（`application/json`）

```json
{
  "decision": "APPROVE",
  "expectedVersion": 1,
  "reason": "核对发布单位、东校区适用范围及原文条款无误，准予启用",
  "validFrom": "2026-01-01T00:00:00Z",
  "validUntil": null,
  "supersedesVersionId": null,
  "materialChangedClauseKeys": []
}
```

#### 成功响应：`200 OK`

返回更新后的 `KnowledgeVersionDetailResponse`（`status = "ACTIVE"`，`version` 递增）。

---

### 3.6 重试版本解析与索引：`POST /api/v1/knowledge/versions/{versionId}/index-attempts`

- **权限**：仅 `DUTY_ADMIN`，且对版本覆盖的全部校区拥有管理授权。
- **行为**：对未撤回的版本重新执行解析、确定性分块与向量 upsert；成功时置为 `indexStatus = READY` 并清空 `failureStep`/`failureMessage`，失败时更新 `failureStep`/`failureMessage` 并递增 `indexAttemptCount`。重复重试**不产生重复分块**。
- **幂等性**：可选 `Idempotency-Key`。

#### 请求体（可选，可为空对象 `{}`）

```json
{}
```

#### 成功响应：`200 OK`

返回更新后的 `KnowledgeVersionDetailResponse`。

---

## 4. 公开知识检索与原文定位接口

### 4.1 范围过滤条款检索：`POST /api/v1/knowledge/search`

- **权限**：所有已登录账号。
  - `DUTY_ADMIN`：传未授权 `campusId` 返回 `403 FORBIDDEN`；省略时按全部授权校区检索。
  - `RESPONDER`：传非本人 `homeCampusId` 返回 `403 FORBIDDEN`；省略时按 `homeCampusId` 检索。
  - `STUDENT_STAFF`：省略 `campusId` 时默认按 `homeCampusId` 检索；可显式指定有效 `campusId` 查询该校区适用的公开有效条款。
  - 仅 `DUTY_ADMIN` 允许传自定义 `asOf` 时间点（非管理员传入 `asOf` 忽略或仅以当前服务端时间为准，契约约定非管理员传自定义历史 `asOf` 返回 `403 FORBIDDEN`）。
- **过滤口径**：严格限定 `status = ACTIVE`、`indexStatus = READY`、`withdrawnAt IS NULL`、效期覆盖 `asOf` 且适用范围匹配目标校区。

#### 请求体（`application/json`）

```json
{
  "query": "东门地下通道暴雨积水警戒与抽排",
  "campusId": "11111111-1111-4111-8111-000000000001",
  "sourceId": null,
  "topK": 5
}
```

#### 成功响应：`200 OK`

```json
{
  "query": "东门地下通道暴雨积水警戒与抽排",
  "asOf": "2026-12-05T08:10:00Z",
  "effectiveCampusIds": ["11111111-1111-4111-8111-000000000001"],
  "total": 1,
  "items": [
    {
      "chunkId": "88888888-8888-4888-8888-000000000002",
      "clauseVersionId": "66666666-6666-4666-8666-000000000002",
      "clauseId": "77777777-7777-4777-8777-000000000002",
      "clauseKey": "ART-2",
      "versionId": "55555555-5555-4555-8555-000000000001",
      "edition": "2026.1",
      "sourceId": "44444444-4444-4444-8444-000000000001",
      "sourceCode": "FLOOD-EAST-PLAN",
      "sourceTitle": "东校区暴雨防汛应急预案",
      "publisher": "校园安全保卫处",
      "locator": "第2章 现场处置 > 第2条 东门地下通道积水警戒与排水",
      "clauseTitle": "第2条 东门地下通道积水警戒与排水",
      "snippet": "东门地下通道出现积水漫过排水沟时，应同步安排警戒封控与移动泵抽排两项协同任务，并在入口设置绕行北门提示。",
      "startOffset": 0,
      "endOffset": 55,
      "score": 0.8921,
      "scopeType": "SPECIFIC_CAMPUSES",
      "campuses": [
        {
          "id": "11111111-1111-4111-8111-000000000001",
          "code": "EAST",
          "name": "东校区"
        }
      ],
      "validFrom": "2026-01-01T00:00:00Z",
      "validUntil": null,
      "fileId": "33333333-3333-4333-8333-000000000001"
    }
  ]
}
```

---

### 4.2 查看条款原文与定位上下文：`GET /api/v1/knowledge/clauses/{clauseVersionId}`

- **权限**：
  - `DUTY_ADMIN`：版本覆盖范围与授权校区有交集即可查阅（含历史/草稿/已撤回条款，便于审核与复盘追溯），否则 `404 NOT_FOUND`。
  - `RESPONDER`：仅限 `ACTIVE` + `READY` + 未撤回 + 当前有效且适用于 `homeCampusId` 的条款，否则 `404 NOT_FOUND`。
  - `STUDENT_STAFF`：仅限 `ACTIVE` + `READY` + 未撤回 + 当前有效的公开条款，否则 `404 NOT_FOUND`。

#### 成功响应：`200 OK`

```json
{
  "clauseVersionId": "66666666-6666-4666-8666-000000000002",
  "clauseId": "77777777-7777-4777-8777-000000000002",
  "clauseKey": "ART-2",
  "materialRevision": 1,
  "locator": "第2章 现场处置 > 第2条 东门地下通道积水警戒与排水",
  "clauseTitle": "第2条 东门地下通道积水警戒与排水",
  "originalText": "东门地下通道出现积水漫过排水沟时，应同步安排警戒封控与移动泵抽排两项协同任务，并在入口设置绕行北门提示。",
  "validFrom": "2026-01-01T00:00:00Z",
  "validUntil": null,
  "withdrawnAt": null,
  "source": {
    "sourceId": "44444444-4444-4444-8444-000000000001",
    "sourceCode": "FLOOD-EAST-PLAN",
    "title": "东校区暴雨防汛应急预案",
    "publisher": "校园安全保卫处",
    "publicOrigin": "校务公开栏 · 2026 年修订版"
  },
  "version": {
    "versionId": "55555555-5555-4555-8555-000000000001",
    "edition": "2026.1",
    "status": "ACTIVE",
    "indexStatus": "READY",
    "scopeType": "SPECIFIC_CAMPUSES",
    "campuses": [
      {
        "id": "11111111-1111-4111-8111-000000000001",
        "code": "EAST",
        "name": "东校区"
      }
    ],
    "validFrom": "2026-01-01T00:00:00Z",
    "validUntil": null,
    "supersedesVersionId": null,
    "fileId": "33333333-3333-4333-8333-000000000001",
    "originalFilename": "east-campus-flood-plan-v1.md",
    "mediaType": "text/markdown"
  },
  "prevClause": {
    "clauseVersionId": "66666666-6666-4666-8666-000000000001",
    "clauseKey": "ART-1",
    "locator": "第1章 预警响应 > 第1条 预警颜色与事件定级分离",
    "clauseTitle": "第1条 预警颜色与事件定级分离"
  },
  "nextClause": null,
  "chunks": [
    {
      "chunkId": "88888888-8888-4888-8888-000000000002",
      "ordinal": 0,
      "startOffset": 0,
      "endOffset": 55
    }
  ]
}
```
