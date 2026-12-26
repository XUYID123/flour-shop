# 项目状态（PROJECT_STATUS）

- **当前阶段**：Roadmap 全部阶段（Stage 1–4.3）完成并推送 GitHub，**已完成真实 MySQL 8.4 + Redis 8.2 容器集成验证**（Flyway `V1`–`V9` 空库迁移、Spring Boot 完整启动、端到端 HTTP 闭环验证及 7 处真实装配/配置缺陷修复）
- **最后更新**：2026-12-27
- **证据来源**：`pom.xml`、`application.yml`、`V1`–`V9` 迁移、`src/main/java/com/dong/flourshop/` 全部 8 个领域包（192 个主源码文件、21 个测试文件）、`miniapp/`（8 个业务页面 + API 层 + Pinia Store）及真实 Maven / npm 构建测试输出

## 模块与 Roadmap 阶段状态总览

| 阶段 / 模块 | 状态 | 校验状态 | 真实证据与说明 |
|---|---|---|---|
| 后端 Batch 1–6（`common`/`infrastructure`/`user`/`product`/`inventory`/`cart`/`order`/`pay`） | 已完成 | `PASS` | 单库模块化单体 + 零循环依赖（静态 import 校验通过）+ `V1`–`V6` 迁移 |
| **Stage 1**：`miniapp/` 最小骨架（uni-app + Vue 3 + TS） | 已完成 | `PASS` | `package.json`、`vite.config.ts`、`tsconfig.json`、`manifest.json`、`pages.json`、`utils/request.ts`（JWT + Refresh 轮换 + `X-Trace-Id` + `Result<T>` 解包）；`sass@1.78.0` 适配 Vite 5 |
| **Stage 2**：Agent Harness 增量升级（`UPGRADE` 模式） | 已完成 | `PASS` | 新增 [.agents/skills/uniapp-miniapp-dev/SKILL.md](.agents/skills/uniapp-miniapp-dev/SKILL.md)，增量更新 [AGENTS.md](AGENTS.md)（`8,061` B < 24 KB，11 条相对链接全过，5 个 Skill YAML frontmatter 全合法） |
| **Stage 3.1**：小程序登录 + 逛商品闭环 | 已完成 | `PASS` | `pages/login/index.vue`（账号登录/注册/微信一键登录入口）、`pages/index/index.vue`（分类/关键词/排序/分页/价格隐藏兼容）、`pages/product/detail.vue`（规格/SKU 选择/加购） |
| **Stage 3.2**：小程序购物车 + 地址 + 下单 + 订单支付闭环 | 已完成 | `PASS` | `pages/cart/index.vue`、`pages/address/list.vue`、`pages/order/checkout.vue`（报价+运费+幂等键下单）、`pages/order/list.vue`、`pages/order/detail.vue`（支持 `WECHAT_JSAPI`/`CORPORATE_TRANSFER`/`MONTHLY_CREDIT`/`MOCK` 支付、取消、确认收货）；`vue-tsc` + `uni build -p mp-weixin` 双通过 |
| **Stage 4.1**：后端微信小程序登录（`user`） | 已完成 | `PASS` | `V7__add_wechat_identity.sql`、`user.wechat.*`（事务外 `WechatAuthClient`、dev/test `MockWechatAuthClient`、短事务建号与默认 `USER` 角色绑定、复用双 Token & RBAC）；`WechatAuthServiceTests`（2/2）通过 |
| **Stage 4.2**：后端微信支付 V3 + 对公转账/月结（`pay` & `order`） | 已完成 | `PASS` | `V8__extend_pay_and_offline_settlement.sql`（含 `payment:confirm` 权限）、`WechatPayV3Codec`（RSA-SHA256 验签 + 5 分钟时间窗 + AEAD_AES_256_GCM 解密 + JSAPI `paySign`）、`POST /callbacks/payments/WECHAT_JSAPI`、`POST /api/v1/admin/orders/{orderNo}/offline-payment-confirm`、订单状态机支持 `AWAITING_OFFLINE_CONFIRM`；`WechatPayV3Tests`（2/2）通过 |
| **Stage 4.3**：面粉批发定价增强——登录后看价 & 客户等级价 | 已完成 | `PASS` | `V9__add_customer_tier_and_sku_tier_prices.sql`、`CustomerTierProvider` / `UserTierService`、`SkuTierPriceRepository`、`JwtRbacFilter` 白名单可选解析身份、`ProductCacheKeys` 按等级物理分片（`product:detail:{id}:{ANON|RETAIL|VIP|WHOLESALE}`）+ 同槽全键失效、`CheckoutQuoteService` 强校验等级价；`TieredPricingTests`（2/2）通过 |

