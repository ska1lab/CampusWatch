# 阶段 2 · 待冻结跨端接口清单

状态为**设计已评审、分域契约待冻结**。下表每行是一个 Method 和一条完整路径。端列中的 `W` 为 Web 管理端，`M` 为 uni-app（H5、微信小程序）。所有行的服务端均为 `backend/`。“双模式”表示同一 POST 支持 SSE 与非流式 JSON。现有 `GET /api/v1/health` 继续以[已冻结契约](health.md)为准。

“首交切片”标明负责首次交付本接口的 GitHub Issue。同一路径后续可扩展行为，例如 S02 交付首次投递，S08 增加更正和撤回。[阶段 3 切片与 Issue 对照](../design/phase-3-slices.md)

## 公共约定

- 已登录请求携带 `Authorization: Bearer <token>`，服务端解析身份及权限。列表须分页、限定授权范围，并为同一排序值设置稳定的次序。所有业务时间在线上按 ISO-8601 UTC 表示，看板接收校区和当地日期区间。
- 创建、归属更正、任务反馈、AI 运行和关键业务写请求携带 `Idempotency-Key`。同一操作者、操作和键绑定内容摘要，同内容可重放结果，异内容返回 409。对既有对象的决策提交 `expectedVersion`。已读及收悉确认用 PUT 和自然唯一键。
- 调用四类高风险动作时传 `confirmationId`。版本、对象、动作、所选项和正文由后端与已审快照比对。更正/撤回复用通知发布入口，调级复用定级入口，改派及撤销并接替复用派发入口。人工拟稿也通过相同入口。
- 任务撤销也须传 `confirmationId`。可选任务使用 `CANCEL_TASK`。必办要求经核实已无需履行时，管理员明确选择 `CANCEL_AND_WAIVE` 并填写豁免理由，一次确认、一次执行同时撤销任务并豁免其要求。仍须履行时走 `DISPATCH_TASKS` 的 `REPLACE` 项。三种动作均使用 `action_confirmation`，凭据只对所审动作、对象及版本有效。
- 错误信封沿用[公共契约](README.md)的 `code, message, traceId` 方向，分域冻结时确定字段及可见的失败项。401 表示会话失效，403 表示操作未获授权，对不可见的对象返回 404。422 用于输入问题，409 用于状态、版本、幂等键或确认冲突。业务上的“条款冲突”是有效的问答结果。
- 双模式统一以 `POST` 和 `Accept: text/event-stream` 开流，响应 `Content-Type: text/event-stream; charset=utf-8`、`Cache-Control: no-cache`。沿用 `event: delta/done/error` 和单行 JSON 的 `data:`，两次换行分帧，正常或异常只发一个终帧。`delta` 是预览，完整引用、状态和可审核正文从最终资源读取。建议响应首次就提供可恢复的结果/运行标识（响应头 `Location`，跨域时须暴露该头）。`done` 可携带相同标识及 usage，具体字段随分域契约冻结。
- Web/H5 使用带 Bearer 的 fetch 和 ReadableStream，微信小程序使用 `uni.request({ enableChunked: true })` 与 `onChunkReceived`。纯 TS 解析器保留未完成 UTF-8 字符和帧尾，适配器在结束时 flush。平台不支持分块时改用同一路径及 `Accept: application/json`，可返回最终结果或 `202 + Location` 后轮询下表中的 GET。断流先查已有资源，同键重试不重复创建运行或草案。草案确认与业务执行使用普通请求。

## 账号认证、校区与附件

| Method | 路径 | 涉及端 | 流式 | 用途及权限 | 首交切片 |
| --- | --- | --- | --- | --- | --- |
| POST | `/api/v1/auth/sessions` | W、M | 否 | 模拟账号登录，返回 Bearer 会话及到期时间。 | S01 |
| DELETE | `/api/v1/auth/sessions/current` | W、M | 否 | 注销当前会话，可重复调用。 | S01 |
| GET | `/api/v1/auth/me` | W、M | 否 | 本人角色、所属校区、授权校区及可用入口。 | S01 |
| GET | `/api/v1/campuses` | W、M | 否 | 上报可选择事件发生地，管理筛选只返回有管理权的校区。 | S01 |
| GET | `/api/v1/campuses/{campusId}/responders` | W | 否 | 管理员选择该校区有资格的负责人，派发时再次核对。 | S06 |
| POST | `/api/v1/files` | W、M | 否 | 按用途暂存公开资料或模拟附件，校验类型、大小和内容后才可关联。 | S03 |
| GET | `/api/v1/files/{fileId}` | W、M | 否 | 按上报、本人任务、核实材料或公开文件关系授权下载。 | S03 |

## 预警、通知与个人消息中心

