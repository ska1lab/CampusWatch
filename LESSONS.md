# LESSONS.md — 返工错题本

> 规则：每条错题严格控制在 **3 行内**（现象 / 根因 / 预防），全文保持在 **200 行以内**。
> 定期审查：高频或可自动化的条目应尽快升级为 ESLint/Oxlint 规则、CI 门禁或合入 `docs/code-standards.md`，随后从本文件移除。

## 记录格式

```markdown
### YYYY-MM-DD | <模块>：<简短标题>
- 现象：<可观测报错或返工现象>
- 根因：<真正原因>
- 预防：<下次执行前必须检查或遵循的规则>
```

---

## 条目

### 2026-11-30 | backend：PgVectorStore 未配置 dimensions 导致启动卡死
- 现象：`spring-boot:run` 卡在 `Initializing PGVectorStore schema`，8080 端口未就绪。
- 根因：`spring.ai.vectorstore.pgvector.dimensions` 默认为 `-1`，启动时会实时调用 `EmbeddingModel`（外部 OpenAI API）探测维度。
- 预防：必须在 `application.yaml` 显式配置 `spring.ai.vectorstore.pgvector.dimensions`（如 `${PGVECTOR_DIMENSIONS:1536}`），避免启动阶段强依赖外网 LLM API。

### 2026-12-03 | mobile：pnpm 12 与 unibest 在 CI 下的构建与类型检查兼容
- 现象：`pnpm install` 报 `ERR_PNPM_IGNORED_BUILDS`，`uni build` 找不到 `fs-extra`，`vue-tsc` 在构建前因缺失 `uni-pages.d.ts` 及 `wot-design-uni` 源码类型报错。
- 根因：pnpm 12 不再从 `.npmrc` 读取 `shamefully-hoist` 等配置，且 `unibest` 默认 `tsconfig.json` 强引用了构建后才生成的 `.d.ts` 与第三方 `.vue` 源码。
- 预防：将 `shamefullyHoist`、`allowBuilds` 与 `overrides` 统一写入 `mobile/pnpm-workspace.yaml`，并由 `create-base-files.js` 在 `pretype-check` 阶段兜底生成基础类型声明。
