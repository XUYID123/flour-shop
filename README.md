# flour-shop · 面粉商城模块化单体后端

基于 `springcloud-demo` 重构的单库、单进程 Spring Boot 模块化单体后端，保留完整面粉商城业务（用户认证/地址、商品/SKU/缓存、库存批次 FEFO、购物车、结算报价、下单/双链路/秒杀/履约、支付/关单/退款）及 **MySQL + Redis + RocketMQ** 基础设施，去掉微服务多进程、Gateway 独立进程、Nacos、Feign 与服务间内部 JWT，面向真实商用与微信小程序接入。

## 技术栈（以 `pom.xml` 为准）

- **核心框架**：Java 17、Maven、Spring Boot `4.0.9`（Web MVC、Validation、Jackson2、AspectJ、Scheduling）
- **数据层**：单库 MySQL `8.4` + Flyway + MyBatis-Plus `3.5.18`（兼容 MyBatis XML 与 Spring `JdbcClient`/`JdbcTemplate`）
- **缓存与并发**：Redis `8.2` + Redisson `3.52.0` + Resilience4j `2.1.0`
- **可靠消息**：Apache RocketMQ Java Client `5.2.2`（按 `FLOUR_ROCKETMQ_ENABLED` 开关启用，复用同库 `rocketmq_outbox` / `rocketmq_inbox`）
- **认证加密**：JJWT `0.12.7` + Spring Security Crypto（BCrypt）

## 模块目录结构

```text
flour-shop/
├── pom.xml                                # 单体 Maven 配置
├── compose.yaml                           # 本地开发单 MySQL + 单 Redis
├── .env.example                           # 环境变量示例（真实密码勿入库）
├── AGENTS.md                              # Agent 工程入口、硬不变量与任务路由
├── PROJECT_STATUS.md                      # 真实模块迁入进度与验证证据
├── SESSION_HANDOFF.md                     # 跨会话检查点
├── docs/                                  # 架构、安全边界与 ADR
├── .agents/skills/                        # 4 个按需加载的领域专项 Skills
└── src/
    ├── main/java/com/dong/flourshop/
    │   ├── FlourShopApplication.java      # 启动入口
    │   ├── common/                        # 统一响应、异常、Trace、BizLog、幂等
    │   ├── infrastructure/                # Redis 缓存模板、RocketMQ Outbox/Inbox、JWT/RBAC 拦截
    │   ├── user/                          # 用户、认证（含微信登录扩展点）、RBAC、收货地址
    │   ├── product/                       # 分类、SPU/SKU、上下架、商品缓存、CRM 目录
    │   ├── inventory/                     # 批次入库、FEFO 预占/确认/释放
    │   ├── cart/                          # 购物车、旁路缓存、订单扣减
    │   ├── order/                         # 结算报价、下单、同步/异步预占、秒杀、履约
    │   └── pay/                           # 支付控制、Mock/微信支付渠道、关单、退款
    └── main/resources/
        ├── application.yml                # 环境驱动配置
        └── db/migration/                  # 单库递增 Flyway SQL 迁移
```

## 快速启动与验证

1. 复制 `.env.example` 为 `.env`（已被 `.gitignore` 忽略）并填写本地开发口令。
2. 启动本地 MySQL 与 Redis：
   ```powershell
   docker compose up -d
   ```
3. 运行编译与单元测试：
   ```powershell
   mvn -B -o test
   ```

当前模块迁入进度、已知风险与下一步计划见 [PROJECT_STATUS.md](PROJECT_STATUS.md)。
