# Subsystems — 当前运行子系统登记表

> **规则**：本目录**只记录当前仓库中真实存在并运行的子系统**（职责、代码路径、当前状态、入口链接）。禁止提前登记尚未实现的规划模块。

## 当前子系统清单

| 子系统 | 职责 | 路径 | 状态 | 入口 / 源码链接 |
| :--- | :--- | :--- | :--- | :--- |
| Health Check（黄金样例） | 贯通三端的 `GET /api/v1/health` 连通性与数据库探测接口及双端状态卡片 | `backend/campuswatch-module-infra/`、`web/`、`mobile/` | 运行中 | [HealthController.java](../../backend/campuswatch-module-infra/src/main/java/com/campuswatch/module/infra/controller/health/HealthController.java) · [health.ts](../../web/src/api/health.ts) · [health.ts](../../mobile/src/api/health.ts) |
| Local Infra & Flyway | 本地 PostgreSQL 16 + pgvector Docker Compose 与基础扩展迁移 | `docker-compose.yml`、`backend/campuswatch-server/` | 运行中 | [docker-compose.yml](../../docker-compose.yml) · [V1__init_extensions.sql](../../backend/campuswatch-server/src/main/resources/db/migration/V1__init_extensions.sql) |
| Backend Modular Monolith | Spring Boot 4 + Spring AI 2 + MyBatis-Plus 轻量级多模块后端骨架（BOM / Framework / Infra / Server） | `backend/` | 运行中 | [pom.xml](../../backend/pom.xml) · [WebCorsConfig.java](../../backend/campuswatch-framework/campuswatch-spring-boot-starter-web/src/main/java/com/campuswatch/framework/web/config/WebCorsConfig.java) · [BackendApplication.java](../../backend/campuswatch-server/src/main/java/com/campuswatch/server/BackendApplication.java) |
| Web Scaffold | Vue 3 + TypeScript + Pinia + Vue Router + Tailwind CSS v4 + shadcn-vue + Axios 前端应用壳与统一请求层 | `web/` | 运行中 | [main.ts](../../web/src/main.ts) · [AppLayout.vue](../../web/src/layouts/AppLayout.vue) · [http.ts](../../web/src/api/http.ts) · [package.json](../../web/package.json) |
| Mobile Scaffold | uni-app（`unibest` + Vue 3 + Vite + TypeScript + Pinia + UnoCSS + `wot-design-uni`）移动端应用 | `mobile/` | 运行中 | [main.ts](../../mobile/src/main.ts) · [package.json](../../mobile/package.json) |
| Quality Gates & Test Infra | CI pgvector 集成测试底座、ArchUnit 分层守护、三端纯 TS SSE 解析器及属性测试、文件安全校验与并发/耗时测试助手 | `.github/workflows/ci.yml`、`backend/`、`web/`、`mobile/` | 运行中 | [quality-gates.md](./quality-gates.md) · [ArchitectureRules.java](../../backend/campuswatch-server/src/test/java/com/campuswatch/server/architecture/ArchitectureRules.java) · [FileSecurityValidator.java](../../backend/campuswatch-framework/campuswatch-common/src/main/java/com/campuswatch/framework/common/file/FileSecurityValidator.java) · [sse-parser.ts](../../mobile/src/api/sse-parser.ts) |
| Identity & Campus Scope (S01) | 三角色模拟账号登录、可撤销不透明 Bearer 会话（SHA-256 摘要）、实时权限校验、双/单校区管理范围与移动端分角色入口 | `backend/campuswatch-framework/`、`backend/campuswatch-module-infra/`、`backend/campuswatch-server/`、`web/`、`mobile/` | 运行中 | [auth.md](../contracts/auth.md) · [V2__init_identity_and_campus.sql](../../backend/campuswatch-server/src/main/resources/db/migration/V2__init_identity_and_campus.sql) · [AuthController.java](../../backend/campuswatch-module-infra/src/main/java/com/campuswatch/module/identity/controller/AuthController.java) · [CampusController.java](../../backend/campuswatch-module-infra/src/main/java/com/campuswatch/module/identity/controller/CampusController.java) · [auth.ts](../../web/src/stores/auth.ts) · [auth-model.ts](../../mobile/src/api/auth-model.ts) |

## 新增子系统时

每落地一个真实运行的业务子系统（如认证、校园上报、AI 问答 RAG 等），在此表补充一行，并在同目录下按需新增 `<subsystem>.md` 说明其模块边界、关键表结构、配置项与测试方式。
