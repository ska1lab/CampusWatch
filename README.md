# CampusWatch

CampusWatch 是一个全栈 Monorepo 项目，包含后端服务（Spring Boot 4 + Spring AI）、Web 端（Vue 3 + TypeScript）和移动端（uni-app Vue 3 + Vite + TypeScript）。

## 仓库结构

```text
CampusWatch/
├── backend/              # Spring Boot 4.1.3 + Java 21 + Spring AI 2.0.3 (Maven)
├── web/                  # Vue 3 + TypeScript + Pinia + Vue Router + Tailwind v4 + shadcn-vue + Axios (pnpm)
├── mobile/               # uni-app (unibest + Vue 3 + Vite + TS + wot-design-uni, pnpm)
├── docs/
│   ├── architecture.md   # 技术栈、三端边界、鉴权与环境约定
│   ├── code-standards.md # Java/Spring AI、Vue、uni-app 编码规范
│   ├── contracts/        # 跨端接口契约（单一事实源）
│   └── subsystems/       # 当前真实运行的子系统登记表
├── CLAUDE.md             # AI 协作统一入口（指向 AGENTS.md 与 LESSONS.md）
├── AGENTS.md             # 项目概览、开工顺序、常用命令与红线规则
└── LESSONS.md            # 返工错题本（<= 200 行）
```

## 环境要求

- **JDK**：21+
- **Node.js**：`^22.18.0 || >=24.12.0`
- **pnpm**：`10+`（当前开发环境 `12.x`）
- **PostgreSQL + pgvector**：通过根目录 [docker-compose.yml](./docker-compose.yml) 一键启动（环境变量示例见 [.env.example](./.env.example)）

## 快速开始

### 0. 启动本地数据库（PostgreSQL + pgvector）
```bash
cp .env.example .env            # 按需修改本地环境变量（.env 已被 .gitignore 忽略）
docker compose up -d
```

### 1. Backend (`backend/`)
```bash
cd backend
./mvnw spring-boot:run                         # 启动后端服务（Windows PowerShell 使用 .\mvnw.cmd）
./mvnw -B test -DexcludedGroups=llm-eval       # 运行确定性单元测试（不依赖外部 API）
```

### 2. Web (`web/`)
```bash
cd web
pnpm install
pnpm dev                        # 启动本地开发服务器
pnpm type-check                 # TypeScript 类型检查
pnpm lint                       # Oxlint + ESLint 检查与自动修复
pnpm test:unit -- --run         # 运行 Vitest 单测（CI 模式）
pnpm build                      # 类型检查 + 生产构建
```

### 3. Mobile (`mobile/`)
```bash
cd mobile
pnpm install
pnpm dev:h5                     # 启动 H5 预览
pnpm dev:mp-weixin              # 编译微信小程序开发包
pnpm type-check                 # TypeScript 类型检查
pnpm test:run                   # 运行 Vitest 单元测试
pnpm build:h5                   # 构建 H5 生产包
pnpm build:mp-weixin            # 构建微信小程序生产包
```

## 协作与文档导航

- 开工前必读：[AGENTS.md](./AGENTS.md) 与 [LESSONS.md](./LESSONS.md)
- 架构与边界：[docs/architecture.md](./docs/architecture.md)
- 代码规范：[docs/code-standards.md](./docs/code-standards.md)
- 接口契约：[docs/contracts/README.md](./docs/contracts/README.md)
- 子系统现状：[docs/subsystems/README.md](./docs/subsystems/README.md)
