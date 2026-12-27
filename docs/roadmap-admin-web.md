# flour-shop 商家 PC Web 管理端演进规划（Roadmap）

本文档定义面向面粉经销商日常运营（管货、调价、批次入库与临期预警、对公/月结收款确认、打送货单发货、客户等级管理）的 **商家 PC Web 管理端（`admin-web/`）** 实施路线图。

> **执行纪律**：每次只推进**一个阶段**；涉及后端接口/RBAC/Flyway 变更先输出简要技术方案确认后再编码；每阶段必须提供真实构建与测试证据，并同步更新 [PROJECT_STATUS.md](../PROJECT_STATUS.md)。

---

## 0. 技术选型与后端接口现状审计

### 推荐技术栈
- **目录**：`admin-web/`（与 `miniapp/` 并列，仅通过 HTTP/JSON 契约调用后端）
- **框架**：**Vue 3 + TypeScript + Vite + Element Plus + Pinia + Vue Router**（与 `miniapp/` 保持 Vue 3 + TS 一致；Element Plus 表格、筛选、表单、弹窗、打印适配成熟）
- **金额与精度规范**：后端统一以「分（整数）」传输，前端仅在展示/输入层做「元 ↔ 分」整数换算，禁止直接用浮点数累加金额。

### 现有后端 Admin 接口盘点（基于源码实查）

| 业务域 | 已存在可直接复用 | 商家端刚需缺口（需在阶段 A0 补齐） |
|---|---|---|
| **认证与权限** | `POST /api/auth/login`、`refresh`、`logout` | 缺少 `GET /api/v1/auth/me`（返回当前账号信息、角色与权限码，用于后台登录门禁与菜单控制） |
| **商品与等级价** | `GET /api/v1/categories`、`POST /api/v1/admin/categories`、`POST /api/v1/admin/products`、`POST /api/v1/admin/skus`、`PUT /api/v1/admin/products/{id}/sale-status` | 公开商品接口仅返回已上架商品；缺少 `GET /api/v1/admin/products`（含未上架/下架全量列表）、`GET /api/v1/admin/products/{id}`、`PUT /api/v1/admin/skus/{skuId}/tier-prices`（维护 `RETAIL`/`VIP`/`WHOLESALE` 价并失效缓存） |
| **库存与 FEFO 批次** | `POST /api/v1/admin/inventory/batches`（入库） | 缺少 `GET /api/v1/admin/inventory/skus`（SKU 可用/预占汇总）与 `GET /api/v1/admin/inventory/batches`（按到期日升序、临期预警查询） |
| **订单、收款与发货** | `GET /api/v1/admin/orders`、`GET /api/v1/admin/orders/{orderNo}`、`POST /api/v1/admin/orders/{orderNo}/shipment`、`POST /api/v1/admin/orders/{orderNo}/offline-payment-confirm` | 核心接口已齐全；前端补充「打印送货单」与「导出 CSV 对账单」 |
| **客户等级管理** | `V9` 已建 `customer_tier` 列与内部服务 | 缺少 `GET /api/v1/admin/users`（客户列表）与 `PUT /api/v1/admin/users/{userId}/tier`（设置散客/VIP/二批商等级） |
| **经营概览 / 秒杀** | `POST /api/v1/admin/seckill/campaigns` | 缺少只读经营概览汇总 `GET /api/v1/admin/dashboard/summary`（待确认收款、待发货、临期批次、今日/本月订单统计） |

---

## 阶段 A0：补齐商家后台必需的后端 Admin 接口与 RBAC 规则

