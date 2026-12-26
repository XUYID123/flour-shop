---
name: uniapp-miniapp-dev
description: >-
  Guides WeChat Mini Program development in flour-shop/miniapp using uni-app,
  Vue 3, TypeScript, Pinia, and Sass. Activate when adding or modifying miniapp
  pages, API clients, stores, types, styling, or uni-app configuration. Do NOT
  activate for pure Java backend, SQL, Redis, or RocketMQ tasks.
---

# uni-app 小程序工程规范（`flour-shop/miniapp`）

## 1. 技术栈与目录边界（以 `miniapp/package.json` 为准）

- **框架**：uni-app（Vue 3 `3.4.21`、`@dcloudio/vite-plugin-uni` `3.0.0-alpha-*`）、Vite `5.2.8`、TypeScript `5.5.4`、Pinia `2.1.7`、Sass `1.78.0`（Vite 5 兼容版本，禁止升级到不兼容 `render` 的版本导致 CSS 编译报错）。
- **目录约定**：
  - `src/config/env.ts`：统一读取 `VITE_API_BASE_URL` / `VITE_API_TIMEOUT_MS`，禁止在页面或 API 中硬编码后端域名。
  - `src/types/`：与后端 VO/DTO 严格对齐的 TypeScript 类型（ID 字段一律 `string`，金额单位一律**分** `fen`，重量单位一律**克** `gram`）。
  - `src/utils/request.ts`：唯一 HTTP 请求封装，自动注入 `X-Trace-Id` 与 `Authorization: Bearer <accessToken>`，处理 `Result<T>` 解包、一次 `Refresh Token` 原子轮换与统一 `ApiError` 提示。
  - `src/utils/storage.ts`：仅存储会话 Token 与非敏感用户信息，严禁存入密码或密钥。
  - `src/api/`：按后端领域拆分（`auth`、`product`、`cart`、`address`、`order`、`pay`），页面不直接调用 `uni.request`。
  - `src/stores/`：Pinia 状态管理（认证会话、购物车汇总等）。
  - `src/pages/`：业务页面，注册路径必须与 `src/pages.json` 严格一致。

## 2. 后端契约与安全约束

- **统一响应**：严格按后端 `Result<T>`（`code === 'OK'`、`message`、`data`、`traceId`）判定成功；禁止以 HTTP 200 替代业务成功判断。
- **幂等键**：所有后端要求 `Idempotency-Key` 的写接口（下单、取消、支付会话创建等）必须调用 `createIdempotencyKey()` 生成 `[A-Za-z0-9._:-]{16,128}` 并在同一次重试中复用原键。
- **防 IDOR 与敏感字段**：不向后端传递客户端伪造的 `userId`；不在前端保存 `AppSecret`、支付私钥、APIv3 密钥或 HMAC 密钥；不打印 `accessToken` / `refreshToken` / 完整手机号到控制台日志。
- **金额与重量展示**：展示层统一使用格式化工具将 `fen` 转为元（两位小数）、`gram` 转为 kg，计算尽量在整数 `fen` 上完成避免浮点精度误差。
- **微信小程序兼容**：样式使用 `rpx` 与标准 flex 布局，避免依赖浏览器专属 DOM API（`window`/`document`/`localStorage`）；`onLoad`/`onShow` 等生命周期优先从 `@dcloudio/uni-app` 导入。

## 3. 质量门禁命令（`miniapp/`）

- TypeScript 静态类型检查：`npm run type-check`（`vue-tsc --noEmit`）
- 微信小程序构建：`npm run build:mp-weixin`（`uni build -p mp-weixin`）
- 每次新增/修改页面、`src/api/` 或 `src/types/` 后，必须双命令通过（退出码 `0`）。
