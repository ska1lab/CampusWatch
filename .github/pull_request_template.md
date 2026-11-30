## 1. 变更摘要
<!-- 一句话概括本 PR 做了什么，关联 Issue（如 Closes #12） -->

## 2. 受影响端
- [ ] `backend/`
- [ ] `web/`
- [ ] `mobile/`
- [ ] `docs/` / `.github/`

## 3. Before / After 行为变化
- **Before**：
- **After**：

## 4. 契约与文档同步
- [ ] 涉及跨端接口变更时，已先更新 `docs/contracts/`
- [ ] 涉及新增运行中子系统时，已更新 `docs/subsystems/README.md`
- [ ] 本次若有返工或踩坑，已按 3 行格式追加到 `LESSONS.md`

## 5. 已运行检查
<!-- 仅勾选实际在本机或 CI 运行并通过的命令 -->
- [ ] `backend`: `./mvnw -B test-compile` / `./mvnw -B test -DexcludedGroups=llm-eval`
- [ ] `web`: `pnpm oxlint . && pnpm eslint .`
- [ ] `web`: `pnpm type-check && pnpm test:unit -- --run && pnpm build`
- [ ] `mobile`: `pnpm type-check && pnpm build:h5 && pnpm build:mp-weixin`
- [ ] 真实模型评测（如适用）：`./mvnw -B test -Dgroups=llm-eval`

## 6. 未运行检查及原因
<!-- 明确列出未运行的检查项与原因（如：未真机验证微信小程序） -->
- 无 / ...

## 7. Review 自检
- [ ] 已逐项核对 PR 描述的宣称行为与实际 `git diff` 一致
- [ ] 无硬编码密钥、Token 或本地配置文件混入
