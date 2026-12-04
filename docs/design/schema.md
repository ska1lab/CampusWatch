# 阶段 2 · PostgreSQL / Flyway 核心表草案

仓库现有的 V1 迁移创建 `vector` 和 `uuid-ossp`。下文的 V2–V8 按业务关系组织表草案，实际按切片落地次序领取尚未使用的 Flyway 序号。例如，首次发预警只需要人工草案、确认、投递名单和回执，Agent 的工具调用记录随 S06 引入。[现有 V1 扩展迁移](../../backend/campuswatch-server/src/main/resources/db/migration/V1__init_extensions.sql) · [切片与依赖](phase-3-slices.md)

业务记录建议使用 UUID 主键，时点用 `timestamptz`，可并发修改的聚合带 `version bigint`。文中 `A → B` 指外键。完整性优先放在外键、CHECK 和唯一索引上，跨行条件由指定域在同一事务锁内执行。对用于历史复盘的上报、投递、条款、反馈和审核记录采用追加修订及限制删除。

## V2 · 账号、校区与公共记录

| 表 | 主要字段和约束 |
| --- | --- |
| `campus` | `id, code UNIQUE, name, time_zone, directory_version`。时区用于当地日统计。影响收件名单、管理授权或处置人资格的变更，更新涉及校区的目录版本。 |
| `account`、`admin_campus_grant` | 账号含 `id, login UNIQUE, password_hash, role, home_campus_id → campus, active`，角色恰为师生、值班管理员、处置人员之一。授权表以 `(admin_id, campus_id)` 为主键，身份域校验管理员角色。多校区授权不改变账号角色。 |
| `auth_session` | `id, account_id → account, token_digest UNIQUE, expires_at, revoked_at`。会话关联账号，授权范围从当前业务记录读取。 |
| `file_asset` | `id, uploader_id, purpose, storage_ref, media_type, size, digest, validation_status`。用途包括模拟上报、反馈、核实材料和公开知识文件。下载时沿实际业务关联检查读权，暂存文件只对上传者可见。 |
| `audit_fact` | `id, domain, source_id, source_version, ordinal, kind, campus_id, actor_id, occurred_at, from_state, to_state, incident_id?, task_id?, confirmation_id?, visibility, details`。成功动作与事实同事务，`UNIQUE(domain, source_id, source_version, ordinal)`。按 `(campus_id, occurred_at)` 和 `(incident_id, occurred_at, id)` 索引。代码分配适当的可见摘要，投递内容、条款、反馈等正文仍由各域持有。 |
| `operation_attempt` | `id, trace_id, actor_id?, campus_id?, action, target_ref?, confirmation_id?, occurred_at, outcome, reason_code`。鉴权拒绝、工具失败和被回滚的确认执行可追踪，业务量只统计已提交的业务事实。校区管理员仅能查询可归入本人授权校区的尝试记录。 |

## V3 · 公开知识、向量检索与引用

| 表 | 主要字段和约束 |
| --- | --- |
| `kb_source`、`kb_version`、`kb_version_campus` | 逻辑文档记录标题、发布单位、公开来源。版本含 `source_id, edition, file_id, digest, status, index_status, failure_step, valid_from, valid_until`，`UNIQUE(source_id, edition)`。适用校区表以 `(version_id, campus_id)` 唯一，明确全校通用或限定范围。 |
| `kb_clause`、`kb_clause_version` | 逻辑条款含 `source_id, clause_key, material_revision`。版本行含 `clause_id, version_id, locator, original_text, valid_from, valid_until, withdrawn_at`。新版本追加原文行，`UNIQUE(version_id, clause_id)`。审核人记录适用范围、替代关系与是否实质变更。关键条款失效或实质变更仅影响依赖它的待执行草案。 |
| `kb_chunk`、`vector_store` | 分块含 `id, clause_version_id, ordinal, start_offset, end_offset`，`UNIQUE(clause_version_id, ordinal)`。向量行以相同分块 UUID 作键，含 `content, metadata, embedding vector(N)`。Spring AI 写入时使用可重复的分块 ID，失败可重试。过滤适用范围与效期后按向量相关度取候选，再回到条款原文核对。 |
| `qa_answer`、`qa_citation`、`qa_resolution` | 回答保存提问人、授权上下文引用、检索时间、状态、回答及每项陈述。引用含 `answer_id, claim_no, chunk_id, clause_version_id, quoted_range`。冲突时保留各方条款，人工判定另存 `answer_id, admin_id, reason, cited_clause_version_ids, decided_at`。历史回答可回到当时条款与位置。 |

