---
name: java-code-review
description: >-
  Performs structured P0-P3 defensive code reviews for flour-shop Java changes
  before delivery or on explicit review requests. Activate for R9 Code Review
  or pre-delivery self-review of medium/high-risk changes. Do NOT modify source
  files during read-only reviews.
---

# java-code-review

## 1. 适用场景
- 用户明确要求审查代码、链路或差异（路由 R9，严格只读，不擅自改代码）。
- R5 功能开发/模块迁入涉及并发、资金、权限、迁移或消息时的交付前自审。
- 不适用于纯概念问答或简单文档拼写修改。

## 2. 输入条件
- 读取目标差异（`git diff` / 新增文件）、主调用链、SQL 迁移与对应测试用例。
- 对照 [AGENTS.md](../../../AGENTS.md)、[docs/architecture.md](../../../docs/architecture.md) 与 [docs/security.md](../../../docs/security.md)。

## 3. 专业知识与设计原则
- **基于代码事实**：每条问题必须给出真实文件路径与行号，禁止空泛建议。
- **严重度分级**：
  - `P0`：资金/库存一致性破坏、超卖、卡单无法自愈、越权/安全漏洞、编译/启动阻断；
  - `P1`：并发竞态、长事务连接耗尽、幂等缺口、故障恢复失效；
  - `P2`：边界校验缺失、开关耦合、慢查询/缺索引、契约不一致；
  - `P3`：可维护性、日志语义、代码整洁度建议。

## 4. 标准执行流程
1. 检查包边界与复用：是否出现跨领域直连表、循环依赖或重复造 `Result`/异常/缓存/幂等轮子。
2. 检查事务与并发：事务内是否有外部 I/O、行锁顺序是否一致、状态机迁移是否有条件更新守卫。
3. 检查安全与输入：是否从验签主体取 `userId` 防 IDOR、DTO 校验是否完整、日志/响应是否泄露敏感字段。
4. 检查缓存与消息：缓存失效/降级、Outbox/Inbox 边界、错误分类重试与死信/补偿是否闭环。
5. 核对测试与真实命令结果，列出未覆盖的高风险场景。

## 5. 风险检查
- 是否把计划中的测试当成已执行结果？
- 是否遗漏对原 `springcloud-demo` 已识别的 5 项 P0/P1 缺陷的回归检查？

## 6. 验收标准
- 按 P0–P3 清晰列出每项问题的位置、触发条件、影响、修复方向；
- 明确标注本次审查是静态审查还是伴随真实测试执行，并列出测试覆盖缺口。

## 7. 交付要求
- 严格遵循只读边界（R9 下禁止修改源码）；高风险交付前所有 P0 必须清零并复验。

## 8. 参考资料
- [工程约束与任务路由](../../../AGENTS.md)
- [安全边界](../../../docs/security.md)
- [项目状态与已知缺陷](../../../PROJECT_STATUS.md)
