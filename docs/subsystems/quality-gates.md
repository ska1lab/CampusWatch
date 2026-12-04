# Quality Gates & Test Infrastructure

> 本文档记录当前仓库中真实落地并运行的跨端质量门禁、ArchUnit 架构守护、SSE 帧解析与测试辅助工具，供阶段 3（`S01–S10`）直接复用。

## 1. CI PostgreSQL + pgvector 集成测试底座

- **基类与注解**：
  - [IntegrationTest.java](../../backend/campuswatch-server/src/test/java/com/campuswatch/server/integration/IntegrationTest.java)（标注 `@Tag("integration")` + `@SpringBootTest(classes = BackendApplication.class)`）
  - [AbstractPostgresIntegrationTest.java](../../backend/campuswatch-server/src/test/java/com/campuswatch/server/integration/AbstractPostgresIntegrationTest.java)（注入 `JdbcTemplate`、`DataSource`、`DatabaseHealthProbe` 及 Flyway/扩展断言辅助方法）
  - [PgVectorFlywayIntegrationTest.java](../../backend/campuswatch-server/src/test/java/com/campuswatch/server/integration/PgVectorFlywayIntegrationTest.java)（验证 `V1__init_extensions.sql` 执行、`vector` 与 `uuid-ossp` 扩展、余弦距离运算、`vector_store` 建表与数据库探针）
- **CI 执行方式**：[.github/workflows/ci.yml](../../.github/workflows/ci.yml) 中的 `backend` 作业执行离线单测（`-DexcludedGroups=llm-eval,integration`），`backend-integration` 作业启动 `pgvector/pgvector:pg16` 服务容器并执行 `./mvnw -B test -Dgroups=integration`。
- **本地运行**：
  ```powershell
  docker compose up -d postgres
  cd backend
  .\mvnw.cmd -B test -Dgroups=integration
  ```

## 2. ArchUnit 架构守护规则

- **规则定义**：[ArchitectureRules.java](../../backend/campuswatch-server/src/test/java/com/campuswatch/server/architecture/ArchitectureRules.java)
  - `CONTROLLERS_MUST_NOT_ACCESS_DAL`：Controller 不得直接依赖 `..dal..`、`javax.sql`、`org.springframework.jdbc` 或 MyBatis-Plus `Mapper`。
  - `CONTROLLERS_MUST_NOT_ACCESS_AI`：Controller 不得直接依赖 `org.springframework.ai..`。
  - `ASSISTANCE_MUST_NOT_DIRECTLY_ACCESS_BUSINESS_DAL`：`com.campuswatch.module.assistance..` 不得直接依赖其他业务域的 `..dal..` 或业务写 `Mapper` / `BaseMapper`。
  - `DAL_MUST_NOT_DEPEND_ON_SERVICE_OR_CONTROLLER`、 `FRAMEWORK_MUST_NOT_DEPEND_ON_MODULES_OR_SERVER`、`MODULES_MUST_NOT_DEPEND_ON_SERVER`：守护分层与模块依赖方向。
- **正/反向测试**：
  - [ArchitectureGuardTest.java](../../backend/campuswatch-server/src/test/java/com/campuswatch/server/architecture/ArchitectureGuardTest.java)（扫描 `com.campuswatch` 生产代码，随离线确定性单测自动运行）
  - [ArchitectureRulesNegativeTest.java](../../backend/campuswatch-server/src/test/java/com/campuswatch/server/architecture/ArchitectureRulesNegativeTest.java)（验证违规引用明确触发 `AssertionError`）

## 3. 跨端纯 TS SSE 帧解析器

- **实现位置**：
  - Web 解析器与 fetch 适配器：[sse-parser.ts](../../web/src/api/sse-parser.ts) · [sse.ts](../../web/src/api/sse.ts)
  - Mobile 纯 TS 解析器（无 `uni.*` 依赖）：[sse-parser.ts](../../mobile/src/api/sse-parser.ts)
- **协议对齐**：严格遵循 [docs/contracts/README.md](../contracts/README.md) 第 2 节（`POST` + `Accept: text/event-stream`，`\n\n` 分帧，`event: delta/done/error` + 单行 JSON `data:`，含纯 TS 流式 UTF-8 解码兜底与 `flush()`）。
- **属性测试**：[sse-parser.spec.ts](../../web/src/__tests__/sse-parser.spec.ts) 与 [sse-parser.test.ts](../../mobile/src/api/sse-parser.test.ts) 各使用 100 个确定性随机种子对多字节中文 UTF-8 与换行边界做随机字节切片，断言解析序列与完整流完全一致。

## 4. 文件安全校验、并发竞态与耗时统计助手（S03 / S06 / S10 使用指南）

### 4.1 `FileSecurityValidator`（S03 / S04 上传校验）

位于 [FileSecurityValidator.java](../../backend/campuswatch-framework/campuswatch-common/src/main/java/com/campuswatch/framework/common/file/FileSecurityValidator.java)，用于校招/模拟文件上传前校验路径穿越、扩展名、允许 MIME、文件大小、魔数签名（PDF/PNG/JPEG/WebP/UTF-8 文本）并生成 SHA-256 摘要：

```java
FileSecurityValidator validator = new FileSecurityValidator();
ValidatedFile file = validator.validate(originalFilename, contentType, bytes);
// 失败抛出 FileValidationException（CODE_FILE_NAME_INVALID / SIZE / TYPE / SIGNATURE_MISMATCH）
```

### 4.2 `ConcurrencyRaceRunner`（S03 版本重试 / S06 整批派发与确认重放）

位于 `campuswatch-common` 的 `test-jar`（[ConcurrencyRaceRunner.java](../../backend/campuswatch-framework/campuswatch-common/src/test/java/com/campuswatch/framework/common/testing/ConcurrencyRaceRunner.java)），需在对应模块 `pom.xml` 引入 `<type>test-jar</type>`（`scope: test`）：

```java
// S06 示例：8 线程同时使用同一确认凭据或竞争同一事件版本派发
var summary = ConcurrencyRaceRunner.runHttpStatusRace(
    8,
    idx -> dispatchClient.postWithConfirmation(incidentId, confirmationId, "key-" + idx));

assertThat(summary.successCount()).isEqualTo(1);
assertThat(summary.conflictCount()).isEqualTo(7); // 409 冲突计数
```

### 4.3 `LatencyBenchmark`（S10 查询 / 首帧 / 完整响应耗时与错误率证据）

位于 `campuswatch-common` 的 `test-jar`（[LatencyBenchmark.java](../../backend/campuswatch-framework/campuswatch-common/src/test/java/com/campuswatch/framework/common/testing/LatencyBenchmark.java)），用于按固定样本量记录平均、`p50`、`p95`、`p99` 耗时与错误率并输出 Markdown 表格行：

```java
LatencyBenchmark.BenchmarkReport report = LatencyBenchmark.measure(
    "S10-overview-cold",
    2,   // warmupIterations
    20,  // measuredIterations
    () -> statisticsService.overview(actor, campuses, interval));
System.out.println(report.toMarkdownRow());
```