仓库现有配置允许 Spring AI 初始化 pgvector 表，并明确给出默认维度 1536。引入 V3 时先核对实际表结构、数据和嵌入模型维度，再由 Flyway 接管该表的创建与演进，并关闭运行时建表。若已存在兼容表则迁移接管，维度不兼容时保留旧索引，待新索引完成重建和核验后切换。只有已审核且索引就绪的版本可用于现行问答。[当前向量配置](../../backend/campuswatch-server/src/main/resources/application.yaml)

## V4 · 草案、确认与一次性业务结果

| 表 | 主要字段和约束 |
| --- | --- |
| `assistant_run`、`assistant_tool_call` | 运行含 `actor_id, parent_run_id?, context_ref, mode, status, failure_step`。调用含 `run_id, sequence, tool_name, sanitized_args, result_summary, error_code, occurred_at`，`UNIQUE(run_id, sequence)`。仅保存可审计的输入摘要、工具结果和产物，身份及现场数据按授权裁剪。 |
| `action_draft`、`draft_revision` | 草案含 `id, author_id, source_run_id?, origin, action_type, target_ref, status`。修订以 `(draft_id, revision_no)` 为主键，存当时的结构化正文、选项和稳定的任务草案项标识、编辑人、时间及原因。原始生成结果、后续人工修改或驳回均可还原。 |
| `draft_citation` | `(draft_id, revision_no) → draft_revision`，另存 `clause_version_id, material_revision, is_critical` 及支持的陈述，按 `clause_version_id` 索引。执行时比较逻辑条款的实质版本和当前效期。 |
| `action_confirmation` | `id, actor_id, action_type, target_ref, expected_target_version, draft_id, revision_no, selected_item_ids, reviewed_digest, audience_digest?, confirmed_at`。外键固定所审修订。校区、收件范围、人员和正文都参与适用动作的摘要。任务撤销及豁免共用此表，所审快照须包含事件、任务、事项、事件与任务版本、处置方式和理由。接替还绑定新负责人及要求。新通知可先用服务端预留的 UUID 作为目标。 |
| `command_receipt` | `id, actor_id, operation, idempotency_key, request_digest, confirmation_id?, result_ref, response_summary, executed_at`。`UNIQUE(actor_id, operation, idempotency_key)`，非空 `confirmation_id → action_confirmation` 唯一。请求同键异内容拒绝。业务行、事实与成功回执同事务落库，确认已记录而暂未执行时仍可失效。 |

## V5 · 定向通知与投递

| 表 | 主要字段和约束 |
| --- | --- |
| `notice` | `id, kind, issued_by, first_published_at, version`，类型为预警或普通通知。初次发布事务才写入此行。一次预警对应一个逻辑标识。 |
| `notice_delivery` | `id, notice_id, seq, kind, parent_delivery_id?, body, audience_rule, needs_ack, confirmation_id, published_at`。`UNIQUE(notice_id, seq)`，每条通知仅有一次初始投递，更正/撤回是新增投递，保留此前正文。 |
| `notice_recipient` | `(delivery_id, account_id)` 主键，含 `campus_at_publish, role_at_publish, read_at?, acknowledged_at?`。按账号所属校区和角色生成去重名单，管理员可操作的范围由授权校区确定。更正或撤回复制原名单及对应范围，回执归本次投递。收件人重复已读或确认保留首次时间。 |

## V6 · 上报、事件和结案

| 表 | 主要字段和约束 |
| --- | --- |
| `incident_report`、`report_supplement` | 上报含 `id, reporter_id, occurred_campus_id, location, description, observed_at?, submitted_at, source_delivery_id?, review_status, version`。原始内容与时间保留，补充及退回理由另记作者和时间。模拟附件通过 `report_attachment(report_id, supplement_id?, asset_id)` 关联。 |
| `incident` | `id, campus_id, phase, current_risk?, primary_warning_id? → notice, accepted_at, intake_report_id?, first_reported_at?, predecessor_id? → incident, relation_kind?, version`。单列可空主预警保证零或一条，业务服务核验类型为预警。关联新事件必须指向已结案的前案，关系原因为续办或同地再发。 |
| `report_incident_link` | `id, report_id, incident_id, valid_from, valid_to?, operator_id, reason`。`UNIQUE(report_id) WHERE valid_to IS NULL` 保证每份上报最多一个当前归属。受理同时建案或关联，更正同时结束旧关联并开启新关联，锁上报及涉及的事件。原任务与反馈始终留在原事件。 |
| `risk_decision` | `id, incident_id, previous_risk?, new_risk, facts, basis_refs, reason, confirmation_id UNIQUE, decided_at`。风险枚举 `LOW / MEDIUM / HIGH`，尚未定级时事件为 NULL。新决定与 `incident.current_risk`、版本及审计事实同事务更新。 |
| `incident_closure`、`incident_erratum` | 每案一行结案，`incident_id` 为主键，含 `mode, verified_evidence_refs, conclusion, no_task_reason?, confirmation_id UNIQUE, closed_at, fact_cutoff`。零任务必须有核实材料、结论及无需派发理由。勘误以 `incident_id, author, text, created_at` 追加。核实附件通过 `closure_attachment(incident_id, asset_id)` 归属。 |

