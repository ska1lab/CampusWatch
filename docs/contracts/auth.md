# Auth & Campus Scope Contract — `/api/v1/auth/*` & `/api/v1/campuses`

- **状态**：已冻结（Frozen）
- **版本**：v1
- **首交切片**：S01（[#7](https://github.com/ska1lab/CampusWatch/issues/7)）
- **涉及端**：`backend/`、`web/`、`mobile/`
- **用途**：冻结模拟账号登录、可撤销不透明 Bearer 会话管理、当前身份与角色入口查询，以及按角色与授权范围返回校区目录的跨端接口契约。

---

## 1. 通用约定

- **鉴权头**：受保护接口均要求携带 `Authorization: Bearer <token>`，同时兼容 Web 与 uni-app（H5 / 微信小程序），不依赖 Cookie。
- **令牌存储**：服务端仅持久化令牌的 SHA-256 摘要（`auth_session.token_digest`），原始令牌仅在登录响应中返回一次。
- **实时权限判定**：每次受保护请求均实时校验会话有效期、撤销状态、账号启用状态（`account.active`）以及最新校区授权（`admin_campus_grant`）。
- **时间格式**：所有时间字段统一为 ISO-8601 UTC 字符串（如 `"2026-12-05T12:00:00Z"`）。
- **错误信封**（`Content-Type: application/json`，同时写入响应头 `X-Trace-Id`）：
  ```json
  {
    "code": "UNAUTHENTICATED",
    "message": "会话已失效或未登录，请重新登录",
    "traceId": "7d1f6f58-4f86-4f59-8a6b-1f17cf0f642c"
  }
  ```

### 角色枚举（`role`）

| 取值 | 中文含义 | 主入口端 | 说明 |
| :--- | :--- | :--- | :--- |
| `STUDENT_STAFF` | 师生用户 | Mobile | 接收定向通知、跨校区安全上报、查询本人进度与公开制度 |
| `DUTY_ADMIN` | 值班管理员 | Web | 仅管理 `admin_campus_grant` 授权校区内的预警、事件、任务与知识库 |
| `RESPONDER` | 处置人员 | Mobile | 仅查看和反馈本人负责的协同任务及个人消息 |

### 共享数据结构

#### `CampusSummary`

| 字段 | 类型 | 必填 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `string (UUID)` | 是 | 校区唯一标识 |
| `code` | `string` | 是 | 校区编码（如 `EAST`、`WEST`） |
| `name` | `string` | 是 | 校区名称（如 `东校区`、`西校区`） |
| `timeZone` | `string` | 是 | IANA 时区标识（如 `Asia/Shanghai`） |
| `directoryVersion` | `integer (int64)` | 是 | 校区目录版本号，授权或人员目录变更时递增 |

#### `PortalEntry`

| 字段 | 类型 | 必填 | 说明 |
| :--- | :--- | :--- | :--- |
| `code` | `string` | 是 | 入口稳定编码（如 `WEB_WORKBENCH`、`MOBILE_REPORT_CREATE`、`MOBILE_MY_TASKS`） |
| `label` | `string` | 是 | 入口展示名称 |
| `platform` | `string` | 是 | 适用端：`"WEB"` 或 `"MOBILE"` |
| `path` | `string` | 是 | 前端目标路由路径 |

各角色默认入口列表：

- **`DUTY_ADMIN`**：`WEB_WORKBENCH`（`/`）、`WEB_NOTICES`（`/notices`）、`WEB_INCIDENTS`（`/incidents`）、`WEB_KNOWLEDGE`（`/knowledge`）
- **`STUDENT_STAFF`**：`MOBILE_REPORT_CREATE`（`/pages/report/index`）、`MOBILE_INBOX`（`/pages/inbox/index`）、`MOBILE_KNOWLEDGE_QA`（`/pages/knowledge/index`）
- **`RESPONDER`**：`MOBILE_MY_TASKS`（`/pages/tasks/index`）、`MOBILE_INBOX`（`/pages/inbox/index`）

#### `ActorProfile`

| 字段 | 类型 | 必填 | 说明 |
| :--- | :--- | :--- | :--- |
| `accountId` | `string (UUID)` | 是 | 账号唯一标识 |
| `login` | `string` | 是 | 模拟账号登录名 |
| `displayName` | `string` | 是 | 显示名称 |
| `role` | `string` | 是 | 单一角色：`STUDENT_STAFF` / `DUTY_ADMIN` / `RESPONDER` |
| `homeCampus` | `CampusSummary` | 是 | 账号所属校区 |
| `authorizedCampuses` | `CampusSummary[]` | 是 | 管理员获授权管理的校区列表（按 `code ASC, id ASC` 稳定排序）；非管理员为空数组 `[]` |
| `entries` | `PortalEntry[]` | 是 | 当前角色可用业务入口 |
| `sessionExpiresAt` | `string (ISO-8601 UTC)` | 是 | 当前会话到期时间 |

---

## 2. 接口定义

### 2.1 模拟账号登录：`POST /api/v1/auth/sessions`

- **权限**：公开端点（无需鉴权）
- **幂等性**：非幂等；每次成功登录均签发新的不透明随机令牌并新建一条 `auth_session` 记录。

#### 请求体（`application/json`）

| 字段 | 类型 | 必填 | 校验规则 |
| :--- | :--- | :--- | :--- |
| `login` | `string` | 是 | 非空白字符串，首尾去空白后长度 1–64 |
| `password` | `string` | 是 | 非空白字符串，长度 1–128 |

```json
{
  "login": "admin.all",
  "password": "campuswatch-demo"
}
```

#### 成功响应：`201 Created`

```json
{
  "sessionId": "33333333-3333-4333-8333-000000000001",
  "tokenType": "Bearer",
  "accessToken": "cw_mock_opaque_token_example",
  "expiresAt": "2026-12-05T12:00:00Z",
  "actor": {
    "accountId": "22222222-2222-4222-8222-000000000001",
    "login": "admin.all",
    "displayName": "张明（双校区值班管理员）",
    "role": "DUTY_ADMIN",
    "homeCampus": {
      "id": "11111111-1111-4111-8111-000000000001",
      "code": "EAST",
      "name": "东校区",
      "timeZone": "Asia/Shanghai",
      "directoryVersion": 1
    },
    "authorizedCampuses": [
      {
        "id": "11111111-1111-4111-8111-000000000001",
        "code": "EAST",
        "name": "东校区",
        "timeZone": "Asia/Shanghai",
        "directoryVersion": 1
      },
      {
        "id": "11111111-1111-4111-8111-000000000002",
        "code": "WEST",
        "name": "西校区",
        "timeZone": "Asia/Shanghai",
        "directoryVersion": 1
      }
    ],
    "entries": [
      {
        "code": "WEB_WORKBENCH",
        "label": "值班工作台",
        "platform": "WEB",
        "path": "/"
      },
      {
        "code": "WEB_NOTICES",
        "label": "预警与通知",
        "platform": "WEB",
        "path": "/notices"
      },
      {
        "code": "WEB_INCIDENTS",
        "label": "事件受理与处置",
        "platform": "WEB",
        "path": "/incidents"
      },
      {
        "code": "WEB_KNOWLEDGE",
        "label": "公开知识库",
        "platform": "WEB",
        "path": "/knowledge"
      }
    ],
    "sessionExpiresAt": "2026-12-05T12:00:00Z"
  }
}
```

#### 错误响应

| HTTP 状态码 | `code` | 触发条件 |
| :--- | :--- | :--- |
| `422` | `VALIDATION_ERROR` | `login` 或 `password` 缺失、为空或 JSON 格式非法 |
| `401` | `INVALID_CREDENTIALS` | 账号不存在或密码错误 |
| `403` | `ACCOUNT_DISABLED` | 凭证校验通过，但账号处于禁用状态（`active = false`） |

失败样例（`401`）：

```json
{
  "code": "INVALID_CREDENTIALS",
  "message": "账号或密码错误",
  "traceId": "b8b4d0f5-9c12-40c5-a519-063f7ef4f401"
}
```

---

### 2.2 注销当前会话：`DELETE /api/v1/auth/sessions/current`

- **权限**：需携带 `Authorization: Bearer <token>`。
- **幂等性**：可重复调用。
  - 若会话有效：写入 `revoked_at = now` 并返回 `204 No Content`。
  - 若会话已撤销或已过期（同一令牌重复注销）：保持原 `revoked_at` 不变，仍返回 `204 No Content`。
  - 注销后使用原令牌访问任何受保护端点（如 `GET /api/v1/auth/me`）必须返回 `401 UNAUTHENTICATED`。

#### 成功响应：`204 No Content`

空响应体。

#### 错误响应

| HTTP 状态码 | `code` | 触发条件 |
| :--- | :--- | :--- |
| `401` | `UNAUTHENTICATED` | 缺少 `Authorization: Bearer <token>` 请求头，或令牌不存在 |

---

### 2.3 获取本人资料与入口：`GET /api/v1/auth/me`

- **权限**：需有效 Bearer 会话且账号处于启用状态（`active = true`）。
- **幂等性**：只读幂等。

#### 成功响应：`200 OK`

返回 `ActorProfile` JSON（结构同 `POST /api/v1/auth/sessions` 中的 `actor` 字段）。

#### 错误响应

| HTTP 状态码 | `code` | 触发条件 |
| :--- | :--- | :--- |
| `401` | `UNAUTHENTICATED` | 未提供令牌、令牌不存在、会话已过期、会话已注销或账号已被禁用 |

失败样例（`401`）：

```json
{
  "code": "UNAUTHENTICATED",
  "message": "会话已失效或账号已禁用，请重新登录",
  "traceId": "d53fd87d-8f0b-4ad7-9635-5a25b78a472a"
}
```

---

### 2.4 查询校区目录：`GET /api/v1/campuses`

- **权限**：需有效 Bearer 会话，并按角色与 `scope` 参数校验操作权。
- **幂等性**：只读幂等；结果固定按 `(code ASC, id ASC)` 排序。

#### Query 参数

| 参数 | 类型 | 必填 | 取值与默认规则 |
| :--- | :--- | :--- | :--- |
| `scope` | `string` | 否 | 可选值：`MANAGED`、`REPORTING`。省略时按角色默认：`DUTY_ADMIN` → `MANAGED`（仅授权校区）；`STUDENT_STAFF` → `REPORTING`（全量校区，支持跨校区上报）；`RESPONDER` → `HOME`（仅所属校区）。 |

#### 角色与 `scope` 权限矩阵

| 角色 | 省略 `scope` | `scope=MANAGED` | `scope=REPORTING` |
| :--- | :--- | :--- | :--- |
| `DUTY_ADMIN` | 返回 `MANAGED`（仅授权校区） | 允许（仅授权校区） | 允许（全量校区） |
| `STUDENT_STAFF` | 返回 `REPORTING`（全量校区） | **`403 FORBIDDEN`** | 允许（全量校区） |
| `RESPONDER` | 返回 `HOME`（仅所属校区） | **`403 FORBIDDEN`** | **`403 FORBIDDEN`** |

#### 成功响应：`200 OK`

```json
{
  "scope": "REPORTING",
  "items": [
    {
      "id": "11111111-1111-4111-8111-000000000001",
      "code": "EAST",
      "name": "东校区",
      "timeZone": "Asia/Shanghai",
      "directoryVersion": 1
    },
    {
      "id": "11111111-1111-4111-8111-000000000002",
      "code": "WEST",
      "name": "西校区",
      "timeZone": "Asia/Shanghai",
      "directoryVersion": 1
    }
  ]
}
```

#### 错误响应

| HTTP 状态码 | `code` | 触发条件 |
| :--- | :--- | :--- |
| `401` | `UNAUTHENTICATED` | 未登录、会话已过期/注销或账号已禁用 |
| `403` | `FORBIDDEN` | 当前角色无权访问所请求的 `scope`（如师生或处置人员请求 `scope=MANAGED`，或处置人员请求 `scope=REPORTING`） |
| `422` | `VALIDATION_ERROR` | 传入未定义的 `scope` 参数值 |

失败样例（`403`）：

```json
{
  "code": "FORBIDDEN",
  "message": "当前角色无权查询管理校区范围",
  "traceId": "9a1c8b7f-45d6-4d7c-9981-d9777b5f3f19"
}
```

---

## 3. 预置模拟身份夹具（供 S01–S10 演示与测试）

Flyway 迁移随 S01 初始化两校区、三角色模拟夹具（统一本地演示密码：`campuswatch-demo`，数据库仅存储加盐 PBKDF2-SHA256 哈希）：

| 登录名 | 角色 | 所属校区 | 管理员授权校区 | 启用状态 | 用途 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `admin.all` | `DUTY_ADMIN` | `EAST` | `EAST`、`WEST` | 启用 | 双校区管理员，核验可同时查看两校区 |
| `admin.east` | `DUTY_ADMIN` | `EAST` | `EAST` | 启用 | 单校区管理员，核验仅见东校区 |
| `admin.west` | `DUTY_ADMIN` | `WEST` | `WEST` | 启用 | 单校区管理员，核验仅见西校区与跨校拒绝 |
| `student.east1` | `STUDENT_STAFF` | `EAST` | 无 | 启用 | 东校区师生 1（暴雨积水主场景上报人 1 / 可跨校报西校区） |
| `student.east2` | `STUDENT_STAFF` | `EAST` | 无 | 启用 | 东校区师生 2（暴雨积水主场景上报人 2） |
| `student.west1` | `STUDENT_STAFF` | `WEST` | 无 | 启用 | 西校区师生（教学楼疑似火情辅场景上报人） |
| `responder.east1` | `RESPONDER` | `EAST` | 无 | 启用 | 东校区处置人员 1 |
| `responder.east2` | `RESPONDER` | `EAST` | 无 | 启用 | 东校区处置人员 2 |
| `responder.west1` | `RESPONDER` | `WEST` | 无 | 启用 | 西校区处置人员 1 |
| `student.disabled` | `STUDENT_STAFF` | `EAST` | 无 | 停用 | 禁用账号拒绝登录与令牌失效验证 |