## 原 `springcloud-demo` 5 项 P0/P1 缺陷修复状态

| 编号 | 原缺陷 | 修复位置 | 验证状态 |
|---|---|---|---|
| **P0 #1** | 秒杀消费端长事务嵌套 | `SeckillService.receive` 先只读 `inbox.isConsumed`、事务外 `prepareOutsideTx`、短事务 `inbox.consumeOnce` 仅落库与 Outbox、提交后 `reserveSeckillSynchronously` | `PASS`（`SeckillServiceTests`） |
| **P0 #2** | 支付 `doClose` 卡单兜底失效 | `PaymentService.doClose` 遇已 `CLOSED` 重发 `PAYMENT_CLOSED` 回执自愈（已 `PAID` 且含 `txn`/`paidAt` 时补发 `PAYMENT_SUCCEEDED`） | `PASS`（`PaymentServiceTests`） |
| **P1 #3** | 秒杀无效地址/下架商品误判重试 | `SeckillService.prepareOutsideTx` 区分确定性业务错误（标 `FAILED` 并补偿 Redis）与瞬时依赖错误（抛给 Broker 重试） | `PASS`（`SeckillServiceTests`） |
| **P1 #4** | 秒杀 `submit` 假失败超卖窗口 | `SeckillService.submit` 写入异常后先反查 MySQL `orderNo` 与 `(userId, idempotencyKey)`；查到已落库或反查本身失败均禁止释放 Redis | `PASS`（`SeckillServiceTests`） |
| **P1 #5** | 支付 `markCloseRequested` 覆盖时间戳与污染 `PAID` | `PaymentStore.markCloseRequested` 增加 `WHERE order_no = ? AND state = 'OPEN' AND close_requested = FALSE`；`doClose` 对 `PAID` 不再调用 | `PASS`（`PaymentServiceTests`） |

## 本轮代码审查发现（`java-code-review`）

- **已顺手修复（原 P2）**：拆分 `application.yml` 中 `order-read-own` 为 `GET` 只读规则与独立的 `POST /api/v1/orders/{orderNo}/receipt`（`order-receipt-own`）。
- **新增 P2（真实商用上线前建议加固，不阻断当前交付）**：
  1. `ProductQueryService.list(...)` 在 `hidePriceWhenAnonymous=true` 且匿名传入 `sort=PRICE_ASC/DESC` 时，SQL 排序仍按基础价格排列（存在相对价格顺序推断风险，商用开启匿名隐价时建议强制回退 `DEFAULT` 排序）；
  2. `WechatPayV3Codec` 当前校验单一配置的平台公钥，真实商户切换多平台证书轮换时建议补充 `Wechatpay-Serial` 序列号匹配与多证书加载；
  3. `PaymentService.create` 中 `WECHAT_JSAPI` 分支已完成本地会话与 `paySign` 签名器，真实微信下单仍需接入事务外远程 `POST /v3/pay/transactions/jsapi` 获取 `prepay_id`。
- **P3（既有非致命警告）**：`CartCache.java:180` varargs 警告与 `SafeCacheTemplateTests.java` unchecked 提示。

## 真实 MySQL 8.4 + Redis 8.2 集成验证（已完成并修复 7 处真实缺陷）

