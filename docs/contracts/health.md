# Health Check Contract — `/api/v1/health`

- **状态**：已冻结（Frozen）
- **版本**：v1
- **涉及端**：`backend/`、`web/`、`mobile/`
- **用途**：贯通三端的最小「黄金样例」接口，用于验证后端服务可用性、PostgreSQL 连接状态以及三端请求/解析链路。

---

## 1. 请求定义

- **Method & Path**：`GET /api/v1/health`
- **鉴权**：无需鉴权（公开端点）
- **Query / Body**：无

---

## 2. 响应定义

### `200 OK` (`Content-Type: application/json`)

```json
{
  "status": "UP",
  "service": "campuswatch-backend",
  "timestamp": "2026-11-30T15:00:00Z",
  "database": "UP"
}
```

### 字段说明

| 字段 | 类型 | 必填 | 取值与含义 |
| :--- | :--- | :--- | :--- |
| `status` | `string` | 是 | `"UP"`（服务与数据库均正常）或 `"DEGRADED"`（HTTP 服务正常但数据库不可用） |
| `service` | `string` | 是 | 固定服务标识 `"campuswatch-backend"` |
| `timestamp` | `string` | 是 | ISO-8601 UTC 时间戳字符串（如 `"2026-11-30T15:00:00Z"`） |
| `database` | `string` | 是 | `"UP"` 或 `"DOWN"`，后端通过轻量连通性探测（`SELECT 1`）实时返回 |

---

## 3. 跨端与 CORS 约定

- **Web (`web/`)**：通过 `VITE_API_BASE_URL`（默认 `http://localhost:8080`）请求 `${baseUrl}/api/v1/health`。
- **Mobile (`mobile/`)**：通过 `VITE_API_BASE_URL`（默认 `http://localhost:8080`）与纯 TS 响应解析器请求并校验字段；H5 端依赖后端 CORS，微信小程序开发期需在开发者工具关闭合法域名校验或配置本地代理。
- **CORS**：后端开发环境允许 `http://localhost:*` 与 `http://127.0.0.1:*` 跨域访问 `/api/**`（可通过环境变量 `CAMPUSWATCH_CORS_ALLOWED_ORIGIN_PATTERNS` 覆盖）。
