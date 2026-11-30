# Subsystems — 当前运行子系统登记表

> **规则**：本目录**只记录当前仓库中真实存在并运行的子系统**（职责、代码路径、当前状态、入口链接）。禁止提前登记尚未实现的规划模块。

## 当前子系统清单

| 子系统 | 职责 | 路径 | 状态 | 入口 / 源码链接 |
| :--- | :--- | :--- | :--- | :--- |
| Backend Scaffold | Spring Boot 4 + Spring AI 2 后端空白脚手架 | `backend/` | 运行中（脚手架阶段） | [BackendApplication.java](../../backend/src/main/java/com/campuswatch/BackendApplication.java) · [pom.xml](../../backend/pom.xml) |
| Web Scaffold | Vue 3 + TypeScript + Pinia + Vue Router 空白脚手架 | `web/` | 运行中（脚手架阶段） | [main.ts](../../web/src/main.ts) · [package.json](../../web/package.json) |
| Mobile Scaffold | uni-app（Vue 3 + Vite + TypeScript CLI）空白脚手架 | `mobile/` | 运行中（脚手架阶段） | [main.ts](../../mobile/src/main.ts) · [package.json](../../mobile/package.json) |

## 新增子系统时

每落地一个真实运行的业务子系统（如认证、校园上报、AI 问答 RAG 等），在此表补充一行，并在同目录下按需新增 `<subsystem>.md` 说明其模块边界、关键表结构、配置项与测试方式。
