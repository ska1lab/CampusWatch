# AGENTS.md — CampusWatch 协作指南

本文件是人机协作的最高执行手册（`CLAUDE.md` 指向本文件与 `LESSONS.md`）。

## 1. 项目概览

- **仓库类型**：Monorepo 全栈项目（`backend/`、`web/`、`mobile/`）
- **Backend**：Spring Boot `4.1.3` + Java `21` + Maven Wrapper（`mvnw`）+ Spring AI `2.0.3`（OpenAI、PGvector）+ MyBatis-Plus `3.5.18.1` + Flyway + PostgreSQL，主包名 `com.campuswatch`。
- **Web**：Vue `3.5` + TypeScript + Pinia + Vue Router + Vite + Vitest + Oxlint/ESLint + Prettier，包管理器 `pnpm`。
- **Mobile**：uni-app（Vue 3 + Vite + TypeScript CLI 模板），包管理器 `pnpm`。

## 2. 开工顺序（强制）

每次接手新需求或修改代码前，按以下顺序执行：
1. **读规则与错题**：先读本文件与 `LESSONS.md`，避免重复踩坑。
2. **查架构与子系统**：读 `docs/architecture.md` 和 `docs/subsystems/README.md`，只信任源码和已登记的真实子系统。
3. **冻结接口契约**：凡涉及前后端或三端交互的功能，**先在 `docs/contracts/` 写清并冻结接口契约**，再写业务代码。
4. **小步实现与验证**：按三端命令运行本地检查；涉及 UI 或跨端交互时，核对实际运行结果。
5. **更新文档与复盘**：有新子系统或契约变更同步更新 `docs/`；发生返工时向 `LESSONS.md` 追加一条 3 行错题。

## 3. 三端常用命令

### Backend (`backend/`)
- 启动：`./mvnw spring-boot:run`（Windows PowerShell：`.\mvnw.cmd spring-boot:run`，根 POM 默认跳过非 server 模块，亦可显式指定 `./mvnw -pl campuswatch-server -am spring-boot:run`）
- 编译检查：`./mvnw -B test-compile`
- 确定性单测（离线）：`./mvnw -B test -DexcludedGroups=llm-eval,integration`
- 数据库集成测试（需 PostgreSQL + pgvector）：`./mvnw -B test -Dgroups=integration`
- 真实模型评测（按需本地运行，不进 CI）：`./mvnw -B test -Dgroups=llm-eval`

### Web (`web/`)
- 安装依赖：`pnpm install`
- 本地开发：`pnpm dev`
- 类型检查：`pnpm type-check`
- 代码检查：`pnpm lint`（只读检查：`pnpm oxlint . && pnpm eslint .`）
- 格式化：`pnpm format`
- 单元测试（单次运行）：`pnpm test:unit -- --run`
- 生产构建：`pnpm build`

### Mobile (`mobile/`)
- 安装依赖：`pnpm install`
- H5 开发预览：`pnpm dev:h5`
- 微信小程序开发编译：`pnpm dev:mp-weixin`
- 类型检查：`pnpm type-check`
- H5 构建：`pnpm build:h5`
- 微信小程序构建：`pnpm build:mp-weixin`

## 4. Commit 与 PR 规范

- **Commit 格式**：`模块前缀: 具体可观测状态`
  - 示例：`docs: add README, AGENTS.md, LESSONS.md, and initial repo workflow`
  - 示例：`backend: add health check endpoint and mock webmvc test`
  - 示例：`web, mobile: wire golden-path status card to /api/v1/health`
- **PR 要求**：严格填写 `.github/pull_request_template.md`，写明受影响端、Before/After 行为变化、已运行检查与未运行检查；审查时逐条核对宣称行为与真实 diff。

## 5. 验证分层约定

- **Spring AI**：
  - 确定性 Mock 单测（Mock `ChatModel` / `VectorStore` 等）必须进入 CI；
  - 依赖真实大模型 API 的评测用例必须标注 `@Tag("llm-eval")`，默认排除在 CI 之外，按需本地运行。
- **uni-app (`mobile/`)**：
  - 核心业务逻辑与状态处理抽离为纯 TypeScript 模块（不直接耦合 `uni.*`），便于接入单元测试；
  - 合并前通过 `type-check` 与目标平台构建门禁（`build:h5` / `build:mp-weixin`），UI 与原生能力通过真机/开发者工具清单核验。

## 6. 红线规则（不可违反）

1. **严禁提交密钥与本地配置**：禁止将 API Key、数据库密码、`.env`、`application-local.*` 写入仓库或日志。
2. **禁止跳过契约直接联调**：跨端字段、状态码、流式协议变更必须先更新 `docs/contracts/`。
3. **禁止在 CI 中调用真实外部 LLM API**：所有真实模型调用测试必须使用 `@Tag("llm-eval")` 隔离。
4. **禁止破坏锁定文件一致性**：`web/` 与 `mobile/` 统一使用 `pnpm`，禁止混用 `npm`/`yarn` 生成 `package-lock.json` 或 `yarn.lock`。
5. **禁止虚报验证结果**：未实际运行的命令必须在 PR 中明确归入「未运行检查」，不得声称已通过。
6. **禁止在 `docs/subsystems/` 登记规划中功能**：只记录当前仓库中真实存在并运行的代码模块。
