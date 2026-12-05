# S08 契约：通知更正与上报归属纠正

- **状态**：已冻结；涉及 `backend/`、`web/`、`mobile/`，Issue [#14](https://github.com/ska1lab/CampusWatch/issues/14)。
- 本文扩展 [notices.md](./notices.md) 与 [reports-incidents.md](./reports-incidents.md)。未改变的字段、鉴权、时间与错误信封沿用原契约；不涉及 SSE。
- 全部接口要求 `Authorization: Bearer <token>`。`401 UNAUTHENTICATED` 表示会话无效；非管理员操作管理员接口为 `403 FORBIDDEN`；不可见或不存在的对象为 `404 NOT_FOUND`。校区授权在写入及重放时重新核验。
- 业务写入使用 `Idempotency-Key`，键为去空白后 1–128 字符；按操作者、操作和键绑定规范化请求。相同请求安全重放，不重复产生投递、归属或回执；同键不同请求 `409 IDEMPOTENCY_CONFLICT`。缺键、错误枚举、缺理由或字段不匹配为 `422 VALIDATION_ERROR`，过期版本或状态冲突为 `409 VERSION_CONFLICT`，过期确认凭据为 `409 STALE_CONFIRMATION`。

## 1. 更正或撤回投递

沿用 `PUBLISH_NOTICE` 草案、修订、确认和 `POST /api/v1/notices/{noticeId}/deliveries`。只有拥有原始投递所涉及全部校区授权的 `DUTY_ADMIN` 可办理；必须由原确认人执行。原始通知的 `kind`、`title`、首次发布时间、各次投递正文、名单、已读和收悉时间均不改写。

1. `POST /api/v1/action-drafts` 提交现有 `noticeId` 为 `targetRef`，`payload.deliveryKind` 为 `CORRECTION` 或 `RETRACTION`。`noticeKind`、`campusIds`、`targetRoles` 必须与初始投递一致；`title` 与 `body` 是本次正文，正文须说明更正或撤回内容；`needsAck` 指定本次是否重新要求主动收悉。草案返回的 `audiencePreview` 为初始投递实际名单（包括当时的校区和角色），不依赖账号当前活跃状态或目录变更。拟稿不产生正式投递。
2. `POST /api/v1/action-drafts/{draftId}/confirmations` 提交当前修订号、最新 `notice.version` 作为 `expectedTargetVersion`，以及预览的 `reviewedAudienceDigest`。确认快照绑定通知、版本、投递种类、正文、名单和收悉要求。人员目录变化不会使原名单变化；草案修订、通知版本变化、授权丧失或关键条款失效会使凭据失效。
3. `POST /api/v1/notices/{noticeId}/deliveries` 携带必填幂等键、`confirmationId`、`deliveryKind` 与相同的 `expectedNoticeVersion`。事务锁定确认和通知，校验版本、快照、权限及最新投递未撤回，然后追加一条 `notice_delivery`，`seq` 递增、`parentDeliveryId` 指向此前最新投递；收件行从初始投递复制，新的 `readAt`、`acknowledgedAt` 均为空。事务同时递增通知版本、保存审计事实和唯一执行回执。撤回后不能继续更正或撤回；失败不产生部分投递。
4. 既有管理员投递及收件人查询接口分别返回各次正文、名单和独立回执；移动端 `GET /api/v1/inbox` 与 `GET /api/v1/inbox/{deliveryId}` 展示新投递及 `deliveryKind`。`PUT /read` 和 `PUT /acknowledgement` 只作用于指定投递，沿用原有自然幂等语义。

草案请求示例（`POST /api/v1/action-drafts`）：

```json
{
  "actionType": "PUBLISH_NOTICE",
  "targetRef": "66666666-6666-4666-8666-000000000001",
  "payload": {
    "noticeKind": "WARNING",
    "deliveryKind": "CORRECTION",
    "title": "暴雨预警更正",
    "body": "原文西门有误，应为东门地下通道。",
    "campusIds": ["11111111-1111-4111-8111-000000000001"],
    "targetRoles": ["STUDENT_STAFF"],
    "needsAck": true
  },
  "editReason": "更正地点"
}
```

发布示例：`Idempotency-Key: notice-correction-001`，请求体为 `{"deliveryKind":"CORRECTION","confirmationId":"77777777-7777-4777-8777-000000000002","expectedNoticeVersion":1}`。首次成功 `201 Created`，响应沿用 `PublishNoticeDeliveryResponse`：

```json
{
  "replayed": false,
  "receiptId": "88888888-8888-4888-8888-000000000002",
  "notice": {"noticeId":"66666666-6666-4666-8666-000000000001","kind":"WARNING","title":"暴雨预警","issuedBy":"22222222-2222-4222-8222-000000000002","issuedByName":"值班管理员","firstPublishedAt":"2026-12-05T08:00:00Z","version":2},
  "delivery": {"deliveryId":"99999999-9999-4999-8999-000000000002","noticeId":"66666666-6666-4666-8666-000000000001","seq":2,"kind":"CORRECTION","parentDeliveryId":"99999999-9999-4999-8999-000000000001","title":"暴雨预警更正","body":"原文西门有误，应为东门地下通道。","needsAck":true,"confirmationId":"77777777-7777-4777-8777-000000000002","publishedBy":"22222222-2222-4222-8222-000000000002","publishedByName":"值班管理员","publishedAt":"2026-12-05T08:10:00Z","campusIds":["11111111-1111-4111-8111-000000000001"],"targetRoles":["STUDENT_STAFF"],"totalRecipients":2,"readCount":0,"acknowledgedCount":0}
}
```

同键同内容或同确认同内容重放为 `200 OK`、`replayed: true`，返回原回执；请求种类与确认快照不一致为 `409 STALE_CONFIRMATION`。

## 2. 纠正上报归属

`POST /api/v1/reports/{reportId}/link-corrections` 仅供 `DUTY_ADMIN`，必须同时拥有上报发生校区、当前原案校区和目标案校区的管理权；任一不可见对象返回 `404 NOT_FOUND`。上报须已受理且有当前关联；新目标不可与原案相同，已有目标须未结案。原案允许已结案，原案结案事实、任务、反馈、原上报内容与时间均保留。

请求头 `Idempotency-Key: report-link-001`，请求体：

```json
{
  "expectedReportVersion": 2,
  "expectedCurrentIncidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
  "targetKind": "EXISTING",
  "targetIncidentId": "cccccccc-cccc-4ccc-8ccc-000000000002",
  "targetCampusId": null,
  "expectedTargetIncidentVersion": 1,
  "reason": "现场核实为东门，应归入东门事件"
}
```

`targetKind` 为 `EXISTING` 时，`targetIncidentId` 和 `expectedTargetIncidentVersion` 必填，`targetCampusId` 必须为 `null`；为 `NEW` 时，`targetCampusId` 必填，`targetIncidentId` 与 `expectedTargetIncidentVersion` 必须为 `null`。`reason` 去空白后长度为 1–1000。新案以目标校区、上报原提交时间和办理人建立，阶段为 `ACCEPTED`，风险与主预警待后续核定；不得从原案搬迁任何任务、反馈或结案。已有目标的首报时间不因归并改写。

服务端在同一事务中锁定上报及涉及事件，校验当前关联与版本，将旧关联的 `valid_to` 设为同一提交时间、追加新关联并保存办理人和理由，递增上报及受影响事件版本，写入审计事实和命令回执。并发冲突或任一校验失败时全部回滚。首次成功 `201 Created`；同键同内容 `200 OK`、`replayed: true`。响应：

```json
{
  "replayed": false,
  "receiptId": "88888888-8888-4888-8888-000000000003",
  "reportId": "aaaaaaaa-aaaa-4aaa-8aaa-000000000001",
  "reportVersion": 3,
  "previousIncidentId": "cccccccc-cccc-4ccc-8ccc-000000000001",
  "incidentId": "cccccccc-cccc-4ccc-8ccc-000000000002",
  "linkId": "bbbbbbbb-bbbb-4bbb-8bbb-000000000002",
  "correctedAt": "2026-12-05T08:20:00Z"
}
```

管理员通过 `GET /api/v1/reports/{reportId}/link-history?page=1&size=20` 按 `validFrom, linkId` 升序回查关联；`page` 默认 1 且须大于 0，`size` 默认 20、范围 1–100。必须拥有上报发生校区和全部历史事件校区的授权，否则 `404`。响应为 `{"reportId":"…","page":1,"size":20,"total":2,"items":[{"linkId":"…","incidentId":"…","campusId":"…","validFrom":"2026-12-05T08:00:00Z","validTo":"2026-12-05T08:20:00Z","operatorId":"…","reason":"原受理理由"},{"linkId":"…","incidentId":"…","campusId":"…","validFrom":"2026-12-05T08:20:00Z","validTo":null,"operatorId":"…","reason":"现场核实为东门"}]}`。当前关联的 `validTo` 为 `null`。

师生仍通过既有 `GET /api/v1/reports/{reportId}/progress` 查看本人当前关联的事件摘要，不返回历史中其他人的资料。错误响应示例：

```json
{"code":"VERSION_CONFLICT","message":"上报归属已变化，请刷新后重试","traceId":"8f2b1c4d-5e6f-4a7b-9c8d-0123456789ab"}
```