| Method | 路径 | 涉及端 | 流式 | 用途及权限 | 首交切片 |
| --- | --- | --- | --- | --- | --- |
| GET | `/api/v1/notices` | W | 否 | 授权校区的预警/普通通知及更正、撤回标记。 | S02 |
| POST | `/api/v1/notices/{noticeId}/deliveries` | W | 否 | 管理员确认初始发布、更正或撤回。初次使用拟稿时预留的通知 ID。 | S02 |
| GET | `/api/v1/notices/{noticeId}/deliveries` | W | 否 | 按版本查询正文、原名单规模及阅读/确认汇总。 | S02 |
| GET | `/api/v1/notices/{noticeId}/deliveries/{deliveryId}/recipients` | W | 否 | 核对该投递的发布名单和每人回执，校验通知与投递归属。 | S02 |
| GET | `/api/v1/inbox` | W、M | 否 | 本人收到的每次投递。 | S02 |
| GET | `/api/v1/inbox/{deliveryId}` | W、M | 否 | 本人有权查看的正文、版本、更正/撤回说明和确认要求。 | S02 |
| PUT | `/api/v1/inbox/{deliveryId}/read` | W、M | 否 | 详情成功显示后记录已读。 | S02 |
| PUT | `/api/v1/inbox/{deliveryId}/acknowledgement` | W、M | 否 | 收件人主动确认当前要求确认的投递，保留首次时间。 | S02 |

## 上报、事件与协同任务

| Method | 路径 | 涉及端 | 流式 | 用途及权限 | 首交切片 |
| --- | --- | --- | --- | --- | --- |
| POST | `/api/v1/reports` | M | 否 | 师生提交发生校区、可定位地点和描述，可携带本人收到的来源投递及附件。 | S04 |
| GET | `/api/v1/reports` | W、M | 否 | 管理员按发生校区查看审核队列，师生只查本人。 | S04 |
| GET | `/api/v1/reports/{reportId}` | W、M | 否 | 本人或发生地授权管理员查看原报及补充。 | S04 |
| POST | `/api/v1/reports/{reportId}/supplements` | M | 否 | 本人回应追问或补交照片，保留原报与提交时间。 | S04 |
| GET | `/api/v1/reports/{reportId}/progress` | M | 否 | 本人当前所关联事件的进度摘要。 | S04 |
| POST | `/api/v1/reports/{reportId}/reviews` | W | 否 | 要求补充、不予受理、新建事件受理、归入已有未结事件四选一。 | S04 |
| POST | `/api/v1/reports/{reportId}/link-corrections` | W | 否 | 说明理由，更正到新建或已有未结事件，核对两侧管理权。 | S08 |
| GET | `/api/v1/reports/{reportId}/link-history` | W | 否 | S08 增补：具备全部历史关联校区授权的管理员回查归属历史。 | S08 |
| GET | `/api/v1/incidents` | W | 否 | 授权校区内的受理事件列表。 | S04 |
| GET | `/api/v1/incidents/{incidentId}` | W | 否 | 管理员查事件详情、状态、等级、任务要求和版本。 | S04 |
| PUT | `/api/v1/incidents/{incidentId}/primary-warning` | W | 否 | 核实、变更或清除唯一主预警，保留原上报来源。 | S04 |
| POST | `/api/v1/incidents/{incidentId}/risk-decisions` | W | 否 | 经人工确认定级或调级，记录事实、条款和理由。 | S04 |
| POST | `/api/v1/incidents/{incidentId}/dispatches` | W | 否 | 经人工确认整批派发。每项标明新派、同任务改派或同事项撤销并接替。 | S06 |
| POST | `/api/v1/incidents/{incidentId}/closures` | W | 否 | 经人工确认正常结案或零任务结案，校验证据及任务条件。 | S07 |
| POST | `/api/v1/incidents/{incidentId}/errata` | W | 否 | 在已结案记录追加文字勘误。 | S09 |
| POST | `/api/v1/incidents/{incidentId}/related-incidents` | W | 否 | 对已结前案另建续办或同地点再发事件。若有新的待审上报，在同一受理事务中关联并记录首报时间。 | S09 |
| GET | `/api/v1/tasks` | W、M | 否 | 管理员按案查看，处置人员只列本人任务。 | S06 |
| GET | `/api/v1/tasks/{taskId}` | W、M | 否 | 本任务、必要事件摘要、相关反馈及验收情况。 | S06 |
| POST | `/api/v1/tasks/{taskId}/feedback` | M | 否 | 当前负责人提交进度或最终结果，最终结果进入待验收。 | S07 |
| POST | `/api/v1/tasks/{taskId}/reviews` | W | 否 | 管理员针对当前待审反馈通过验收或说明退回原因。 | S07 |
| POST | `/api/v1/tasks/{taskId}/cancellations` | W | 否 | 提交 `CANCEL_TASK` 或 `CANCEL_AND_WAIVE` 的确认。校验关联事项、理由及事件/任务版本。普通撤销不能解除必办要求。 | S07 |

## RAG 知识库与可追溯问答

