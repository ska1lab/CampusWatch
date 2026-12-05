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

### 2026-12-05 | backend：MockMvc 测试输出包含模拟会话凭据
- 现象：设置 `printOnlyOnFailure = false` 后，成功请求与登录响应也被打印到测试报告。
- 根因：该选项关闭了仅在失败时打印的限制，而非关闭请求打印。
- 预防：涉及登录与 Bearer 会话的集成测试使用 `@AutoConfigureMockMvc(print = MockMvcPrint.NONE)`，并检查生成报告不包含凭据。

### 2026-12-05 | web：格式化后的模板内联多语句无法编译
- 现象：Prettier 格式化 `@click` 后移除了多语句之间的分号，Vue 构建报表达式语法错误。
- 根因：模板内联处理器依赖分号，而项目的无分号格式化配置会将其拆为多行。
- 预防：包含多步操作的模板事件使用具名处理函数，格式化后运行实际构建。

### 2026-12-05 | web：刷新事件页面后队列显示为空
- 现象：双校区管理员刷新事件页面后，已存在的上报和事件未加载。
- 根因：页面挂载时会话仍在异步恢复，原监听器仅关注校区变化，未监听管理员身份就绪。
- 预防：依赖异步恢复身份的页面同时监听授权状态与校区范围，并测试会话恢复后的加载行为。

### 2026-11-30 | backend：PgVectorStore 未配置 dimensions 导致启动卡死
- 现象：`spring-boot:run` 卡在 `Initializing PGVectorStore schema`，8080 端口未就绪。
- 根因：`spring.ai.vectorstore.pgvector.dimensions` 默认为 `-1`，启动时会实时调用 `EmbeddingModel`（外部 OpenAI API）探测维度。
- 预防：必须在 `application.yaml` 显式配置 `spring.ai.vectorstore.pgvector.dimensions`（如 `${PGVECTOR_DIMENSIONS:1536}`），避免启动阶段强依赖外网 LLM API。

### 2026-12-03 | mobile：pnpm 12 与 unibest 在 CI 下的构建与类型检查兼容
- 现象：`pnpm install` 报 `ERR_PNPM_IGNORED_BUILDS`，`uni build` 找不到 `fs-extra`，`vue-tsc` 在构建前因缺失 `uni-pages.d.ts` 及 `wot-design-uni` 源码类型报错。
- 根因：pnpm 12 不再从 `.npmrc` 读取 `shamefully-hoist` 等配置，且 `unibest` 默认 `tsconfig.json` 强引用了构建后才生成的 `.d.ts` 与第三方 `.vue` 源码。
- 预防：将 `shamefullyHoist`、`allowBuilds` 与 `overrides` 统一写入 `mobile/pnpm-workspace.yaml`，并由 `create-base-files.js` 在 `pretype-check` 阶段兜底生成基础类型声明。

### 2026-12-03 | 状态建模 · Windows 上 statechart 的报告生成

- 现象为外层命令报 `spawn /bin/sh ENOENT`，未交付 TLC 报告。
- 根因是启动器依赖 POSIX shell 回收子进程，原生 Windows 缺少该路径。
- 预防措施是在独立临时目录直接运行技能的 `worker.ts` 并核对 TLC 报告，命令见[阶段 2 模型复现说明](docs/design/lifecycle.md)。

### 2026-12-03 | 业务契约 · 资源命名与人工确认

- 现象是同一复盘稿的生成与读取使用了两种资源名，撤销任务也未明确其确认凭据能否豁免必办事项。
- 根因是逐行列出了接口和表，却没有把同一业务资源的全部动作与执行回执放在一起核对。
- 预防措施是按资源核对各 Method 的路径，再逐项对照受控动作、确认类型、写入对象与唯一回执。

### 2026-12-04 | backend：@WebMvcTest 导入自定义安全过滤器时的条件装配时序
- 现象：`@WebMvcTest` 中 `BearerSessionFilter` 未注册，导致 `@CurrentActor` 报 401 或无法解析参数。
- 根因：切面测试不自动加载自定义 `AutoConfiguration`，且 `@Import` 时 `@ConditionalOnBean` 先于 `@MockitoBean` 注册完成评估。
- 预防：在过滤器装配中使用 `ObjectProvider<SessionAuthenticator>` 延迟解析，并在控制器切面测试显式 `@Import(WebFrameworkAutoConfiguration.class)`。

