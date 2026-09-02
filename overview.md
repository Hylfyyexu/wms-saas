# 电商仓储 SaaS-WMS + AI-Agent — 项目交付总览

> 全项目最终状态快照（截至 STEP-38）。README 是 GitHub 入口展示型，本文件是「给 HR / 面试官的快速索引」——更结构化、更可扫描。
> 编写时间：2026-09-03（项目收尾）。

---

## 一、项目一句话

面向中小电商商家的**多租户 SaaS 化仓储管理系统**，从「模块化单体」演进为完整 Spring Cloud 微服务架构，内置 **DeepSeek 驱动的 AI-Agent 智能仓储助手**（11 个 Function-Call 工具）。38 个 STEP、20 张业务表、148 个 Java 类、19 个 Vue 页面、16 条设计决策定稿。

## 二、技术栈一览

| 层 | 技术 |
|---|---|
| 后端框架 | Spring Boot 3.2.5 + Spring Cloud 2023.0.1 |
| 微服务 | Eureka + OpenFeign + Resilience4j + Spring Cloud Gateway |
| 链路追踪 | Micrometer Tracing + W3C `traceparent` |
| ORM | MyBatis-Plus 3.5.7 (`spring-boot3-starter`) |
| 安全 | Spring Security + jjwt 0.12.5（HMAC-SHA256） |
| 数据库 | MySQL 9.4（共享库 + `tenant_id` 行级隔离） |
| 缓存 / 限流 / 会话 | Redis 7 |
| 文档 | Knife4j 4.5.0（OpenAPI3 + Jakarta 命名空间） |
| Java / 构建 | OpenJDK 17 / Maven 3.9.9 |
| LLM | DeepSeek V4-Flash（日常）+ V3.2（复杂任务降级），OpenAI 兼容协议 |
| 前端 | Vue 3.4 + Vite + Element Plus + Axios |
| 部署 | Docker Compose（MySQL + Redis + Backend + Nginx） |

## 三、微服务最终拓扑

```
            Vue 3 (5173 dev / 80 prod)
                      │ Axios
                      ▼
       wms-gateway :8090  ── Auth/JWT·RateLimit·Trace MDC
                      │ lb://
                      ▼
       wms-registry :8761 (Eureka)
                      │
       ┌──────────────┼──────────────┐
       ▼              ▼              ▼
wms-user-service   wms-backend    wms-goods-service
   :8081             :8080            :8082
 • Auth/JWT       • Agent 11       • 商品 CRUD
 • 租户/账号/角色  • 库存·出入库·盘点  • 被 Feign 调用
 • @Scheduled     • 订单·拣货·波次
                  • BI 大屏
                  • OpenFeign → goods-service
        │
        ├──── MySQL 9.4 (共享库)
        └──── Redis 7 (TokenBucket / 会话记忆 / Agent)
```

## 四、已交付里程碑（38 步）

### M1 · 一期业务（STEP-01 ~ STEP-19）✅
| STEP | 关键能力 |
|---|---|
| 01 | Spring Boot 3.2.5 工程脚手架 + 环境基线 |
| 02 | 20 张表 DDL + 2 租户种子 |
| 03 | **多租户底座**：`TenantContext` ThreadLocal + `MybatisPlusConfig` 行级拦截器 + JWT |
| 04-05 | 仓库/库位/SKU 三件套 + **库存事务（唯一扣减入口 + 乐观锁防超卖）** |
| 06-08 | 入库/出库/盘点 状态机 + 盘盈盘亏自动计算 |
| 09 | **订单→拣货→出库** 闭环（D-002 链路闭合） |
| 10 | 套餐 + 权限切面（`@RequirePackage` + AOP） |
| 11 | **AI-Agent 智能仓储助手**（DeepSeek + Function-Call + Redis 记忆） |
| 12-19 | Vue 3 前端 14 页面 + Docker 部署 + 波次拣货 + BI 大屏 + Agent 增强 |

### M2 · 微服务化 + 二期进阶（STEP-20 ~ STEP-38）✅
| STEP | 关键能力 |
|---|---|
| 20 | 微服务骨架：父工程 + `wms-common`（64 共享类）+ 主服务 + 用户服务 + 网关 |
| 28 | 微服务拆分收尾：路由歧义修复 + 前端代理切网关 |
| 29 | **服务注册发现 Eureka + 网关 lb:// 负载均衡**（替代下载慢的 Nacos） |
| 30 | 拆分商品微服务 `wms-goods-service`（Eureka 注册 + 网关 lb:// 路由） |
| 31 | **服务间调用 OpenFeign + JWT/租户透传**（`FeignAuthInterceptor`） |
| 32 | **服务间容错 Resilience4j 熔断 + 降级**（503 快速失败） |
| 33 | **API 网关限流**（Redis 令牌桶 + `RequestRateLimiter`，按 IP 维度） |
| 34 | **网关统一鉴权前置**（`AuthGlobalFilter` 边界 401，零侵入可回退） |
| 35 | **网关限流 429 响应体改写**（`ServerHttpResponseDecorator` + `Retry-After: 1`） |
| 36 | 预研：订单服务拆分评估（依赖摸底 + 三方案对比 + 决策矩阵） |
| 37 | **分布式链路追踪**（Micrometer Tracing + W3C traceparent，跨服务 traceId 串联） |
| 38 | **Feign 幂等方法重试**（`IdempotentGetRetryer` + 显式 3+5s 超时） |

