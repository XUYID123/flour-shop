---
name: redis-cache-concurrency
description: >-
  Guides Redis caching, SafeCacheTemplate/Redisson locking, short-window
  idempotency, and seckill Lua quota deduction/compensation in flour-shop.
  Activate when adding or modifying Redis keys, TTLs, cache invalidation,
  rate limiting, or Lua scripts. Do NOT activate for pure SQL or RocketMQ tasks.
---

# redis-cache-concurrency

## 1. 适用场景
- 新增或修改商品详情缓存、购物车旁路缓存、RBAC 权限缓存与事务后失效待办。
- 新增或修改 `@Idempotent` 短窗口防重、登录 Refresh Token 会话或防刷滑动窗口。
- 迁入或调整秒杀 Lua 脚本（`seckill-deduct.lua` / `seckill-release.lua`）与失败补偿任务。
- 不适用于纯 MySQL 表结构调整或纯接口 DTO 修改。

## 2. 输入条件
- 读取目标模块的缓存封装、Lua 脚本及 `application.yml` 中的 Redis 配置。
- 确认对应的 MySQL 事实源表与事务提交时机。

## 3. 专业知识与设计原则
- **MySQL 为权威事实源**：缓存可重建；写操作必须先提交 MySQL，在 `afterCommit` 删除缓存，并用同事务登记的失效待办表兜底重试。
- **三防策略**：合法性校验 + 短空缓存防穿透；受限单键回填锁 + 加载令牌防击穿与旧值回填污染；随机抖动 TTL 防雪崩。
- **降级与安全策略区分**：可回源业务缓存（商品/购物车）在 Redis 故障时有界降级回源 MySQL；安全与配额状态（防刷、Refresh Token、秒杀预扣）遵循 **fail-closed** 返回 503，绝不放行未校验流量。
- **秒杀双写一致性**：
  - Lua 脚本在单线程内原子完成预热校验、每用户限购与余量扣减；
  - 扣减 Redis 后写 MySQL 异常时，**必须先按幂等键反查 MySQL**，确认未落库才调用 `release` 回补，防止假失败超卖；
  - `release` 使用 `SET NX EX` 幂等占位，确保重复补偿不虚增库存。

## 4. 标准执行流程
1. 明确每个新 Key 的命名规范（含版本前缀与 Hash Tag）、数据结构、预估大小、TTL（含抖动）与序列化格式。
2. 明确缓存失效路径（`afterCommit` 删除 + 失效待办表）或补偿路径（终态扫描 + 幂等回补）。
3. 编写代码/Lua 脚本，确保 Redis 异常被捕获并按业务类型走降级或 fail-closed。
4. 编写覆盖穿透、并发回填/失效、限购/售罄、幂等回补与 Redis 故障的测试。

## 5. 风险检查
- 是否在未提交的 MySQL 事务内直接写入/预热 Redis（导致回滚留下脏 Key）？
- 是否存在异常 catch 未反查 DB 就回补 Redis 导致的超卖风险？
- Key 是否缺少 TTL 导致内存无限增长，或存在大 Key？
- Cluster/Hash Tag 是否对齐，避免多 Key Lua 脚本跨 Slot 报错？

## 6. 验收标准
- Key/TTL/失效/降级方案清晰可追溯；
- 并发扣减不超卖、重复回补不虚增、Redis 故障符合预期策略；
- 对应单元测试或隔离 Redis 测试全部 `PASS`。

## 7. 交付要求
- 输出新增/变更的 Key 清单（Key 格式、TTL、失效/补偿机制、故障策略）及真实测试结果。

## 8. 参考资料
- [架构与包边界](../../../docs/architecture.md)
- [安全边界](../../../docs/security.md)
- [项目状态与已知缺陷](../../../PROJECT_STATUS.md)
