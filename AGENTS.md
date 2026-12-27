# flour-shop 工程约束与 Agent 入口

`flour-shop` 是从 `springcloud-demo` 重构而来的**单库 Spring Boot 模块化单体面粉商城后端**（Java 17 / Spring Boot `4.0.9` / MySQL `8.4` + Flyway + MyBatis-Plus `3.5.18` / Redis `8.2` + Redisson `3.52.0` + Resilience4j `2.1.0` / RocketMQ `5.2.2` / JJWT `0.12.7`），配套 `miniapp/` **uni-app + Vue 3 + TypeScript 微信小程序** 与 `admin-web/` **Vue 3 + Element Plus 商家 PC 管理后台**。原微服务仓库 `springcloud-demo` 保持只读参考，**严禁修改原仓库**。

核心导航：[项目总览](README.md) · [项目状态](PROJECT_STATUS.md) · [会话交接](SESSION_HANDOFF.md) · [架构与包边界](docs/architecture.md) · [安全边界](docs/security.md) · [ADR-0001](docs/adr/0001-modular-monolith.md)。

---

## 一、7 步跨会话恢复协议

每次开启新会话或恢复中断任务时，按序执行：
1. 阅读本文件（`AGENTS.md`），必要时查阅 [README.md](README.md)。
2. 检查目标目录是否存在局部 `AGENTS.md` 或 `.agents/rules/`（当前仅根入口）。
3. 阅读 [PROJECT_STATUS.md](PROJECT_STATUS.md) 了解各模块真实迁入进度、已验证事实与活跃风险。
4. 若延续多会话任务，阅读 [SESSION_HANDOFF.md](SESSION_HANDOFF.md) 获取上一步检查点。
5. **代码优先核对事实**：检查 `pom.xml`、源码、迁移文件与实际测试结果；若文档与代码冲突，以代码为准并同步修正文档。
6. 按下方「任务路由表」识别当前用户请求意图、复杂度、风险与操作授权。
7. 从已核实的检查点安全继续，不重复已完成且已验证的工作，不假定未执行测试通过。

---

## 二、核心工程硬不变量

1. **模块化单体边界**：8 个后端领域包（`common`、`infrastructure`、`user`、`product`、`inventory`、`cart`、`order`、`pay`）**禁止循环依赖**；跨域读取/写入只能通过目标域的公开 Service/Facade 调用，**禁止跨包直接操作其他域的表或 Mapper/Repository**。前端 `miniapp/` 仅通过 HTTP/JSON 契约调用后端，严禁直接耦合服务端内部实现。
2. **复用优先、禁止重复造轮子**：统一响应 `Result`、类型化 `BusinessException`/`ErrorCode`、`GlobalExceptionHandler`、`TraceContext`、`@BizLog`、`@Idempotent`、`SafeCacheTemplate`、`JdbcMessageOutbox`/`JdbcMessageInbox` 均由 `common`/`infrastructure` 统一提供。
3. **事务与外部调用边界**：
   - 数据库写事务（`READ_COMMITTED`）内**严禁**执行任何外部 HTTP/RPC 调用（如微信接口、外部回调）或阻塞式慢网络 I/O；
   - `JdbcMessageInbox.consumeOnce` 事务内同样禁止嵌套外部 HTTP 调用，必须先查幂等/准备数据，再进短事务落库。
4. **单库 Flyway 迁移安全**：所有表结构变更均通过 `src/main/resources/db/migration/V<N>__*.sql` 递增演进；禁止修改已执行迁移的校验和，禁止未经确认的 `DROP`/`TRUNCATE`/破坏性改列。
5. **业务设计与中间件原则**：
   - **MySQL** 为唯一权威事实源（持久化、唯一键幂等、FEFO 批次锁、Outbox/Inbox）；
   - **Redis** 承担旁路缓存、防刷、Refresh Token、短窗口幂等与秒杀配额，必须写清 Key、TTL、失效与降级策略；
   - **RocketMQ** 按配置开关启用，可靠投递必须走同事务 `rocketmq_outbox` + 消费端同事务 `rocketmq_inbox` 去重。
6. **认证与数据安全**：所有用户写/查接口必须从验签后的主体取 `userId` 并校验资源归属（防 IDOR）；密钥/口令仅通过环境变量注入，严禁硬编码或写入日志。
7. **诚实验证红线**：禁止虚报 `PASS`；未执行的测试/集成场景必须明确列在「未验证范围」。

---

## 三、任务路由表（Task Router）

收到每条请求先分类意图与风险，**绝不对简单问答或只读审查套用重型开发流程**：

