---
name: mysql-flyway-design
description: >-
  Guides MySQL 8.4 schema design, Flyway migrations, transaction boundaries,
  FEFO row locking, and unique-key idempotency in flour-shop. Activate when
  adding or modifying tables, SQL migrations, indexes, queries, or database
  transactions. Do NOT activate for pure Redis, RocketMQ, or non-DB refactors.
---

# mysql-flyway-design

## 1. 适用场景
- 新增或修改 `src/main/resources/db/migration/V<N>__*.sql` 迁移脚本。
- 设计或调整 MyBatis-Plus / JDBC 查询、索引、唯一约束、行锁、CAS 版本控制或事务边界。
- 迁入 `springcloud-demo` 的业务表（用户、商品、库存 FEFO、购物车、订单、支付）到单库 `flour_shop`。
- 不适用于纯文档修改、纯 Redis 键调整或纯单元测试编写。

## 2. 输入条件
- 读取目标业务包的 Service / Mapper / Repository 及已有 `src/main/resources/db/migration/` 迁移文件。
- 确认当前最高 Flyway 版本号，检查 [docs/architecture.md](../../../docs/architecture.md) 中的包归属边界。

## 3. 专业知识与设计原则
- **单库域隔离**：虽然物理上共用单库 `flour_shop`，但每个领域包只读写自己的表，禁止跨包写 SQL JOIN 或修改他域表。
- **确定性锁顺序（防死锁）**：
  - 库存 FEFO：先按 `sku_id` 升序锁 SKU 汇总行，再按 `(expire_date, batch_id)` 锁可售批次；
  - 购物车：统一通过 `cart_owner(user_id)` 行锁串行化同用户变更；
  - 订单/支付：按 `order_no` 锁定主行或控制行。
- **持久幂等**：以业务唯一键（`uk_user_idem`、`order_no`、`uk_cancel_order`、`event_id`）保证最终唯一性，不依赖纯内存或短 TTL 缓存做持久幂等。
- **事务边界**：统一使用 `READ_COMMITTED`（多表只读快照按需用 `REPEATABLE_READ`）；**事务内禁止调用外部 HTTP/RPC 或慢网络 I/O**。
- **迁移不可变**：绝不修改已执行迁移文件的内容；演进遵循“扩展 → 兼容 → 回填 → 清理”。

## 4. 标准执行流程
1. 核对当前 `db/migration/` 最新版本号，规划下一个递增版本 `V<N>__<clear_description>.sql`。
2. 明确每张表的主键、业务唯一键、外键/逻辑归属、查询索引（含游标分页或定时扫描索引）与 `DATETIME(3)` / `utf8mb4` 规范。
3. 梳理写入事务的加锁顺序、版本号 CAS 条件以及失败回滚行为。
4. 编写迁移 SQL 与对应的 Mapper/Repository，将业务写、幂等记录、缓存失效待办或 `rocketmq_outbox` 纳入同一事务。
5. 运行 Flyway 空库迁移验证与关键查询/并发/回滚测试。

## 5. 风险检查
- 是否存在大事务或事务内嵌套外部 HTTP/Redis 慢调用？
- 多行更新是否按固定顺序加锁，避免并发死锁？
- 是否缺少索引导致定时扫描（过期订单、卡单重发、待补偿记录、缓存失效待办）全表扫描？
- 是否误改了历史 Flyway 文件导致校验和失败？

## 6. 验收标准
- Flyway 从空库可一次性完整迁移无报错；
- 唯一键冲突、库存不足整体回滚、并发抢占不超卖均有测试覆盖；
- `mvn -B -o test` 退出码 `0`。

## 7. 交付要求
- 列出新增迁移文件路径、涉及表与索引、锁顺序及事务边界；
- 附上真实命令输出与未验证范围（如未启动真实 MySQL 时明确标注 `UNVERIFIED`）。

## 8. 参考资料
- [架构与包边界](../../../docs/architecture.md)
- [基础消息表迁移 V1](../../../src/main/resources/db/migration/V1__init_messaging_tables.sql)
- [ADR-0001](../../../docs/adr/0001-modular-monolith.md)