## 五、AI-Agent 11 个工具（Function-Call）

| # | 工具 | 能力 |
|---|---|---|
| 1 | `query_inventory` | 查库存（按仓库+SKU） |
| 2 | `query_goods` | 查商品详情 + 安全库存 |
| 3 | `query_inventory_log` | 查流水（滞销/告警/盘点共用） |
| 4 | `query_stock_in` | 查入库单（多条件） |
| 5 | `query_stock_out` | 查出库单（多条件） |
| 6 | `create_stock_in` | 创建入库单（Agent 自动补货用） |
| 7 | `create_stock_out` | 创建出库单 |
| 8 | `get_low_stock_skus` | 列出低库存 SKU（封装复合查询） |
| 9 | `generate_bi_report` | 一键生成 KPI 报表 + 智能补货建议 |
| 10 | `forecast_sales` | 按 SKU 时序预测未来 7 日销量 |
| 11 | `search_knowledge` | 关键字 LIKE 检索（RAG 轻量版） |

**架构要点**：Function-Call 编排 + 工具路由到业务 Service（Agent 包严禁直连数据库）+ Redis 存最近 20 条会话 + DB 存全量审计 + DeepSeek 主备双模型降级。

## 六、设计决策清单（D-001 ~ D-016）

| # | 决策要点 |
|---|---|
| D-001 | 库存扣减的唯一入口：只有出库单 `execute` 才改 `quantity`（拣货只动 `frozen_quantity`） |
| D-002 | 订单→拣货→出库 闭环：拣货完成自动生成出库草稿 |
| D-003 | 套餐权限切面：`@RequirePackage` + AOP，独立于 RBAC |
| D-004 | `sys_user` 白名单 + 租户查询手动拼条件（防平台管理员越权） |
| D-005 | 租户到期自动禁用：`@Scheduled` 每日扫 + 登录/接口联动 |
| D-006 | 端口保持 8080（Spring Boot 默认，演示与文档统一） |
| D-007 | MySQL 9.4 兼容：实测通过，JDBC URL 需带时区与编码 |
| D-008 | 测试数据自产：2 租户种子（水果 1001 / 数码 1002 + 平台管理员） |
| D-009-D-012 | 业务枚举：订单平台 / 入库来源 / 出库类型 |
| D-013 | AI-Agent 一期 4 任务（补货/滞销/盘点/告警）+ 8 工具（后扩到 11） |
| D-014 | 滞销阈值三级：30/60/90 天（基于电商行业调研，含黄红绿预警） |
| D-015 | LLM 接入：OpenAI 兼容协议 + 中转站 + V4-Flash/V3.2 主备分层调度 |
| D-016 | Feign 幂等重试：仅 GET/HEAD/OPTIONS/TRACE，与 Resilience4j 熔断分工清晰 |

**完整记录与风险评估**：[`docs/02-决策记录.md`](docs/02-决策记录.md)

## 七、秋招可讲角度（7 条，每条 5 分钟支撑）

### 1️⃣ 架构演进：模块化单体 → 完整微服务

按 16 条决策、38 个 STEP 的演进路径，每步都先勘察依赖、评估风险、确认后再动手。这种「演进式架构」比一上来就上全套微服务实在得多——能讲清楚每一步的收益与代价。

### 2️⃣ 多租户数据隔离：共享库 + 行级自动拦截 + 白名单

- `TenantLineInnerInterceptor` 自动给所有业务 SQL 拼 `tenant_id`
- `sys_user` 因平台管理员 `tenant_id=NULL` 加入白名单 → **租户查询手动拼条件防越权**
- 跨租户真值冒烟：27 项断言全过

### 3️⃣ 库存唯一扣减入口 + 乐观锁防超卖

- `StockOutService.execute` 是全仓扣减 `inventory.quantity` 的**唯一**入口
- `PickingService` 只动 `frozen_quantity`（冻结），出库时再解冻并扣减
- 状态机：草稿→待审核→已审核→已完成，绕行即抛 403
- `inventory.version` 乐观锁 + `SELECT FOR UPDATE` 双保险

### 4️⃣ AI-Agent 设计：Function-Call + 业务隔离

- `ToolExecutor` 通过工具名路由到业务 Service，**Agent 包严禁直连数据库**（开发铁律第 2 条）
- 系统 Prompt 限定仓储场景，Tool schema 严格描述入参 / 返回
- Redis 存最近 20 条会话（key: `agent:session:{sessionId}`）+ DB 存全量（审计 / 复盘 / Redis 过期后回看）

