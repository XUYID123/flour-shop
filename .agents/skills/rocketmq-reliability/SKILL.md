---
name: rocketmq-reliability
description: >-
  Guides RocketMQ 5.x producer/consumer implementation, transactional Outbox
  and Inbox deduplication, retry/DLQ handling, and replay safety in flour-shop.
  Activate when adding or modifying RocketMQ topics, tags, events, Outbox
  relays, or consumers. Do NOT activate for synchronous-only CRUD or pure CSS/UI.
---

# rocketmq-reliability

## 1. 适用场景
- 迁入或修改 `infrastructure` 中的 `RocketMqTransport`、`JdbcMessageOutbox`、`JdbcMessageInbox` 与 Outbox Worker。
- 新增或修改业务 Topic/Tag 契约（库存预占/释放/确认、支付关单/收款/退款、秒杀异步建单）。
- 排查消息积压、重复消费、卡单重发与死信队列（DLQ）受控重放。
- 不适用于纯同步本地方法调用或纯静态文档调整。

## 2. 输入条件
- 读取 `application.yml` 中的 `flour.rocketmq.*` 配置、`V1__init_messaging_tables.sql` 及相关生产/消费类。
- 核对消息事件契约（`eventId`、`aggregateId`、`schemaVersion`、`traceId`、`payload`）。

## 3. 专业知识与设计原则
- **Outbox 原子投递**：业务写与 `rocketmq_outbox` 入队必须在同一本地事务提交；重投必须复用原 `event_id`（UUID）。
- **Inbox 同事务去重**：消费者通过 `rocketmq_inbox(consumer_group, event_id)` 与同库业务写在同一事务提交后才 ACK。
- **严格禁止在 Inbox 事务内嵌套外部 HTTP/RPC 或长耗时调用**：先做只读校验与外部查询，再进短事务落库；事务提交后再执行后续同步调用或补偿。
- **错误分类与重试边界**：区分确定性业务错误（直接落终态并触发补偿，不抛异常）与瞬时依赖错误（抛出由 Broker 退避重试）；禁止把 404/参数错误当瞬时故障无限重试进 DLQ。
- **幂等与回执自愈**：支付关单重发（`resendClose`）到达已 `CLOSED`/`PAID` 状态时，必须补发对应结果回执，确保上游 `CLOSING` 卡单可自愈。

## 4. 标准执行流程
1. 明确 Topic、Tag、ConsumerGroup、事件结构与版本兼容策略。
2. 确认生产端在同一 DB 事务内写业务状态与 Outbox；确认消费端事务范围仅覆盖 Inbox 去重与本地状态变更。
3. 核对乱序到达与重复投递处理（状态机守卫 + 墓碑机制 + 唯一键）。
4. 编写单测/隔离测试覆盖正常投递、重复事件、乱序事件、确定性失败与卡单重发自愈。

## 5. 风险检查
- `JdbcMessageInbox.consumeOnce` 回调内是否误包了外部 HTTP 调用或嵌套长事务？
- 重复消息到达已终态聚合根时，是否既不重复扣减/释放，又能按需回执修复卡单？
- 消费日志是否关联了 `orderNo`、`eventId`、`tag`、`traceId` 且未泄露敏感正文或凭据？
- 后台 `@Scheduled` 补偿/清理任务是否与 `flour.rocketmq.enabled` 开关解耦？

## 6. 验收标准
- Outbox/Inbox 事务边界清晰，无长事务占连接隐患；
- 重复投递、乱序到达、失败补偿与回执重发均有测试覆盖且 `PASS`。

## 7. 交付要求
- 记录涉及的 Topic/Tag/Group、事件契约变化、幂等/补偿设计与真实测试证据（未连真实 Broker 时明确标注）。

## 8. 参考资料
- [V1 Outbox/Inbox 迁移](../../../src/main/resources/db/migration/V1__init_messaging_tables.sql)
- [架构与包边界](../../../docs/architecture.md)
- [ADR-0001](../../../docs/adr/0001-modular-monolith.md)
