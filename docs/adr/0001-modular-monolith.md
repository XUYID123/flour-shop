# ADR-0001：从微服务重构为单库 Spring Boot 模块化单体（保留 MySQL + Redis + RocketMQ）

- **状态**：Accepted
- **日期**：2026-12-27
- **背景**：原仓库 `springcloud-demo` 验证了 7 个微服务、Gateway、Nacos、Sentinel、多库拆分与 RocketMQ 交易闭环。当前目标是面向真实面粉经销商用（后续接微信小程序），需要大幅降低部署资源（目标 2核4G 单机可稳跑）与运维排错成本，同时完整保留原有业务设计与 MySQL、Redis、RocketMQ 三类核心基础设施。

## 决策

1. **新开独立仓库 `flour-shop`**，`springcloud-demo` 保持零修改。
2. **合并为单进程、单 MySQL 库的 Spring Boot `4.0.9` 模块化单体**，通过 8 个清晰分包（`common`、`infrastructure`、`user`、`product`、`inventory`、`cart`、`order`、`pay`）维持领域隔离。
3. **保留三类中间件**：
   - **MySQL 8.4 + Flyway**：单库统一管理所有领域表与 `rocketmq_outbox`/`rocketmq_inbox`；
   - **Redis 8.2 + Redisson + Resilience4j**：保留商品详情缓存、购物车旁路缓存、短窗口防重与秒杀 Lua 预扣；
   - **RocketMQ 5.2.2**：按 `FLOUR_ROCKETMQ_ENABLED` 开关启用，保留异步预占、支付编排与秒杀异步建单削峰能力。
4. **移除多进程治理胶水**：去掉 WebFlux Gateway、Nacos、Sentinel 集群、OpenFeign 与服务间内部 JWT，将鉴权/RBAC/防刷下沉为单体 Servlet 过滤器。
5. **迁入时同步修复原双链路审查发现的 5 项缺陷**：
   - 拆出秒杀消费端 `JdbcMessageInbox` 事务内嵌套外部调用/同步预占；
   - 支付 `doClose` 在 MQ 重试遇已 `CLOSED`（或 `PAID`）时补发回执，恢复 V8 卡单兜底能力；
   - 秒杀消费端区分确定性业务错误（无效地址/下架 SKU）与瞬时故障，避免无限重试进 DLQ；
   - 秒杀 `submit` 在异常释放 Redis 前反查 MySQL 幂等记录，杜绝假失败超卖；
   - 支付 `ASYNC` 模式下仅在 `state='OPEN' AND close_requested=FALSE` 时写入 `close_requested_at`。

## 影响与权衡

- **收益**：部署内存需求由 8–16 GB 降至 2–4 GB；消除跨服务网络超时与多库对账成本；保留单库事务与 RocketMQ 异步削峰双路径。
- **代价**：各业务域共享同一数据库连接池与 JVM 进程，必须严格遵守包依赖边界与短事务纪律（禁止在事务内阻塞外部 I/O）。
- **验证方式**：按模块增量迁入后，每批均执行 `mvn -B -o test` 与隔离 MySQL/Redis/RocketMQ 回归测试。
