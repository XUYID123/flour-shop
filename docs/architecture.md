# 系统架构与模块边界

## 1. 架构形态

`flour-shop` 采用**单进程、单 MySQL 库、模块化单体**架构，完整保留 `springcloud-demo` 的业务模型与三类基础设施（MySQL、Redis、RocketMQ），剥离多进程微服务治理组件（WebFlux Gateway、Nacos、Sentinel 集群、OpenFeign、服务间内部 JWT）。

```text
Client (微信小程序 / PC 管理后台)
        │ HTTPS + JWT
        ▼
┌────────────────────────────────────────────────────────────────┐
│                  flour-shop (Spring Boot 4.0.9)                │
│  [Servlet Trace + AccessLog] -> [JWT + RBAC + 防刷 Filter]      │
│                                                                │
│   user ◄───┐       product ◄───┐       inventory ◄───┐         │
│            │                   │                     │         │
│            └─────── order ─────┴─────── cart         │         │
│                       │                              │         │
│                       ▼                              │         │
│                      pay ──── (Outbox / Local) ──────┘         │
│                                                                │
│  common (Result/ErrorCode/BizLog/Idempotent)                   │
│  infrastructure (SafeCacheTemplate / RocketMQ Outbox & Inbox)  │
└───────────────┬──────────────────────┬────────────────┬────────┘
                ▼                      ▼                ▼
           MySQL 8.4               Redis 8.2       RocketMQ 5.x
        (单库 flour_shop)       (缓存/防刷/秒杀)    (按配置开关启用)
```

## 2. 包依赖红线（单向无环）

- `common`：零业务依赖，仅提供 `Result`、`ErrorCode`、`BusinessException`、`GlobalExceptionHandler`、`TraceContext`、`@BizLog`、`@Idempotent` 等基础抽象。
- `infrastructure`：依赖 `common`，提供 `SafeCacheTemplate`、`RocketMqTransport`/`JdbcMessageOutbox`/`JdbcMessageInbox`、单体 JWT/RBAC 认证过滤器与防刷组件。
- 业务域允许的依赖方向（**只能调用目标域公开 Service/Facade，严禁跨包直连他域 Mapper/SQL 表**）：
  - `user` → `common`, `infrastructure`
  - `product` → `common`, `infrastructure`
  - `inventory` → `common`, `infrastructure`, `product`（仅读取 SKU 保质期元数据）
  - `cart` → `common`, `infrastructure`, `product`（读取 SKU 实时价格与可售性）
  - `order` → `common`, `infrastructure`, `user`（地址校验）, `product`（报价校验）, `inventory`（同步预占/批次查询）, `cart`（预占后扣减）, `pay`（同步关单）
  - `pay` → `common`, `infrastructure`, `order`（读取支付上下文，**避免与 `order` 形成构造循环依赖，通过独立接口/事件解耦**）

## 3. 从 `springcloud-demo` 到 `flour-shop` 的重构映射

| 原微服务组件 | 新单体落点 | 变化说明 |
|---|---|---|
| `shop-gateway` | `infrastructure.security`（Servlet Filter / Interceptor） | 去掉 WebFlux 网关与动态路由；保留 JWT 验签、RBAC 权限校验、Redis 滑动窗口防刷与 `X-Trace-Id` |
| `shop-common` + `shop-cache` + `shop-messaging` | `common` + `infrastructure` | 保留全部核心组件；移除 Nacos 规则客户端、Feign Trace 拦截器与跨服务内部 JWT |
| `shop-user` | `user` | 保留注册、双 Token、RBAC、地址簿；新增微信登录扩展口 |
| `shop-product` | `product` | 保留分类、SPU/SKU、版本 CAS 上下架、详情缓存失效与 CRM 目录快照 |
| `shop-inventory` | `inventory` | 保留批次入库、FEFO 预占/确认/释放；内部 HTTP 改为本地 Service 调用，保留异步 MQ 消费 |
| `shop-cart` | `cart` | 保留旁路缓存、增量幂等与订单扣减；去除跨服务签名 HTTP |
| `shop-order` | `order` | 保留结算报价、下单双链路（同步/异步预占）、秒杀 Lua + MQ 削峰、取消同步/异步关单与发货履约 |
| `shop-pay` | `pay` | 保留支付控制行、回调验签、SYNC/ASYNC 模拟渠道与全额退款；预留微信支付 V3 适配器 |

## 4. 请求主链路

1. `TraceFilter` 复用合法 `X-Trace-Id` 或生成 16 位 Trace ID 写入 MDC；
2. `AuthFilter` 校验公开路径 / JWT Access Token，并在 Redis/DB 校验 RBAC 权限，将当前用户身份写入请求上下文；
3. Controller 使用 Jakarta Validation + 专用 DTO 校验输入；
4. Service 在事务外做只读校验与外部调用，使用 `TransactionTemplate`（`READ_COMMITTED`）执行原子写与 Outbox/缓存失效登记；
5. `GlobalExceptionHandler` 统一输出 `Result`（携带 `code`、`message`、`traceId`）与标准 HTTP 状态码。