| 路由 | 意图 | 写权限 | 默认严谨度与最小动作 |
|---|---|---|---|
| **R1 Knowledge QA** | 概念、原理或方案对比 | 只读 | 直接回答（涉项目时引用真实代码/文档），**禁止改文件/跑构建** |
| **R2 Code Explanation** | 解释类、方法、SQL 或链路 | 只读 | 读真实代码与调用方，给出准确解释，**禁止改文件** |
| **R3 Bug Diagnosis** | 定位故障或分析报错 | 先只读 | 读日志/配置/代码并区分根因与推测；获明确授权前**禁止改代码** |
| **R4 Bug Fix** | 明确授权修复缺陷 | 写代码 | 定位根因 → 最小修复 → 针对性回归测试 → 输出真实测试证据 |
| **R5 Feature / Migration** | 新增业务或迁入原项目模块 | 写代码 | 核对契约 → 简短方案（含 DB/Redis/MQ/并发/安全评估）→ 实现 → 编译测试 → 审查与状态更新 |
| **R6 Performance** | 性能优化 | 写代码 | 先测基线瓶颈 → 按授权优化 → 复测前后对比 |
| **R7 Refactoring** | 结构调整（对外行为不变） | 写代码 | 锁定现有行为测试 → 增量重构 → 回归验证 |
| **R8 Architecture Design** | 架构设计或方案取舍 | 只读/文档 | 对比候选与权衡 → 起草 ADR/方案 → 获用户确认后再落地 |
| **R9 Code Review** | 审查代码、差异或链路 | 只读 | 加载 `java-code-review`，按 P0–P3 输出位置/触发/影响/修复与覆盖缺口，**禁止擅自改代码** |
| **R10 Testing** | 执行测试或验收 | 测试/运行 | 运行真实命令并按下方证据格式回报（含未验证项） |
| **R11 Documentation** | 编写或更新文档 | 仅文档 | 对照真实代码校对事实与链接，不把规划写成已实现 |
| **R12 Harness Maintenance** | 修改规则/Skill/门禁 | 仅 Harness | 调用全局 `agent-engineering-harness-generator` 的 `UPGRADE`/`MAINTAIN` 模式 |

**风险分级与高危确认**：
- **Low**：只读问答、局部文档、单文件无副作用小改；
- **Medium**：常规模块代码、普通配置与单测；
- **High**：认证/RBAC/支付回调、Flyway 迁移、库存并发锁、Redis/RocketMQ 一致性、跨模块契约、破坏性操作 → **执行前须做设计审查并在重大/不可逆变更前取得用户确认**。

---

## 四、按需加载专项 Skills

仅在触及对应领域时加载 `.agents/skills/<name>/SKILL.md`：
- [mysql-flyway-design](.agents/skills/mysql-flyway-design/SKILL.md)：新增/修改 MySQL 表、Flyway 迁移、索引、事务边界、FEFO 并发锁或唯一键幂等时加载。
- [redis-cache-concurrency](.agents/skills/redis-cache-concurrency/SKILL.md)：新增/修改 Redis 缓存、SafeCacheTemplate/Redisson 锁、短窗口防重或秒杀 Lua 扣减/补偿时加载。
- [rocketmq-reliability](.agents/skills/rocketmq-reliability/SKILL.md)：新增/修改 RocketMQ 5.x 生产消费、Topic/Tag 契约、Outbox/Inbox、重试或 DLQ 恢复时加载。
- [java-code-review](.agents/skills/java-code-review/SKILL.md)：执行 R9 代码审查，或 R5 高风险模块交付前自审时加载。
- [uniapp-miniapp-dev](.agents/skills/uniapp-miniapp-dev/SKILL.md)：新增/修改 `miniapp/` 页面、API 封装、Pinia 状态、类型或 uni-app 配置时加载。
- [admin-web-dev](.agents/skills/admin-web-dev/SKILL.md)：新增/修改 `admin-web/` 页面、API 封装、Pinia 状态、打印或 CSV 导出时加载。

---

## 五、质量门禁与真实证据格式

- **后端最小验证命令**（Windows 下若无全局 `mvn`，使用本地缓存的 Maven 3.9.11 或项目 Wrapper）：
  - 单元测试与编译：`mvn -B -o -f pom.xml test`
  - 针对性测试：`mvn -B -o -f pom.xml -Dtest=<TestClass> test`
- **小程序最小验证命令**（在 `miniapp/` 目录执行）：
  - 类型检查：`npm run type-check`
  - 微信小程序构建：`npm run build:mp-weixin`
- **商家 PC 管理端验证命令**（在 `admin-web/` 目录执行）：
  - 类型检查：`npm run type-check`
  - 生产构建：`npm run build`
- **标准状态枚举**：`PENDING` | `IN_PROGRESS` | `VERIFYING` | `PASS` | `FAILED` | `BLOCKED`
- **交付验证证据必须包含**：检查项、状态、真实执行命令、退出码、结果摘要（通过/失败/跳过数）及**未验证范围**。
- 模块状态变更或里程碑完成时，同步更新 [PROJECT_STATUS.md](PROJECT_STATUS.md)；多会话未完成工作更新 [SESSION_HANDOFF.md](SESSION_HANDOFF.md)。