- **目标**：在不破坏现有包依赖边界（零循环依赖）的前提下，补齐商家日常管理必需的查询与配置型 Admin 接口。
- **范围**：
  1. `user` 模块：
     - `GET /api/v1/auth/me`：返回当前登录用户的 `userId`、用户名、角色及权限集合；
     - `GET /api/v1/admin/users`（分页/关键词/等级筛选）与 `PUT /api/v1/admin/users/{userId}/tier`（更新客户等级 `RETAIL`/`VIP`/`WHOLESALE`，写 `@BizLog`）；
  2. `product` 模块：
     - `GET /api/v1/admin/products`（支持按分类、销售态 `OFF_SHELF`/`ON_SHELF`、关键词查询）与 `GET /api/v1/admin/products/{productId}`（返回完整 SPU + 全部 SKU 及等级价）；
     - `PUT /api/v1/admin/skus/{skuId}/tier-prices`（批量设置该 SKU 的客户等级价，事务提交后联动按同槽全等级失效 `ProductCacheKeys`）；
  3. `inventory` 模块：
     - `GET /api/v1/admin/inventory/skus`（按 SKU 查询 `available`/`reserved`/`unavailable` 汇总）；
     - `GET /api/v1/admin/inventory/batches`（按 SKU、状态及 `expiringWithinDays` 查询批次明细与到期日，按到期日升序便于临期盘点）；
  4. `order` / 经营概览：
     - `GET /api/v1/admin/dashboard/summary`：通过各域公开只读接口聚合「待线下确认收款数」「待发货数」「30 天内临期批次数」「今日/本月已付订单数与金额」，严禁跨包直查他域表；
  5. 安全与迁移：
     - 在 `application.yml` 中配置上述所有 `/api/v1/admin/**` 接口的最小 RBAC 规则（复用 `product:write`、`inventory:write`、`order:read:any` 或按需新增最小读权限并通过递增 Flyway 迁移 `V10` 授予 `ADMIN`）；
     - 顺手修复 `PROJECT_STATUS.md` 中遗留的 P2 #1（`hidePriceWhenAnonymous=true` 时匿名排序强制回退 `DEFAULT`）。
- **确认与验收**：
  - 先输出接口契约、RBAC 规则与 Flyway `V10`（如需）方案供用户确认后再编码；
  - 新增对应 Controller/Service 单元测试与权限拦截测试（普通 `USER` 访问全部返回 `403`）；
  - `mvn -B -o -f pom.xml test` 退出码 `0`，零循环依赖校验通过。

---

## 阶段 A1：`admin-web/` 最小骨架搭建（Vue 3 + TS + Vite + Element Plus）

- **目标**：在 `admin-web/` 目录建立商家 PC 管理端最小可运行骨架，暂不写完整业务页面。
- **范围**：
  1. 初始化 `admin-web/`（`package.json`、`vite.config.ts`、`tsconfig.json`、Element Plus 按需/完整引入、Pinia、Vue Router）；
  2. Vite 开发代理 `/api` → `http://127.0.0.1:8080`（环境变量可配 `VITE_API_BASE_URL`）；
  3. 统一 HTTP 客户端封装（自动注入 `Authorization: Bearer <token>` 与 `X-Trace-Id`，支持 `401` 时单飞 Refresh Token 轮换，统一解包 `Result<T>` 并在 `403`/业务错误时弹出明确提示）；
  4. 商家登录页（仅账号密码登录，登录成功后调用 `/api/v1/auth/me` 校验具备管理权限，普通买家账号禁止进入后台）+ 侧边栏通用 Layout + 占位首页。
- **验收与暂停点**：
  - `npm run type-check`（`vue-tsc --noEmit`）与 `npm run build` 均退出码 `0`；
  - 现有后端与 `miniapp/` 零破坏；
  - **完成后立即暂停**，进入阶段 A2 升级 Harness。

---

## 阶段 A2：增量升级 Agent Engineering Harness（`UPGRADE` 模式）

- **目标**：基于真实落地的 `admin-web/` 配置与构建命令，调用 `agent-engineering-harness-generator` 的 **`UPGRADE`** 模式，将商家 PC 前端纳入项目治理。
- **范围**：
  1. 审计 `admin-web/` 真实目录、依赖与构建/校验命令；
  2. 增量补充 `admin-web/` 目录边界、RBAC 前端守卫约定、金额分/元换算规范与质量门禁（`type-check` + `build`）；
  3. 严格保留既有 Java 后端与 `miniapp/` 规则，确保 `AGENTS.md` 远低于 `24 KB` 预算。
- **确认与验收**：
  - 先输出 Phase 4 增量方案确认，再生成并执行 Phase 6 链接与规范校验标记 `READY`。

---

## 阶段 A3：商家核心工作台——经营概览、订单收款确认与发货打单