### 修复的真实缺陷
1. `compose.yaml`：Redis 健康检查 `$$FLOUR_REDIS_PASSWORD` 在容器内未注入导致持续 `unhealthy`，补充 `environment.REDISCLI_AUTH` 并简化为 `redis-cli ping`；
2. `application.yml`：`order-create-own` 中 `/api/v1/orders/{orderNo}/cancellations` 未加引号触发 SnakeYAML 启动解析错误；
3. `CartCache` / `ProductDetailCache` / `ProductCacheInvalidationWorker` / `SeckillRedisStock` / `AuthService` / `PermissionCacheInvalidator`：多构造器 Spring Bean 缺少 `@Autowired` 导致启动报 `No default constructor found`；
4. `MessagingConfiguration`：用户配置类上的 `@ConditionalOnBean({DataSource, PlatformTransactionManager})` 在 `DataSourceAutoConfiguration` 前求值，导致 `JdbcMessageOutbox`/`JdbcMessageInbox` 未注册；
5. `RefreshTokenStore` / `AuthService` / `AuthController` / `PaymentService` / `PaymentController` / `MockPaymentEventController`：移除存在启动顺序竞态的 `@ConditionalOnBean`，改由配置属性/表达式直控；
6. `miniapp/src/utils/trace.ts` & `miniapp/src/api/cart.ts`：对齐后端 `CartRequestId` 严格校验，将加购 `requestId` 改为标准 36 位 **UUID v7**（48 位毫秒时间戳 + version 7 + variant 2）。

### 端到端 HTTP 联调结果（`127.0.0.1:18080`）
- **Flyway 空库迁移**：`V1`–`V9` 全部一次性应用成功（`Execution time: 1.500 s`，`flyway_schema_history` 全部 `success=1`）；
- **全流程链路**：
  - 注册买家/管理员并授权 `ADMIN` → 管理员/买家 RS256 双 Token 登录（`200`）
  - 建分类 → 建商品 → 建 SKU → 上架 → FEFO 批次入库（`WH-SH-01`，`201`）→ 建收货地址（`310115`，`201`）
  - 加购（`POST /api/v1/cart/items/{skuId}/adjustments`，UUID v7，`200`，`qty=2`）→ 报价（`goods=7000, freight=1000, payable=8000`，`200`）
  - 下单同步预占（`201`，`orderStatus=UNPAID, inventoryStatus=RESERVED`）
  - Mock 支付会话与事件（`201`）→ 定时 HMAC-SHA256 回调自动将 `payment_session` 推进为 `SUCCEEDED`，并在 `rocketmq_outbox` 同事务写入 `shop-payment-results-v1 / PaymentSucceeded / PENDING`
  - *注：因本地 `compose.yaml` 不含 RocketMQ Broker（`FLOUR_ROCKETMQ_ENABLED=false`），联调脚本在此处显式以 SQL 模拟 MQ 中继将订单/预占推进至 `PAID`/`CONFIRMED`*
  - 发货（`POST /api/v1/admin/orders/{orderNo}/shipment`，`201`，`status=SHIPPED`，携带 FEFO 批次分配）→ 确认收货（`POST /api/v1/orders/{orderNo}/receipt`，`200`，`received=true`）。

## 最新验证证据

- **后端单元测试与编译**：
  - 命令：`mvn.cmd -B -o -f pom.xml test`（Maven 3.9.11，离线模式）
  - 退出码：`0`
  - 结果：`Tests run: 74, Failures: 0, Errors: 0, Skipped: 0`（192 个主源码文件、21 个测试文件、9 个 Flyway 迁移）
- **小程序类型检查与构建**（`miniapp/`）：
  - 命令：`npm run type-check` + `npm run build:mp-weixin`
  - 退出码：`0`（`type-check=0 build=0`，产出 `miniapp/dist/build/mp-weixin`）
- **真实容器基础设施**：`flour-shop-mysql`（`mysql:8.4`，`127.0.0.1:13306`）`healthy`、`flour-shop-redis`（`redis:8.2-alpine`，`127.0.0.1:16379`）`healthy`。

## 未验证范围与活跃风险

- **RocketMQ 5.x 真实 Broker 端到端链路未启动验证**：本次 `compose.yaml` 仅含 MySQL + Redis（`FLOUR_ROCKETMQ_ENABLED=false`），`PAYMENT_SUCCEEDED` 已实测可靠落入 `rocketmq_outbox`，但自动中继投递至 `order` / `inventory` 消费端仍需启动 RocketMQ Broker 后复验。
- **真实微信商户与真机联调未执行**：微信 `code2session` 生产调用、微信支付 V3 远程 `prepay_id` 下单、多平台证书轮换及微信开发者工具真机预览（需真实 `AppID`/`AppSecret`、商户号与已备案 HTTPS 域名）。