上报记录先存在。新建事件时在同一事务关联首报，并固定受理时采用的首报提交时点。补归较早上报不会改写已经发生的受理等待记录。若续办事件由管理员直接发起且没有新上报，保留前案关联，受理等待时长为空，这类记录单列样本数。

## V7 · 必办事项、协同任务及验收

| 表 | 主要字段和约束 |
| --- | --- |
| `incident_requirement` | `id, incident_id, description, required, waived_at?, waiver_reason?, waived_by?, waiver_confirmation_id? → action_confirmation`，`UNIQUE(incident_id, id)`。豁免字段成组为空或同时具备，适用于原本必办的要求，保留原 `required` 标志。结案核验所有仍需履行的必办要求。 |
| `incident_task` | `id, incident_id, requirement_id, current_assignee_id, status, acceptance_criteria, dispatched_at, version, source_draft_item_id, dispatch_confirmation_id, cancel_confirmation_id?, replaces_task_id?`。两种确认引用均指向 `action_confirmation`，分别记录首次派发和撤销。`(incident_id, requirement_id) → incident_requirement`。草案项标识唯一，同一事项最多一项未撤销任务（部分唯一索引适用于 `status <> 'CANCELLED'`）。接替沿用同事件同要求，改派沿用同一任务。 |
| `task_feedback`、`feedback_attachment` | 反馈含 `id, task_id, author_id, kind, submitted_at, content, assignment_version`，区分进度和最终结果。附件以 `(feedback_id, asset_id)` 关联。改派时保留历任负责人的反馈。 |
| `task_review` | `id, task_id, feedback_id UNIQUE, admin_id, result, reason, reviewed_at`。每次最终反馈只接受一次验收决定，通过或退回补充。`(task_id, feedback_id)` 引用反馈表的唯一组合 `(task_id, id)`，加上当前提交的版本检查防止验收旧反馈。改派、撤销、验收的前后状态、负责人和理由同时写入 `audit_fact`。 |

派发时锁事件并核对所有选中项，审核同批任务与插入事项、任务同事务完成。撤销仍需完成的必办任务时，先检查接替人、确认和同事项约束，再于同一事务写旧任务撤销及新任务派发。结案锁同一事件，逐项核验仍需完成的必办事项已有通过的任务，检查其余任务已有明确终态。任务的聚合字段及归属不允许跨事件修改。

`CANCEL_TASK` 只写可选任务的撤销引用。`CANCEL_AND_WAIVE` 将同一确认 ID 写入任务的 `cancel_confirmation_id` 和事项的 `waiver_confirmation_id`。`DISPATCH_TASKS` 中的 `REPLACE` 将本次派发确认关联到旧任务的撤销和接替任务的派发，事项继续有效。每种动作都和一条成功回执、相关事实同事务提交。`command_receipt.confirmation_id` 的唯一性约束限制执行次数，允许同一次业务结果中的多条事实引用该凭据。

## V8 · 复盘版本与看板查询

| 对象 | 主要字段和统计口径 |
| --- | --- |
| `incident_recap`、`recap_revision` | `incident_id → incident_closure` 唯一，锚定结案时的事实范围。稿件以 `(recap_id, revision_no)` 唯一，保留作者、正文、来源事实/反馈/条款引用和修订时间。重复生成取得已有草稿，恢复失败任务可重试。 |
| 时间线及期间查询 | 按授权、资源关系及事实可见范围读取 `audit_fact`。以各发生校区的本地日构造半开区间并转换为 UTC。新增量按发布、上报、受理、正式派发、结案各自发生时点归集。期末状态取截止时点最后一条有效状态事实（同一聚合按版本及序号排序），包含从上期结转的个案。 |
| 指标分母 | 全部授权校区合计对同一预警去重，过滤校区时用初次投递快照判断覆盖范围。更正、撤回另列。已读和确认按每次投递、每位收件人去重，需确认者作确认率分母，分母为零显示“不适用”。受理、正式任务分别按事件、任务 ID 去重。验收数只含通过，撤销仍计曾派发，改派只计一次。处置时长归结案日，在办时长单列。 |

本稿以一套原型数据库承载六域。创建跨表外键时先创建两个目标表，再在同一或后续迁移补齐反向引用。历史统计使用可回查的事实与范围快照，当前表上的最后更新时间仅用于并发或展示。