| Method | 路径 | 涉及端 | 流式 | 用途及权限 | 首交切片 |
| --- | --- | --- | --- | --- | --- |
| GET | `/api/v1/knowledge/sources` | W、M | 否 | 管理员检索有权维护的资料，移动端只看适用、公开的资料目录。 | S03 |
| POST | `/api/v1/knowledge/sources` | W | 否 | 管理员登记公开来源、标题和发布单位。 | S03 |
| POST | `/api/v1/knowledge/sources/{sourceId}/versions` | W | 否 | 提交文件、版本和适用范围，受理解析及索引任务。 | S03 |
| GET | `/api/v1/knowledge/versions/{versionId}` | W | 否 | 查看解析、索引和审核结果、失败步骤以及变更范围。 | S03 |
| POST | `/api/v1/knowledge/versions/{versionId}/reviews` | W | 否 | 审核启用、撤回、标明效期和实质变动条款，记录理由。 | S03 |
| POST | `/api/v1/knowledge/versions/{versionId}/index-attempts` | W | 否 | 对失败的现有版本重试入库，稳定分块标识避免重复索引。 | S03 |
| POST | `/api/v1/knowledge/search` | W、M | 否 | 在授权及适用范围内检索片段与定位。 | S03 |
| GET | `/api/v1/knowledge/clauses/{clauseVersionId}` | W、M | 否 | 查看获准访问的特定版本原文、上下文与出处。 | S03 |
| POST | `/api/v1/knowledge/answers` | W、M | 双模式 | 提问或补充现场信息，可携带授权上下文，返回可定位陈述及依据状态。 | S05 |
| GET | `/api/v1/knowledge/answers/{answerId}` | W、M | 否 | 查询本人或有权事件上下文的回答、证据、冲突和运行结果。 | S05 |
| POST | `/api/v1/knowledge/answers/{answerId}/resolutions` | W | 否 | 管理员记录冲突条款的采信理由，保留原回答。 | S05 |

## Agent 草案、人工确认与回执

| Method | 路径 | 涉及端 | 流式 | 用途及权限 | 首交切片 |
| --- | --- | --- | --- | --- | --- |
| POST | `/api/v1/assistant/runs` | W、M | 双模式 | 管理员整理信息、拟通知或任务，师生端仅对本人上报进行补充追问。补充回答或重新尝试可关联前次运行。 | S06 |
| GET | `/api/v1/assistant/runs/{runId}` | W、M | 否 | 有权发起人查看步骤状态、可见结果、失败处和草案引用。 | S06 |
| GET | `/api/v1/action-drafts` | W | 否 | 管理员查看有权办理的草案队列。 | S06 |
| POST | `/api/v1/action-drafts` | W | 否 | 手工拟稿或采用运行产物，建立独立动作草案。 | S02 |
| GET | `/api/v1/action-drafts/{draftId}` | W | 否 | 获取修订、最终对象、候选人/名单、关键依据与失效提示。 | S02 |
| POST | `/api/v1/action-drafts/{draftId}/revisions` | W | 否 | 保存人工编辑或核对后的新版本，不覆盖旧稿。 | S02 |
| POST | `/api/v1/action-drafts/{draftId}/dismissals` | W | 否 | 管理员驳回并留痕。 | S06 |
| POST | `/api/v1/action-drafts/{draftId}/confirmations` | W | 否 | 人工确认具体版本、对象与所选内容，返回凭据。此时还未发布、派发、定级或结案。 | S02 |
| GET | `/api/v1/confirmations/{confirmationId}` | W | 否 | 查看已审快照、待执行/失效原因或已有业务回执，便于响应丢失后核实结果。 | S02 |

## 过程跟踪、复盘与管理看板

| Method | 路径 | 涉及端 | 流式 | 用途及权限 | 首交切片 |
| --- | --- | --- | --- | --- | --- |
| GET | `/api/v1/incidents/{incidentId}/timeline` | W | 否 | 按授权校区查看完整事件时间线，师生摘要及处置人视图分别走上报、任务入口。 | S07 |
| GET | `/api/v1/audit/operations` | W | 否 | 查看授权范围内的关键操作、尝试与关联证据，支持按确认或 traceId 回查。 | S09 |
| POST | `/api/v1/incidents/{incidentId}/recap` | W | 否 | 对已结案事件生成或重试该案唯一的内部复盘稿，重复请求返回已有结果。 | S09 |
| GET | `/api/v1/incidents/{incidentId}/recap` | W | 否 | 查询内部草稿、修订及可回查的来源。 | S09 |
| POST | `/api/v1/incidents/{incidentId}/recap/revisions` | W | 否 | 保存管理员修订，结案时间和事实范围以原记录为准。 | S09 |
| GET | `/api/v1/statistics/overview` | W | 否 | 授权校区的期间新增、期末分布、任务进度、回执和时长，各项返回单位、统计区间与分母。 | S10 |

各域开工前应在 `docs/contracts/` 中依据此表冻结请求和响应字段、权限、错误码、成功/失败样例及幂等行为。双模式接口还须冻结终帧、恢复标识和无分块环境下的响应。