### 2026-12-04 | mobile：wot-design-uni 根入口导入触发第三方源码 TS2322 报错
- 现象：`pnpm type-check` 报 `wot-design-uni/components/composables/useUpload.ts` 中 `ChooseFile` 类型不兼容。
- 根因：从 `wot-design-uni` 根 barrel 导入 `useToast` 会拉入未编译的 `.ts` 源码，`skipLibCheck` 无法跳过。
- 预防：按子路径导入（如 `wot-design-uni/components/wd-toast`），避免直接从 `wot-design-uni` 根入口引入 hooks。

### 2026-12-04 | backend：Java Instant 纳秒精度与 PostgreSQL TIMESTAMPTZ 微秒精度差异
- 现象：写操作返回的 ISO-8601 时间戳（如 `.712259100Z`）与随后从 PostgreSQL 读回的值（`.712259Z`）不一致。
- 根因：Windows 上 Java 21 `Clock.instant()` 含纳秒，而 PostgreSQL `TIMESTAMPTZ` 仅保留微秒精度。
- 预防：落库并返回客户端的业务时间戳统一执行 `clock.instant().truncatedTo(ChronoUnit.MICROS)`。

### 2026-12-04 | backend：ArchUnit 对 assistance 包的 *Mapper 拦截规则
- 现象：将草案与确认服务放入 `com.campuswatch.module.assistance` 时，`ArchitectureGuardTest` 对 `ObjectMapper` 与 MyBatis `@Mapper` 报错。
- 根因：`ASSISTANCE_MUST_NOT_DIRECTLY_ACCESS_BUSINESS_DAL` 将 `assistance` 严格保留给 S06 Agent 编排并禁止依赖包外任何 `*Mapper` 类。
- 预防：跨切片通用的人工草案与确认域放在 `com.campuswatch.module.confirmation`，`assistance` 仅留作后续 Agent 编排并经服务层调用。

### 2026-12-04 | backend：@ConditionalOnMissingBean 标注在 @Component 扫描类上导致依赖缺失
- 现象：集成测试启动 `BackendApplication` 报 `NoSuchBeanDefinitionException: KnowledgeEmbeddingPort`。
- 根因：在组件扫描的 `@Component` 上直接使用 `@ConditionalOnMissingBean` 会因装配顺序失效导致 Bean 被跳过。
- 预防：可切换适配器的默认实现改用 `@ConditionalOnProperty(..., matchIfMissing = true)`，或放在 `@AutoConfiguration` 的 `@Bean` 方法中声明。

### 2026-12-04 | mobile：vite-plugin-uni-pages 生成的 uni-pages.d.ts 导致构建后 vue-tsc 报 tabbar 路径类型错误
- 现象：执行 `pnpm build:h5` 后再运行 `pnpm type-check`，`tabbar/config.ts` 报 `pages/index/index` 不可赋值给 `_LocationUrl`。
- 根因：`vite-plugin-uni-pages` 将 tabBar 页面移入 `SwitchTabOptions` 并从 `_LocationUrl` 剔除，而 `tabbar/types.ts` 仅引用了 `_LocationUrl`。
- 预防：`tabbar/types.ts` 的 `TabBarPagePath` 显式并入 tabBar 页面字面量，保证构建前后 `vue-tsc` 均通过。

### 2026-12-04 | backend：operation_attempt.outcome 仅允许 SUCCEEDED/REJECTED/FAILED 枚举值
- 现象：集成测试中非管理员调用受限接口时返回 500 而非预期的 403。
- 根因：在记录拒绝尝试时向 `auditTrailService.recordAttempt` 传入了 `DENIED`，违反了 V3 迁移中 `operation_attempt.outcome` 的 `CHECK (outcome IN ('SUCCEEDED', 'REJECTED', 'FAILED'))` 约束。
- 预防：鉴权拒绝与业务冲突尝试统一写入 `REJECTED`，系统/外部调用异常写入 `FAILED`，并在 PostgreSQL 集成测试中覆盖 403/409 分支。

### 2026-12-05 | backend：assistance 包内 MyBatis 接口标注 @Mapper 触发 ArchUnit 误拦截
- 现象：`com.campuswatch.module.assistance.dal` 中自有 Mapper 标注 `@Mapper` 后，`ArchitectureGuardTest` 报依赖了包外的 `*Mapper` 类。
- 根因：`org.apache.ibatis.annotations.Mapper` 位于 `assistance` 包外且简单类名以 `Mapper` 结尾，而 `@MapperScan("com.campuswatch.module.**.dal")` 已自动扫描注册全部接口。
- 预防：`assistance` 包内 JSON 编解码经 `JsonCodec` 封装，且自有 `dal` 接口依赖 `@MapperScan` 装配、不显式标注 `@Mapper`。
