# Architecture — CampusWatch 架构与边界约定

## 1. 技术栈版本（以实际构建文件为准）

| 模块 | 核心技术与版本 | 构建与包管理 |
| :--- | :--- | :--- |
| `backend/` | Java 21、Spring Boot `4.1.3`、Spring AI `2.0.3`（OpenAI / PGvector）、MyBatis-Plus `3.5.18.1`（Spring Boot 4 Starter）、Flyway、PostgreSQL Driver、Validation | Maven Wrapper (`mvnw`) |
| `web/` | Vue `3.5`、TypeScript `~6.0`、Pinia `4`、Vue Router `5`、Tailwind CSS `4`、`shadcn-vue`（`reka-ui` + `@lucide/vue`）、Axios、Vite `8`、Vitest `4`、Oxlint + ESLint `10` + Prettier | `pnpm` |
| `mobile/` | uni-app `3.x`（`unibest 4.4.1` 脚手架：Vue `3.4` + Vite `5` + TypeScript `~5.8` + Pinia + UnoCSS + `wot-design-uni` + Vitest，支持 H5 与微信小程序编译） | `pnpm` |

> **ORM 选型**：后端已确定使用 **MyBatis-Plus**（`com.baomidou:mybatis-plus-spring-boot4-starter:3.5.18.1`），表结构变更统一由 Flyway 管理。

## 2. 三端职责边界

- **`backend/`（唯一业务事实源与 AI 编排层，轻量级多模块单体）**
  - 采用 Maven 多模块单体架构：
    - `campuswatch-dependencies`：统一 BOM，管理 Spring Boot `4.1.3`、Spring AI `2.0.3`、MyBatis-Plus `3.5.18.1` 及内部模块版本。
    - `campuswatch-framework`：技术底座（`campuswatch-common` 轻量通用包、`campuswatch-spring-boot-starter-web` Web/CORS 自动装配）。
    - `campuswatch-module-infra`：基础设施业务模块（当前承载 `health` 健康探测子系统）。
    - `campuswatch-server`：唯一可执行启动宿主（`BackendApplication`、`application.yaml`、Flyway 迁移脚本）。
  - 负责业务领域模型、数据持久化、数据库迁移（Flyway）、鉴权校验、权限控制与 Spring AI 编排（Prompt、RAG / PGvector、流式输出）。
  - 所有外部模型 API Key 与向量库连接仅存在于后端环境变量，绝不暴露给前端。
- **`web/`（桌面/管理端与完整交互界面）**
  - 消费后端 REST / SSE 接口，不承载核心业务规则与敏感密钥。
  - 状态管理使用 Pinia，路由使用 Vue Router，UI 基于 Tailwind CSS v4 + `shadcn-vue` 与统一布局壳 `AppLayout.vue`，HTTP 请求统一经 `src/api/http.ts`（Axios）发出，接口类型与请求层与 `docs/contracts/` 保持一致。
- **`mobile/`（移动端 / 小程序客户端）**
  - 面向校园移动场景（H5 / 微信小程序等），通过 `docs/contracts/` 约定的跨端兼容协议与后端通信。
  - 将可复用的领域计算、格式化、协议解析抽离为无平台依赖的纯 TypeScript 模块；平台差异（网络请求、流式分块接收、本地存储）封装在独立适配层中。

## 3. 接口与鉴权约定

- **API 前缀**：统一使用 `/api/v1/...`。
- **响应结构**：统一错误码与错误信息结构（详见 `docs/contracts/README.md`）。
- **鉴权方案**采用阶段 2 已确认的可撤销不透明 Bearer 会话。Web 与小程序均传 `Authorization: Bearer <token>`，后端保存令牌摘要，并按当前账号状态、校区授权及资源关系校验权限。

## 4. 环境与配置约定

- **本地开发环境变量**：
  - 后端通过环境变量或被 `.gitignore` 忽略的 `application-local.yaml` 注入敏感配置（如 `SPRING_DATASOURCE_URL`、`OPENAI_API_KEY`、`OPENAI_BASE_URL`）。
  - 前端通过 `.env.local`（被 `.gitignore` 忽略）覆盖本地 API 基址，提交仓库的仅限 `.env.example`。
- **数据库迁移**：所有表结构与 `pgvector` 扩展初始化均通过 `backend/campuswatch-server/src/main/resources/db/migration/V*.sql`（Flyway）管理，禁止手工改库不留迁移脚本。

## 5. 业务设计与工程规划

阶段 2 设计记录了六域边界、核心表、状态校验与已确认的工程取舍。阶段 3 规格将这些约束落到用户故事、双场景验收和第 4–13 周的切片计划。当前运行能力另见子系统登记。[六域设计](./design/phase-2.md) · [阶段 3 规格](./design/phase-3-spec.md) · [切片与 GitHub Issues](./design/phase-3-slices.md) · [子系统登记](./subsystems/README.md)