- **目标**：打通面粉经销商每天最高频的「看新单 → 核收款 → 发货打单 → 导对账单」主流程。
- **范围**：
  1. **经营概览工作台（Dashboard）**：
     - 4 张核心待办卡片：待确认线下收款单、待发货单、30 天内临期面粉批次、今日/本月订单额（点击直达对应列表）；
  2. **订单管理页**：
     - 按订单状态（待付款 / 待线下确认 / 已付款待发货 / 已发货 / 已完成 / 已关闭）与订单号筛选，支持后端游标分页（上一页/下一页）；
     - 订单详情抽屉：展示收件人信息、商品清单、总重量（kg）、运费、应付金额、支付/退款状态及 FEFO 批次分配明细；
  3. **线下收款确认（对公转账 / 月结挂账）**：
     - 对 `AWAITING_OFFLINE_CONFIRM` 订单提供「确认已收款」弹窗（展示订单号与应付金额，要求二次确认并支持填备注/流水号，调用 `POST /api/v1/admin/orders/{orderNo}/offline-payment-confirm`）；
  4. **登记发货与面粉送货单打印**：
     - 对已支付待发货订单弹出「登记发货」表单（承运商/自送司机、运单号/车牌号，调用 `POST /api/v1/admin/orders/{orderNo}/shipment`）；
     - **打印送货单**：基于订单详情与 FEFO 批次生成标准 A4 打印视图（含店名抬头、订单号、客户收货信息、品名/规格/袋数/总重、出库批次号、应付/实付金额、客户签收栏），调用浏览器 `window.print()`；
     - **导出对账 CSV**：支持将当前列表订单一键导出 UTF-8 BOM CSV（Excel 打开无乱码），方便月结对账。
- **验收标准**：`admin-web` `type-check` 与 `build` 退出码 `0`；同步更新 `PROJECT_STATUS.md`。

---

## 阶段 A4：商品目录、批发等级价与 FEFO 批次库存管理

- **目标**：让商家在网页上独立完成面粉上架、改价、分等级报价与批次入库/临期盘点。
- **范围**：
  1. **分类与商品管理页**：
     - 分类列表与新建分类；
     - 商品 SPU 全量列表（含未上架/已上架筛选）、新建 SPU、一键上架/下架（自动携带 `version` 防并发覆盖）；
     - 展开/抽屉管理 SPU 下全部 SKU：新建 SKU（规格名、单袋克重、SKU 编码、基础价），以及**批发等级价配置弹窗**（为 `RETAIL` / `VIP` / `WHOLESALE` 设置专属价，清晰提示“留空则沿用基础价”）；
  2. **库存与临期批次管理页**：
     - Tab 1「SKU 库存汇总」：展示每个 SKU 的可用库存、预占库存、不可售库存，快捷入口「入库」；
     - Tab 2「批次明细与临期预警」：按到期日升序展示所有批次，支持「全部 / 30 天内临期 / 已过期」快捷筛选，临期批次醒目标记；
     - 「批次入库」弹窗：选择 SKU、填写生产批次号、生产日期、入库数量（前端自动生成幂等键防重复提交），调用 `POST /api/v1/admin/inventory/batches`。
- **验收标准**：`admin-web` `type-check` 与 `build` 退出码 `0`；同步更新 `PROJECT_STATUS.md`。

---

## 阶段 A5：客户等级管理、秒杀活动与真实端到端联调验收

- **目标**：补齐客户分级运营入口，并在真实容器环境下完成全链路联调验收。
- **范围**：
  1. **客户与等级管理页**：
     - 客户列表（手机号/用户名、当前等级、注册时间），支持直接切换客户等级（`RETAIL` 散客 / `VIP` 老客户 / `WHOLESALE` 二批商），实时生效于小程序报价；
  2. **秒杀活动页（按配置展示）**：
     - 表单创建限时秒杀活动（SKU、秒杀价、总库存配额、每人限购、起止时间，调用 `POST /api/v1/admin/seckill/campaigns`）；
  3. **真实端到端联调（本地 MySQL 8.4 + Redis 8.2 + Spring Boot + `admin-web`）**：
     - 验证普通 `USER` 账号被后台门禁拒绝（`403`）；
     - 验证 `ADMIN` 完整走通：登录 → 建分类/SPU/SKU → 配置 `VIP`/`WHOLESALE` 等级价 → 上架 → FEFO 批次入库 → 调整客户等级 → 查看订单 → 确认对公/月结收款 → 登记发货 → 打印送货单与导出 CSV；
     - 更新 [PROJECT_STATUS.md](../PROJECT_STATUS.md) 记录真实联调证据与剩余未验证项。
