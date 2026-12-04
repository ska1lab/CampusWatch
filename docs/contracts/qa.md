# Grounded QA & Conflict Resolution Contract — `/api/v1/knowledge/answers/*`

- **状态**：已冻结（Frozen）
- **版本**：v1
- **首交切片**：S05（[#11](https://github.com/ska1lab/CampusWatch/issues/11)）
- **涉及端**：`backend/`、`web/`、`mobile/`
- **用途**：冻结带逐项原文引用的公开制度问答（SSE 流式与非流式 JSON 双模式）、断流恢复查询、证据不足/缺必要事实/有效条款冲突三类反馈，以及值班管理员人工采信记录的跨端接口契约。

---

## 1. 通用约定

- **鉴权头**：所有接口均要求携带 `Authorization: Bearer <token>`，服务端实时校验会话有效性与账号启用状态。
- **时间格式**：统一使用 ISO-8601 UTC 字符串（如 `"2026-12-05T08:15:00Z"`）。
- **错误信封**：前置校验、鉴权与冲突错误沿用 [README.md](./README.md) 的 `{ code, message, traceId }` 与响应头 `X-Trace-Id`（即便请求带 `Accept: text/event-stream`，前置 4xx 错误仍以标准 JSON 错误信封返回）。
- **双模式与断流恢复（遵守 [README.md](./README.md) 第 2 节）**：
  - `POST /api/v1/knowledge/answers` 依据请求头 `Accept` 自动选择传输模式：
    - `Accept: text/event-stream`（含该媒体类型）：返回 `200 OK`、`Content-Type: text/event-stream; charset=utf-8`、`Cache-Control: no-cache` 与 `Location: /api/v1/knowledge/answers/{answerId}`（已在 CORS 中暴露）。
    - `Accept: application/json` 或未指定 SSE：返回 `201 Created`（幂等重放返回 `200 OK`）、`Location: /api/v1/knowledge/answers/{answerId}`，响应体为完整的 `QaAnswerResponse`（与 `GET /api/v1/knowledge/answers/{answerId}` 同构，包含同等引用与最终状态）。
  - 流式响应中 `delta` 仅用于增量预览；完整逐项引用、缺失事实、冲突分组与人工采信记录以 `GET /api/v1/knowledge/answers/{answerId}` 为单一事实源。传输中断后，客户端凭 `Location`（或首帧 `answerId`）直接查回同一回答，或携带同一 `Idempotency-Key` 重试取得同一 `answerId`。
- **幂等性**：
  - `POST /api/v1/knowledge/answers` 与 `POST /api/v1/knowledge/answers/{answerId}/resolutions` 均支持可选请求头 `Idempotency-Key`（长度 1–128 非空白字符串）。
  - 同一操作者、同一操作与同一 `Idempotency-Key` 绑定请求内容摘要（SHA-256）：
    - 同键同内容重放：JSON 模式返回 `200 OK` 与原结果；SSE 模式以同一 `Location` 回放已存回答文本片段并发送 `done`（`replayed: true`）或 `error` 终帧，绝不重复创建 `qa_answer` 或 `qa_resolution`。
    - 同键异内容：返回 `409 IDEMPOTENCY_CONFLICT`。
- **现行有效条款检索口径**：
  - 严格复用 S03 范围与效期过滤：仅检索 `kb_version.status = 'ACTIVE'`、`kb_version.index_status = 'READY'`、`kb_clause_version.withdrawn_at IS NULL`、`valid_from <= retrievedAt`、`(valid_until IS NULL OR valid_until > retrievedAt)` 且适用校区匹配当前范围的条款。
  - **已过期、已撤回、草稿、索引失败或适用校区不符的条款绝不进入问答依据**。
  - 生成器返回的每一条引用均经后端校验，必须对应本次有效检索结果中的真实 `(clauseVersionId, chunkId)`，拒绝编造来源。
- **可见性与权限边界**：
  - `POST /api/v1/knowledge/answers`：所有已登录账号均可提问。
    - `campusId` 校验：`DUTY_ADMIN` 传未授权校区返回 `403 FORBIDDEN`；`RESPONDER` 传非本人 `homeCampusId` 返回 `403 FORBIDDEN`；`STUDENT_STAFF` 可传任意有效校区（不存在返回 `422 VALIDATION_ERROR`）。
    - `contextType = INCIDENT`：仅 `DUTY_ADMIN` 可绑定授权校区内的事件（非管理员 `403 FORBIDDEN`，事件不存在或无校区权限 `404 NOT_FOUND`）。
    - `contextType = REPORT`：上报人本人或发生地授权 `DUTY_ADMIN` 可绑定（其余 `404 NOT_FOUND`）。
    - `asOf`：仅 `DUTY_ADMIN` 可指定历史检索时点，非管理员传入返回 `403 FORBIDDEN`。
  - `GET /api/v1/knowledge/answers/{answerId}`：
    - 提问人本人（`askerId == actor.accountId`）始终可见；
    - 当 `contextType == INCIDENT` 或 `REPORT` 时，对对应事件/上报发生校区拥有管理授权的 `DUTY_ADMIN` 可见；
    - 其他账号（含另一名师生、处置人员、无该校区权限的管理员）一律返回 `404 NOT_FOUND`。
  - `POST /api/v1/knowledge/answers/{answerId}/resolutions`：
    - 仅 `DUTY_ADMIN` 可调用（非管理员返回 `403 FORBIDDEN`）；
    - 须对该回答可见（不可见返回 `404 NOT_FOUND`）且拥有回答所属校区的管理权限（否则 `403 FORBIDDEN`）；
    - 仅允许对 `status == CONFLICT` 的回答记录人工采信（其余状态返回 `409 QA_RESOLUTION_NOT_APPLICABLE`）；
    - 人工采信仅追加写入 `qa_resolution` 与 `audit_fact`，**绝不改写原回答正文、原始引用与 `CONFLICT` 状态**。

### 枚举定义

| 枚举 | 取值 | 说明 |
| :--- | :--- | :--- |
| `QaContextType` | `GENERAL`、`INCIDENT`、`REPORT` | 问答关联的授权业务上下文类型 |
| `QaAnswerStatus` | `ANSWERED`、`NEEDS_CLARIFICATION`、`INSUFFICIENT_EVIDENCE`、`CONFLICT`、`FAILED` | 问答最终状态 |
| `QaClaimEvidenceStatus` | `SUPPORTED`、`UNSUPPORTED`、`CONFLICTING` | 单项陈述的证据支持状态 |

### 错误码

| HTTP 状态码 | `code` | 说明 |
| :--- | :--- | :--- |
| `401` | `UNAUTHENTICATED` | 未登录、令牌无效/过期/已注销或账号禁用 |
| `403` | `FORBIDDEN` | 角色无权执行该操作、请求含未授权校区或非管理员指定 `asOf` |
| `404` | `NOT_FOUND` | 回答、关联事件/上报或父回答不存在，或当前账号无权查看 |
| `409` | `IDEMPOTENCY_CONFLICT` | 同一 `Idempotency-Key` 对应不同请求内容 |
| `409` | `QA_RESOLUTION_NOT_APPLICABLE` | 尝试对非 `CONFLICT` 状态的回答记录冲突采信 |
| `422` | `VALIDATION_ERROR` | 问题为空、参数超限、校区不存在或采信条款不在本次引用集合中 |
| SSE `error` / `FAILED` | `LLM_TIMEOUT` | 模型调用超时，回答已持久化为 `FAILED`，可通过 GET 回查 |
| SSE `error` / `FAILED` | `LLM_PROVIDER_ERROR` | 外部模型返回异常或输出不可解析，回答已持久化为 `FAILED` |

---

## 2. 发起带来源问答（SSE / JSON 双模式）：`POST /api/v1/knowledge/answers`

- **权限**：所有已登录账号（按第 1 节校验 `campusId`、`contextType`/`contextId`、`parentAnswerId` 与 `asOf`）。
- **缺失事实与冲突行为**：
  1. **缺少校区或关键事实（`NEEDS_CLARIFICATION`）**：当提问未提供 `campusId`（且无事件/上报上下文，问题正文亦未明确指向唯一可选校区），而当前账号面对多个可选校区（如师生或多校区管理员）时，后端不猜测校区，直接返回 `status = NEEDS_CLARIFICATION`，并在 `missingFacts` 中仅追问必要事实（如 `campusId`；教学楼疑似火情缺少具体楼宇/楼层信息时一并标注必要地点事实）。调用方可在补充事实后携 `parentAnswerId` 再次提问。
  2. **无适用有效条款（`INSUFFICIENT_EVIDENCE`）**：在有效范围与效期内未检索到达到相关度阈值的现行条款时，返回 `status = INSUFFICIENT_EVIDENCE`，明确指出证据缺口并提示人工核实，不编造处置结论（`citations = []`）。
  3. **有效条款冲突（`CONFLICT`）**：检索到两份及以上同范围现行有效条款存在冲突指令时，返回 `status = CONFLICT`，在 `conflictGroups` 与 `citations`（带 `conflictSide`）中**并列展示冲突各方来源、版本与原文定位**，不擅自择一替代人工判断，并提示由值班管理员记录人工采信。
  4. **正常有据回答（`ANSWERED`）**：将每项制度判断拆分为独立 `claims`，并通过 `qa_citation` 逐项指向 `clauseVersionId`、`chunkId`、文档版本 `edition`、`locator` 与字符范围 `quotedRange`。

### 请求体（`application/json`）

```json
{
  "question": "东门地下通道暴雨积水该如何处置？预警颜色能直接当风险等级吗？",
  "campusId": "11111111-1111-4111-8111-000000000001",
  "contextType": "GENERAL",
  "contextId": null,
  "parentAnswerId": null,
  "supplementFacts": {
    "location": "东门地下通道"
  },
  "topK": 6,
  "asOf": null
}
```

| 字段 | 类型 | 必填 | 说明 |
| :--- | :--- | :--- | :--- |
| `question` | string | 是 | 问题或补充说明（1–2000 字符） |
| `campusId` | UUID | 否 | 目标校区 ID；缺省时按上下文或追问策略判定 |
| `contextType` | `QaContextType` | 否 | 默认 `GENERAL` |
| `contextId` | UUID | 条件 | `contextType` 为 `INCIDENT` 或 `REPORT` 时必填；为 `GENERAL` 时须为空 |
| `parentAnswerId` | UUID | 否 | 追问补充时指向前一次 `qa_answer` ID |
| `supplementFacts` | `Record<string, string>` | 否 | 结构化补充事实（最多 20 项，键 <= 64 字符，值 <= 500 字符） |
| `topK` | integer | 否 | 候选条款数（`1–12`，默认 `6`） |
| `asOf` | ISO-8601 UTC | 否 | 仅 `DUTY_ADMIN` 可指定的历史检索时点 |

### SSE 模式成功响应：`200 OK`（`Accept: text/event-stream`）

响应头包含：
- `Content-Type: text/event-stream; charset=utf-8`
- `Cache-Control: no-cache`
- `Location: /api/v1/knowledge/answers/99999999-9999-4999-8999-000000000001`
- `X-Trace-Id: <traceId>`

事件流示例（正常完成）：

```text
event: delta
data: {"answerId":"99999999-9999-4999-8999-000000000001","content":"1. 气象或校内暴雨预警颜色仅用于前期风险提示与定向通知，"}

event: delta
data: {"answerId":"99999999-9999-4999-8999-000000000001","content":"不能直接替代事件风险等级，须由值班管理员核实后人工定级。"}

event: done
data: {"answerId":"99999999-9999-4999-8999-000000000001","status":"ANSWERED","replayed":false,"usage":{"promptTokens":180,"completionTokens":96}}

```

事件流示例（模型超时失败，单终帧）：

```text
event: error
data: {"answerId":"99999999-9999-4999-8999-000000000099","code":"LLM_TIMEOUT","message":"模型生成响应超时，请稍后重试或直接查看检索条款原文"}

```

### JSON 兜底模式成功响应：`201 Created`（幂等重放为 `200 OK`）

响应头包含 `Location: /api/v1/knowledge/answers/{answerId}`，响应体结构与第 3 节 `GET /api/v1/knowledge/answers/{answerId}` 完全一致。

---

## 3. 查询问答详情与断流恢复：`GET /api/v1/knowledge/answers/{answerId}`

- **权限**：提问人本人，或当回答关联 `INCIDENT` / `REPORT` 时拥有发生校区授权的 `DUTY_ADMIN`；其余返回 `404 NOT_FOUND`。
- **用途**：
  1. SSE 收到 `done` 或断流后读取完整的逐项引用、冲突清单、缺失事实和最终状态；
  2. 历史回答回溯当时所用条款版本（`clauseVersionId`、`versionId`、`edition`、`locator`、`quotedRange`）及管理员人工采信记录。

### 成功响应样例 A（`ANSWERED` — R雨 暴雨积水）：`200 OK`

```json
{
  "answerId": "99999999-9999-4999-8999-000000000001",
  "askerId": "22222222-2222-4222-8222-000000000004",
  "parentAnswerId": null,
  "contextType": "GENERAL",
  "contextId": null,
  "campusId": "11111111-1111-4111-8111-000000000001",
  "effectiveCampusIds": ["11111111-1111-4111-8111-000000000001"],
  "question": "东门地下通道暴雨积水该如何处置？预警颜色能直接当风险等级吗？",
  "supplementFacts": {},
  "retrievedAt": "2026-12-05T08:15:00Z",
  "status": "ANSWERED",
  "answerText": "1. 气象或校内暴雨预警颜色仅用于前期风险提示与定向通知，不能直接替代校园安全事件的风险等级，须由值班管理员核实后人工定级。\n2. 东门地下通道出现明显积水并影响通行时，值班管理员定级后应至少安排警戒线与绕行北门引导标识、移动抽水泵清淤抽排两项必办协同任务。",
  "claims": [
    {
      "claimNo": 1,
      "statement": "气象或校内暴雨预警颜色仅用于前期风险提示与定向通知，不能直接替代校园安全事件的风险等级，须由值班管理员核实后人工定级。",
      "supported": true,
      "evidenceStatus": "SUPPORTED",
      "citationIds": ["aaaaaaaa-aaaa-4aaa-8aaa-000000000001"]
    },
    {
      "claimNo": 2,
      "statement": "东门地下通道出现明显积水并影响通行时，定级后应至少安排设置警戒线与绕行北门引导标识、调派移动抽水泵清淤抽排两项必办协同任务。",
      "supported": true,
      "evidenceStatus": "SUPPORTED",
      "citationIds": ["aaaaaaaa-aaaa-4aaa-8aaa-000000000002"]
    }
  ],
  "citations": [
    {
      "citationId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000001",
      "claimNo": 1,
      "chunkId": "88888888-8888-4888-8888-000000000001",
      "clauseVersionId": "66666666-6666-4666-8666-000000000001",
      "clauseId": "77777777-7777-4777-8777-000000000001",
      "clauseKey": "ART-1",
      "versionId": "55555555-5555-4555-8555-000000000001",
      "edition": "2026.1",
      "sourceId": "44444444-4444-4444-8444-000000000001",
      "sourceCode": "FLOOD-EAST-PLAN",
      "sourceTitle": "东校区暴雨防汛应急预案",
      "publisher": "校园安全保卫处",
      "locator": "第1章 预警与定级原则 > 第1条 预警颜色与事件定级分离",
      "clauseTitle": "第1条 预警颜色与事件定级分离",
      "quotedRange": "0..92",
      "startOffset": 0,
      "endOffset": 92,
      "quotedText": "气象部门或校内发布的暴雨黄色、橙色预警颜色仅用于前期风险提示与定向通知，不能直接替代校园安全事件的风险等级。值班管理员须结合现场积水深度、受影响教学与通行范围核实后人工定级。",
      "score": 0.9125,
      "conflictSide": null
    }
  ],
  "missingFacts": [],
  "conflictSummary": null,
  "conflictGroups": [],
  "resolutions": [],
  "modelName": "deterministic-grounded-qa-v1",
  "promptVersion": "qa-grounded-v1",
  "usage": {
    "promptTokens": 180,
    "completionTokens": 96
  },
  "errorCode": null,
  "errorMessage": null,
  "createdAt": "2026-12-05T08:15:00Z"
}
```

### 成功响应样例 B（`NEEDS_CLARIFICATION` — 缺校区/地点不明）：`200 OK`

```json
{
  "answerId": "99999999-9999-4999-8999-000000000002",
  "askerId": "22222222-2222-4222-8222-000000000004",
  "parentAnswerId": null,
  "contextType": "GENERAL",
  "contextId": null,
  "campusId": null,
  "effectiveCampusIds": [],
  "question": "教学楼疑似闻到烟味，不知道具体在哪个校区和楼层，现在该按哪条预案处置？",
  "supplementFacts": {},
  "retrievedAt": "2026-12-05T08:16:00Z",
  "status": "NEEDS_CLARIFICATION",
  "answerText": "当前缺少判断适用预案所需的必要事实，请先补充后再为您定位对应有效条款：\n- 发生校区：请明确事件涉及的具体校区（如东校区或西校区），以便过滤该校区现行有效预案。\n- 具体楼宇与楼层：请补充疑似烟味或火情所在的教学楼名称、楼层或大致位置。",
  "claims": [],
  "citations": [],
  "missingFacts": [
    {
      "field": "campusId",
      "label": "发生校区",
      "prompt": "请明确事件涉及的具体校区（如东校区或西校区），以便过滤该校区现行有效预案。",
      "required": true
    },
    {
      "field": "location",
      "label": "具体楼宇与楼层",
      "prompt": "请补充疑似烟味或火情所在的教学楼名称、楼层或大致位置。",
      "required": true
    }
  ],
  "conflictSummary": null,
  "conflictGroups": [],
  "resolutions": [],
  "modelName": "deterministic-grounded-qa-v1",
  "promptVersion": "qa-grounded-v1",
  "usage": {
    "promptTokens": 42,
    "completionTokens": 58
  },
  "errorCode": null,
  "errorMessage": null,
  "createdAt": "2026-12-05T08:16:00Z"
}
```

### 成功响应样例 C（`CONFLICT` — 有效条款冲突并列来源）：`200 OK`

```json
{
  "answerId": "99999999-9999-4999-8999-000000000003",
  "askerId": "22222222-2222-4222-8222-000000000002",
  "parentAnswerId": null,
  "contextType": "GENERAL",
  "contextId": null,
  "campusId": "11111111-1111-4111-8111-000000000001",
  "effectiveCampusIds": ["11111111-1111-4111-8111-000000000001"],
  "question": "东校区教学楼闻到焦糊味但尚未见明火时，是否应立即切断全楼总电源？",
  "supplementFacts": {},
  "retrievedAt": "2026-12-05T08:17:00Z",
  "status": "CONFLICT",
  "answerText": "在东校区现行有效预案中检索到存在冲突的处置规定，系统已并列展示双方来源条款，不擅自替人工择一执行，请值班管理员结合现场情况审阅并记录采信理由。",
  "claims": [
    {
      "claimNo": 1,
      "statement": "来源 A 规定发现疑似火情或持续焦糊味时应立即切断所在楼宇非消防及总电源并组织疏散。",
      "supported": true,
      "evidenceStatus": "CONFLICTING",
      "citationIds": ["aaaaaaaa-aaaa-4aaa-8aaa-000000000011"]
    },
    {
      "claimNo": 2,
      "statement": "来源 B 规定未确认明火前禁止擅自切断教学实验楼总电源，须先派专业人员核实设备状态后再决定断电范围。",
      "supported": true,
      "evidenceStatus": "CONFLICTING",
      "citationIds": ["aaaaaaaa-aaaa-4aaa-8aaa-000000000012"]
    }
  ],
  "citations": [
    {
      "citationId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000011",
      "claimNo": 1,
      "chunkId": "88888888-8888-4888-8888-000000000011",
      "clauseVersionId": "66666666-6666-4666-8666-000000000011",
      "clauseId": "77777777-7777-4777-8777-000000000011",
      "clauseKey": "ART-2",
      "versionId": "55555555-5555-4555-8555-000000000011",
      "edition": "2026.1",
      "sourceId": "44444444-4444-4444-8444-000000000011",
      "sourceCode": "FIRE-GENERAL-PLAN",
      "sourceTitle": "教学楼通用消防应急预案",
      "publisher": "校园消防安全委员会",
      "locator": "第2章 现场断电与疏散 > 第2条 立即切断电源要求",
      "clauseTitle": "第2条 立即切断电源要求",
      "quotedRange": "0..48",
      "startOffset": 0,
      "endOffset": 48,
      "quotedText": "教学楼发现疑似火情或明显焦糊味时，现场人员应立即切断楼宇总电源并启动疏散广播，防止电气火情扩大。",
      "score": 0.8842,
      "conflictSide": "SIDE_A"
    },
    {
      "citationId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000012",
      "claimNo": 2,
      "chunkId": "88888888-8888-4888-8888-000000000012",
      "clauseVersionId": "66666666-6666-4666-8666-000000000012",
      "clauseId": "77777777-7777-4777-8777-000000000012",
      "clauseKey": "ART-1",
      "versionId": "55555555-5555-4555-8555-000000000012",
      "edition": "2026.1",
      "sourceId": "44444444-4444-4444-8444-000000000012",
      "sourceCode": "FIRE-LAB-SUPPLEMENT",
      "sourceTitle": "东校区教学实验楼消防补充规定",
      "publisher": "实验室与设备管理处",
      "locator": "第1章 疑似火情断电边界 > 第1条 禁止未核实擅自拉闸",
      "clauseTitle": "第1条 禁止未核实擅自拉闸",
      "quotedRange": "0..56",
      "startOffset": 0,
      "endOffset": 56,
      "quotedText": "教学实验楼在尚未确认明火前禁止擅自切断楼宇总电源，须先派微型消防站与设备管理员核实具体回路后再按需分级断电。",
      "score": 0.8715,
      "conflictSide": "SIDE_B"
    }
  ],
  "missingFacts": [],
  "conflictSummary": "两份现行有效制度在“疑似火情未确认明火前是否立即切断楼宇总电源”上存在直接冲突（《教学楼通用消防应急预案》v2026.1 与《东校区教学实验楼消防补充规定》v2026.1）。",
  "conflictGroups": [
    {
      "topic": "未确认明火前是否立即切断楼宇总电源",
      "sideALabel": "教学楼通用消防应急预案（v2026.1）",
      "sideBLabel": "东校区教学实验楼消防补充规定（v2026.1）",
      "clauseVersionIds": [
        "66666666-6666-4666-8666-000000000011",
        "66666666-6666-4666-8666-000000000012"
      ]
    }
  ],
  "resolutions": [],
  "modelName": "deterministic-grounded-qa-v1",
  "promptVersion": "qa-grounded-v1",
  "usage": {
    "promptTokens": 240,
    "completionTokens": 120
  },
  "errorCode": null,
  "errorMessage": null,
  "createdAt": "2026-12-05T08:17:00Z"
}
```

---

## 4. 管理员记录冲突条款人工采信：`POST /api/v1/knowledge/answers/{answerId}/resolutions`

- **权限**：仅 `DUTY_ADMIN`，且对 `{answerId}` 拥有可见权与对应校区管理授权。
- **行为**：
  - 校验回答存在、当前状态为 `CONFLICT`、`adoptedClauseVersionIds` 非空且全部属于该回答的已引用条款集合、`reason` 非空。
  - 追加写入 `qa_resolution` 与 `audit_fact`（`domain = KNOWLEDGE`、`kind = QA_CONFLICT_RESOLVED`），**完整保留原 `qa_answer` 与各方冲突引用**。
- **幂等性**：支持可选 `Idempotency-Key`。首次提交返回 `201 Created`，同键同内容重放返回 `200 OK`，同键异内容返回 `409 IDEMPOTENCY_CONFLICT`。

### 请求体（`application/json`）

```json
{
  "adoptedClauseVersionIds": ["66666666-6666-4666-8666-000000000012"],
  "reason": "现场仅闻到轻微焦糊味且该楼宇含精密实验仪器，采信《东校区教学实验楼消防补充规定》第1条，先核实回路后再按需分级断电。"
}
```

### 成功响应：`201 Created`

```json
{
  "resolutionId": "bbbbbbbb-bbbb-4bbb-8bbb-000000000001",
  "answerId": "99999999-9999-4999-8999-000000000003",
  "adminId": "22222222-2222-4222-8222-000000000002",
  "adminDisplayName": "李华",
  "adoptedClauseVersionIds": ["66666666-6666-4666-8666-000000000012"],
  "reason": "现场仅闻到轻微焦糊味且该楼宇含精密实验仪器，采信《东校区教学实验楼消防补充规定》第1条，先核实回路后再按需分级断电。",
  "decidedAt": "2026-12-05T08:20:00Z"
}
```

### 失败样例：`409 QA_RESOLUTION_NOT_APPLICABLE`

```json
{
  "code": "QA_RESOLUTION_NOT_APPLICABLE",
  "message": "仅状态为 CONFLICT 的问答记录支持登记冲突采信理由",
  "traceId": "9a1f2b3c-4d5e-6f70-8192-a3b4c5d6e7f8"
}
```
