# Code Standards — 三端编码规范

本规范按端分段约束。高发问题在 `LESSONS.md` 中沉淀后，会逐步升级为自动 Lint 规则或并入本文件。

---

## 1. Backend（Java 21 / Spring Boot 4 / Spring AI 2）

### 工程与分层
- 主包名：`com.campuswatch`，建议按业务域分包（feature-first），避免把所有类堆进巨型 `service/` 或 `controller/`。
- Controller 仅负责参数校验（`@Valid`）、鉴权上下文读取、调用应用服务与返回 DTO；**禁止在 Controller 中直接操作数据库或拼接 Prompt**。
- DTO 与持久化模型分离，优先使用 Java `record` 定义请求/响应 DTO。

### 配置与数据库
- 强类型配置使用 `@ConfigurationProperties`（已启用 `spring-boot-configuration-processor`），避免在业务代码中散落 `@Value`。
- 禁止硬编码密钥、Token 或外部服务地址；所有敏感项必须通过环境变量注入。
- 所有 Schema 变更通过 Flyway 迁移脚本（`V<序号>__<描述>.sql`）管理，禁止修改已发布的旧迁移文件。

### Spring AI 与测试
- 将 Prompt 模板、模型参数与业务逻辑解耦，便于独立评测与替换模型。
- **确定性单元测试**：Mock `ChatModel` / `ChatClient` / `VectorStore` 等边界，验证提示词组装、输出解析、异常处理与流式协议封装，默认纳入 CI。
- **真实模型评测**：凡调用真实外部 LLM 的测试必须标注 `@Tag("llm-eval")`，禁止进入默认 CI。

---

## 2. Web（Vue 3 / TypeScript / Pinia / Vitest）

- 统一使用 `<script setup lang="ts">`，禁止在业务代码中随意使用 `any`（必要时使用 `unknown` + 类型收窄）。
- API 请求集中放在独立 `api/` 模块，请求与响应类型严格对齐 `docs/contracts/`。
- 跨组件共享状态使用 Pinia Setup Store；组件局部状态保留在组件内。
- 提交前确保通过：`pnpm type-check`、`pnpm lint`、`pnpm test:unit -- --run`、`pnpm build`。
- 格式化遵循项目 `.prettierrc.json`、`.oxlintrc.json` 与 `eslint.config.ts`，不做与任务无关的大范围格式化改动。

---

## 3. Mobile（uni-app Vue 3 / Vite / TypeScript）

- 统一使用 Vue 3 `<script setup lang="ts">` 与标准 TypeScript，包管理统一使用 `pnpm`。
- **逻辑与平台解耦**：数据转换、校验、流式分块解析等纯逻辑抽离至无 `uni.*` 依赖的 `.ts` 模块，便于独立单测与跨端复用。
- **平台兼容封装**：`uni.request`、流式分块接收（`enableChunked` / `onChunkReceived`）、本地存储与导航跳转统一通过适配层封装，禁止在页面组件中散落条件编译（`#ifdef`）逻辑。
- **流式协议兼容**：小程序端原生不支持浏览器 `EventSource`，所有流式 AI 接口必须遵守 `docs/contracts/README.md` 中的跨端分块协议约定。
- 提交前至少通过：`pnpm type-check` 与目标端构建（`pnpm build:h5` / `pnpm build:mp-weixin`）。
