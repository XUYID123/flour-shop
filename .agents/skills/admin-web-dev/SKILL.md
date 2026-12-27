---
name: admin-web-dev
description: >-
  Guides merchant PC admin web development in flour-shop/admin-web using Vue 3,
  TypeScript, Vite, Element Plus, Pinia, and Vue Router. Activate when adding or
  modifying admin-web pages, API clients, stores, types, printing, or CSV export.
  Do NOT activate for pure Java backend, miniapp, SQL, Redis, or RocketMQ tasks.
---

# 商家 PC Web 管理端规范（`flour-shop/admin-web`）

## 1. 技术栈与目录边界（以 `admin-web/package.json` 为准）

- **技术栈**：Vue 3 + TypeScript + Vite 6 + Element Plus + Pinia + Vue Router 4。
- **目录约定**：
  - `src/utils/request.ts`：唯一 HTTP 请求封装，自动注入 `Authorization: Bearer <token>` 与 `X-Trace-Id`，支持 `401` 单飞 Refresh Token 轮换与 `Result<T>` 统一解包。
  - `src/utils/format.ts`：金额 `fen` ↔ `yuan` **整数换算**（禁止用浮点数累加金额）、重量 `gram` → `kg`、状态与客户等级格式化。
  - `src/utils/csv.ts`：UTF-8 BOM CSV 导出，必须对 `= + - @` 开头的单元格做前置 `'` 转义防 Excel 公式注入。
  - `src/api/index.ts`：按后端域分组封装 `/api/v1/admin/**` 与 `/api/v1/auth/me`，页面禁止直接 `fetch`。
  - `src/stores/auth.ts`：登录成功后必须调用 `GET /api/v1/auth/me` 校验具备管理权限；普通买家账号禁止进入后台路由。
  - `src/views/`：业务视图（经营概览、订单与发货打单、商品与等级价、库存与临期批次、客户等级、秒杀活动）。

## 2. 安全与一致性约束

- 写接口幂等键（发货、批次入库）统一调用 `createIdempotencyKey()` 并在同一次重试中复用原键。
- 上下架操作必须携带商品当前 `version`（乐观锁 CAS），防止多人同时操作覆盖。
- 打印送货单仅使用 `@media print` 与 `.no-print` 类隐藏导航栏，严禁注入未转义 HTML。
- 严禁在前端保存或提交任何服务端密钥、DB 密码或 `AppSecret`。

## 3. 质量门禁命令（`admin-web/`）

- 类型检查：`npm run type-check`（`vue-tsc --noEmit`）
- 生产构建：`npm run build`（`vite build`）
- 每次新增/修改页面、`src/api/` 或 `src/types/` 后，必须双命令退出码 `0`。
