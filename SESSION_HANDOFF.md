# 会话交接（SESSION_HANDOFF）

- **更新时间**：2026-12-27
- **当前活跃任务**：按照 `docs/roadmap.md` 推进全部演进阶段（原 `springcloud-demo` 只读参考、零修改）。
- **当前状态**：`ALL_ROADMAP_STAGES_COMPLETE`（后端 Batch 1–6 + Roadmap Stage 1 / 2 / 3.1 / 3.2 / 4.1 / 4.2 / 4.3 全部完成并通过离线验证）

## 已完成里程碑
1. **后端 Batch 1–6**：8 个领域包、零循环依赖、`V1`–`V6` 迁移、修复原 5 项 P0/P1 缺陷。
2. **Stage 1（`miniapp/` 最小骨架）**：初始化 uni-app + Vue 3 + TypeScript + Pinia + Sass `1.78.0` 工程及 `src/utils/request.ts` 统一封装。
3. **Stage 2（Agent Harness `UPGRADE`）**：新增 `.agents/skills/uniapp-miniapp-dev/SKILL.md`，增量更新 `AGENTS.md`（`8,061` B，11 条相对链接全有效，5 个 Skill frontmatter 合法）。
4. **Stage 3.1 & 3.2（小程序 MVP 业务页面）**：完成 8 个业务页面（登录/注册/微信登录入口、商品首页/分类/搜索/排序/分页、商品详情/SKU 加购、购物车、收货地址 CRUD、结算报价与幂等下单、订单列表、订单详情/多渠道支付/取消/确认收货），`type-check` 与 `build:mp-weixin` 均退出码 `0`。
5. **Stage 4.1（后端微信登录）**：`V7__add_wechat_identity.sql` + `user.wechat.*`（事务外 `code2session` + dev/test Mock + 短事务建号绑定 `USER` 角色 + 复用双 Token/RBAC），`WechatAuthServiceTests` 2/2 通过。
6. **Stage 4.2（后端微信支付 V3 + 对公/月结）**：`V8__extend_pay_and_offline_settlement.sql` + `WechatPayV3Codec`（RSA-SHA256 验签 + 5 分钟时间窗 + AEAD_AES_256_GCM 解密 + JSAPI `paySign`）+ `CORPORATE_TRANSFER` / `MONTHLY_CREDIT` + `AWAITING_OFFLINE_CONFIRM` 状态机 + 管理员确认收款接口，`WechatPayV3Tests` 2/2 通过。
7. **Stage 4.3（批发定价增强）**：`V9__add_customer_tier_and_sku_tier_prices.sql` + `CustomerTierProvider` / `UserTierService` + `SkuTierPriceRepository` + `JwtRbacFilter` 白名单可选解析身份 + `ProductCacheKeys` 等级分片隔离与同槽全键失效 + `CheckoutQuoteService` 强校验等级价，`TieredPricingTests` 2/2 通过。
8. **顺手修复原 P2**：拆分 `application.yml` 中 `order-read-own` 的 `GET` 只读规则与独立的 `order-receipt-own`（`POST /api/v1/orders/{orderNo}/receipt`）。

## 下一步建议（真实环境联调与商用上线）
1. 启动本地 MySQL 8.4 / Redis 8.2 / RocketMQ 5.x，验证 Flyway `V1`–`V9` 空库顺序迁移与完整 Spring Boot 上下文启动。
2. 在微信开发者工具中导入 `miniapp/dist/build/mp-weixin`，配置测试 `AppID` 与本地后端地址完成端到端 UI 联调。
3. 接入真实微信支付 V3 远程 `POST /v3/pay/transactions/jsapi`（在 DB 事务外调用获取 `prepay_id`）及 `Wechatpay-Serial` 多平台证书轮换。
4. 若生产开启 `FLOUR_HIDE_PRICE_WHEN_ANON=true`，建议同步将匿名列表 `PRICE_ASC/DESC` 排序回退为 `DEFAULT` 防止价格顺序推断。

## 环境备注
- 本地无全局 `mvn` 命令，执行 Maven 时请使用 `C:\Users\xuyidong\.m2\wrapper\dists\apache-maven-3.9.11-bin\6mqf5t809d9geo83kj4ttckcbc\apache-maven-3.9.11\bin\mvn.cmd`。
- `miniapp/` 已安装 `sass@1.78.0` 以兼容 Vite `5.2.8`。
