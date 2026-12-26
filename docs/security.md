# 认证、鉴权与数据安全边界

## 1. 认证与授权信任链

- **对外身份**：沿用 RS256 Access Token + Redis Refresh Token 原子轮换；面向小程序时，微信 `wx.login` 换取 `openid`/手机号后同样签发该双 Token。
- **动态 RBAC**：在单体 `infrastructure.security` 中校验接口权限（如 `order:create`、`order:read:own`、`order:ship`、`inventory:write`、`cart:write:own` 等），权限快照缓存于 Redis，角色/权限变更与失效登记同事务提交。
- **资源归属权（防 IDOR）**：所有本人资源接口（收货地址、购物车、订单、支付单、取消申请、秒杀请求）**必须从已验签主体获取 `userId`**，并在 SQL/Service 条件中显式绑定 `user_id = ?`，绝不信任客户端传入的 `userId`。

## 2. 支付回调与外部入口安全

- **Mock 回调与未来微信支付 V3 回调**：
  - 校验原始请求字节签名、时间戳防重放窗口（5 分钟）与 `nonce` 唯一绑定；
  - 回调去重表（`callback_inbox`）与支付落账、`rocketmq_outbox` 同事务提交；
  - Mock 触发接口仅限 `dev`/`test` Profile，生产 Profile 严格排除。
- **输入与响应边界**：
  - 所有接口使用专用 DTO/VO 与白名单字段，防止 Mass Assignment；
  - SQL 一律参数绑定，禁止拼接用户输入；
  - 错误响应复用 `ErrorCode`，不向客户端暴露堆栈、SQL 或内部地址详情。

## 3. 密钥与日志脱敏

- 数据库口令、Redis 口令、JWT 私钥/公钥、RocketMQ AK/SK、微信 AppSecret 及支付商户密钥**仅通过环境变量或本地受忽略文件注入**，严禁提交到 Git。
- 业务日志（`@BizLog`）和访问日志必须关联 `X-Trace-Id`，禁止打印 `Authorization` 头、密码、手机号明文、支付签名、回调原文与密钥。