### 5️⃣ 微服务三层容错：重试 + 熔断 + 限流

| 故障类型 | 应对策略 |
|---|---|
| 瞬时抖动（网络闪断、GC 停顿） | **`IdempotentGetRetryer` 只对 GET/HEAD/OPTIONS/TRACE 重试** + 指数退避 |
| 持续故障（下游长时间不可用） | **Resilience4j** 熔断 30s 失败率 50% open → 10s 半开探测 |
| 突发流量（恶意刷接口） | **Redis 令牌桶** 网关限流 burstCapacity=20 |

**整体止损链**：单次 3+5s 超时 × 3 次 ≈ 24s → 熔断 open → 半开 → 恢复。**重试发生在熔断器内部**，分工清晰不重叠。

### 6️⃣ 网关限流 + 鉴权前置 + 响应体改写

- `AuthGlobalFilter`（@Order(-2)）边界拦截 401
- `ServerHttpResponseDecorator` 改写限流器空 body 为项目统一 JSON + `Retry-After: 1`
- **关键**：装饰器必须在限流器之前安装（@Order(0) < 限流器 order 1），否则来不及装
- 网关只校验不重写 → 保留单信任源（token），未来可平滑升级为「信头优先、token 兜底」

### 7️⃣ 链路追踪的 WebFlux 踩坑

SCG 自带 tracing（`ObservedRequestHttpHeadersFilter`），但 WebFlux 网关的 MDC 不自动填。需要自建 Filter 写 MDC：

- ❌ 不能 `nextSpan()`（会被 SCG 覆盖，导致日志与下游出现两个 traceId）
- ✅ 正解是 `Mono.deferContextual` 从 Reactor Context 读 observation（键名 `micrometer.observation`）
- ✅ `traceparent` 由 SCG 自己注入，下游 `micrometer-tracing-bridge-brave` 自动 join

## 八、关键数字

| 维度 | 数量 |
|---|---|
| 微服务模块 | 6 |
| Java 源文件 | 148 |
| 数据库表 | 20（共享库多租户） |
| Vue 页面 | 19 |
| API 接口（按 Controller 数） | 13 主服务 + 多服务挂载 |
| AI-Agent 工具 | 11 |
| 设计决策条目 | 16（全部 ✅ 已定稿） |
| 冒烟测试脚本 | 7 |
| 文档 | 7 份（00~06） + 总览 1 份 |

## 九、文档索引

| 路径 | 用途 |
|---|---|
| `README.md` | GitHub 入口展示（徽章 / 架构图 / 技术栈 / 快速开始 / 亮点） |
| `overview.md` | **本文件**（HR / 面试官快速索引） |
| `docs/00-开发日志.md` | 38 步开发完整流水（按时间倒序） |
| `docs/01-环境说明.md` | 环境启动命令 + 已踩过的 5 大坑 |
| `docs/02-决策记录.md` | D-001 ~ D-016 设计决策（含风险与取舍） |
| `docs/03-一期开发项目书.md` | 一期功能清单 / 权限矩阵 / 验收标准 |
| `docs/04-ER图.md` | 20 张表 ER 关系图 |
| `docs/05-二期进展开发文档.md` | 二期里程碑 + 收尾总账 |
| `docs/06-订单服务拆分评估.md` | STEP-36 预研：依赖摸底 + 三方案对比 |

## 十、测试与验证

7 个 **DB 真值驱动** 的冒烟测试脚本（`Python + urllib`）：

| 脚本 | 验证项数 |
|---|---|
| `tenant_verify.py` / `tenant_verify2.py` | 多租户白屏修复 + 跨租户隔离 |
| `wms_statistics_smoke.py` | BI 大屏 27 项（含跨租户交叉验证） |
| `wms_agent_step19_smoke.py` | Agent 增强 19 项（报表 / 预测 / 检索） |
| `wms_agent_tool_smoke.py` | Agent 8 工具全覆盖 |
| `wms_wave_smoke.py` | 波次拣货 14 项 |
| `wms_d005_tenant_expire_smoke.py` | 租户到期自动禁用 33 项严格断言 |

**核心原则**：DB 真值驱动（不写死期望值） · 自插自清（`SMOKE-` 前缀） · 隔离快照（执行前后比对待测行） · 临时端口跑实例（不动生产实例）。

## 十一、快速验证

```bash
git clone https://github.com/Hylfyyexu/wms-saas.git
cd wms-saas
cp .env.example .env
cd wms-front && npm install && npm run build && cd ..
docker-compose up -d

# 入口
# 前台：http://localhost
# 接口文档：http://localhost:8080/doc.html
# 测试账号：admin / 123456（水果租户 1001）
```

详见 [README.md](README.md) 与 [`docs/01-环境说明.md`](docs/01-环境说明.md)。

---

**项目状态**：✅ 已收尾，38 个 STEP 全部完成并验证；微服务基线完备，可作为秋招简历项目演示。最新提交：`9ab3323 docs: 重写 README 为 GitHub 项目介绍型`。
