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
