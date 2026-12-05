# Contracts — 跨端接口契约（单一事实源）

> **原则**：写任何跨端业务代码前，必须先在本目录下新增或更新对应契约文档并冻结字段定义；后端实现与 `web/`、`mobile/` 调用方均以此为唯一事实源。

## 1. 通用约定

- **路径前缀**：`/api/v1/<domain>/<resource>`
- **时间格式**：统一使用 ISO-8601 UTC 字符串（如 `2026-11-30T03:00:00Z`），由客户端按本地时区展示。
- **鉴权头**：`Authorization: Bearer <token>`（同时兼容 Web 与小程序，不依赖浏览器 Cookie）。
- **错误响应格式**（遵循 RFC 9457 `ProblemDetail` 或统一 JSON 封装，待第 3 阶段黄金样例正式冻结）：
  ```json
  {
    "code": "VALIDATION_ERROR",
    "message": "参数校验失败",
    "traceId": "..."
  }
  ```

## 2. SSE / 分块流式协议与 uni-app 平台兼容规则

由于浏览器（Web / H5）与微信小程序对流式响应的支持存在差异，所有 AI 流式接口必须遵守以下约定：

1. **HTTP 方法与传输格式**
   - 统一使用 `POST` + `Accept: text/event-stream`，响应头为 `Content-Type: text/event-stream; charset=utf-8`、`Cache-Control: no-cache`。
   - 禁止依赖仅支持 `GET` 且无法自定义 `Authorization` 请求头的原生 `EventSource`。
2. **事件帧格式（跨端统一解析）**
   - 每条事件以 `\n\n` 分隔，统一使用 `event:` + `data:`（单行 JSON）：
     ```text
     event: delta
     data: {"content":"文本片段"}

     event: done
     data: {"usage":{"promptTokens":10,"completionTokens":20}}

     event: error
     data: {"code":"LLM_TIMEOUT","message":"模型响应超时"}
     ```
3. **客户端解析要求**
   - **`web/`（浏览器）**：使用 `fetch` + `ReadableStream` 读取字节流，经共享的 SSE 帧解析器按 `\n\n` 切分（必须处理跨 chunk 拆包与 UTF-8 多字节截断）。
   - **`mobile/`（uni-app 小程序 / H5）**：
     - H5 端复用 `fetch` 流式读取；
     - 微信小程序端使用 `uni.request({ enableChunked: true })` 配合 `requestTask.onChunkReceived` 接收 `ArrayBuffer`，解码为 UTF-8 字符串后送入同一套纯 TS 帧解析器。
     - 若某平台不支持 `enableChunked`，契约需同时定义降级策略（非流式兜底或轮询）。

## 3. 已冻结契约清单

| 契约文档 | 状态 | 涉及端 | 说明 |
| :--- | :--- | :--- | :--- |
| [health.md](./health.md) | 已冻结 | `backend/`、`web/`、`mobile/` | 黄金样例健康检查接口 `GET /api/v1/health` |
| [auth.md](./auth.md) | 已冻结 | `backend/`、`web/`、`mobile/` | 模拟账号登录、可撤销 Bearer 会话、本人资料与校区范围接口（S01） |
| [notices.md](./notices.md) | 已冻结 | `backend/`、`web/`、`mobile/` | 人工草案修订、确认凭据回执、定向通知发布与个人消息中心已读/收悉接口（S02） |
| [knowledge.md](./knowledge.md) | 已冻结 | `backend/`、`web/`、`mobile/` | 受控文件上传下载、公开知识来源与版本审核、pgvector 索引重试、范围过滤检索与条款定位接口（S03） |
| [reports-incidents.md](./reports-incidents.md) | 已冻结 | `backend/`、`web/`、`mobile/` | 现场上报与补充、本人进度摘要、管理员审核归并、事件详情、主预警核定与人工确认风险定级/调级接口（S04） |
| [qa.md](./qa.md) | 已冻结 | `backend/`、`web/`、`mobile/` | 带逐项原文引用的问答（SSE/JSON 双模式与断流恢复）、缺事实追问、证据不足、有效条款冲突并列展示与管理员人工采信接口（S05） |
| [assistant-tasks.md](./assistant-tasks.md) | 已冻结 | `backend/`、`web/`、`mobile/` | 智能体只读编排运行（SSE/JSON 双模式）、草案队列与驳回、关键条款失效守卫、校区处置人员目录、人工确认整批派发与任务查询接口（S06） |
| [feedback-closure.md](./feedback-closure.md) | 已冻结 | `backend/`、`web/`、`mobile/` | 任务进度/结果反馈、管理员验收/退回、普通撤销与必办撤销并豁免、改派/接替派发扩展、正常/零任务人工结案与事件时间线接口（S07） |
| [corrections.md](./corrections.md) | 已冻结 | `backend/`、`web/`、`mobile/` | 原名单通知更正/撤回、上报跨案归属纠正与历史追溯（S08） |

## 4. 待冻结的业务契约

六个业务域共有 61 个候选 Method 与路径组合，每项都标明调用端、流式模式和首次交付切片。各片在实现前冻结相应的字段、权限、错误和样例。[跨端接口清单](./phase-2-inventory.md) · [阶段 3 切片与 Issues](../design/phase-3-slices.md)
