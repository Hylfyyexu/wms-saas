# 电商仓储 SaaS-WMS + AI-Agent

<div align="center">

**多租户 SaaS 化仓储管理系统 · 内置 DeepSeek 驱动的 AI-Agent 智能仓储助手**

[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.5-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Spring Cloud](https://img.shields.io/badge/Spring%20Cloud-2023.0.1-6DB33F?logo=spring&logoColor=white)](https://spring.io/projects/spring-cloud)
[![Vue](https://img.shields.io/badge/Vue-3.4-4FC08D?logo=vue.js&logoColor=white)](https://vuejs.org/)
[![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)](https://openjdk.org/)
[![MySQL](https://img.shields.io/badge/MySQL-9.4-4479A1?logo=mysql&logoColor=white)](https://www.mysql.com/)
[![Redis](https://img.shields.io/badge/Redis-7-DC382D?logo=redis&logoColor=white)](https://redis.io/)
[![License](https://img.shields.io/badge/License-MIT-green)](LICENSE)
[![Stars](https://img.shields.io/github/stars/Hylfyyexu/wms-saas?style=social)](https://github.com/Hylfyyexu/wms-saas)

[English](#) · [项目结构](#-项目结构) · [快速开始](#-快速开始) · [文档](#-文档) · [亮点](#-项目亮点-秋招可讲)

</div>

---

## 📖 项目简介

**电商仓储 SaaS-WMS** 是面向中小型电商商家的多租户仓储管理系统（Warehouse Management System），从「模块化单体」演进为完整的 **Spring Cloud 微服务架构**，并内置 **DeepSeek 驱动的 AI-Agent 智能仓储助手**。

覆盖订单 → 拣货 → 出库 → 库存事务 → 盘点 → BI 大屏 → AI 问答的全链路业务能力，沉淀 **20 张业务表**、**148 个 Java 类**、**19 个 Vue 页面**、**11 个 AI-Agent 工具**，从零走到生产级的微服务基线。

> 🎯 **项目定位**：Java 后端秋招实习简历项目。架构演进路径清晰、决策记录完整、每个里程碑都有真机日志 / DB 真值冒烟验证支撑。

---

## ✨ 核心特性

| | |
|---|---|
| 🏢 **多租户隔离** | 共享库 `tenant_id` 行级隔离 + Mybatis-Plus 自动拦截 + 白名单配置 + 跨租户真值冒烟 |
| ⚡ **库存事务** | 唯一扣减入口（`StockOutService.execute`）+ 乐观锁防超卖 + 状态机驱动 |
| 🤖 **AI-Agent 11 工具** | Function-Call 编排 · Redis 会话记忆 · DeepSeek V4-Flash / V3.2 降级 · 自动生成补货/盘点/报表建议 |
| 🌐 **完整微服务** | Eureka 注册发现 · OpenFeign 跨服务调用 · Resilience4j 熔断 · 自研 IdempotentGetRetryer 重试 |
| 🚦 **API 网关** | Spring Cloud Gateway · Redis 令牌桶限流 · 边界 JWT 鉴权 · 限流器响应体改写 |
| 🔍 **链路追踪** | Micrometer Tracing + W3C `traceparent` 跨服务串接，一个 traceId 看穿全链 |
| 📊 **BI 数据大屏** | 服务端实时聚合 · 6 维度 KPI · 智能补货建议 · 滞销 / 动销率 / 趋势预警 |
| 📦 **Docker 部署** | docker-compose 一键拉起 MySQL + Redis + Backend + Nginx |

---

## 🏗 架构总览

```
                  ┌───────────────────────────────────────────────────────────┐
                  │            Vue 3 Frontend (Nginx / Vite Dev)              │
                  └───────────────────────────────┬───────────────────────────┘
                                                  │ HTTPS / Axios
                                                  ▼
                  ┌───────────────────────────────────────────────────────────┐
                  │   wms-gateway  (Spring Cloud Gateway @ Port 8090)         │
                  │ ┌──────────────┐ ┌──────────────┐ ┌──────────────────┐     │
                  │ │ AuthFilter   │ │ RateLimiter  │ │ Trace MDC Filter │     │
                  │ │ (JWT 前置)   │ │ (令牌桶)     │ │ (Reactor 上下文) │     │
                  │ └──────────────┘ └──────────────┘ └──────────────────┘     │
                  └───────────────────────────────┬───────────────────────────┘
                                                  │ lb:// 服务发现
                                                  ▼
                  ┌───────────────────────────────────────────────────────────┐
                  │        wms-registry  (Eureka Server @ Port 8761)          │
                  └───────────────────────────────┬───────────────────────────┘
                                  ┌───────────────┼───────────────┐
                                  ▼               ▼               ▼
                ┌─────────────────────┐ ┌─────────────────────┐ ┌─────────────────────┐
                │ wms-user-service     │ │ wms-backend          │ │ wms-goods-service  │
                │ (Port 8081)          │ │ (Port 8080)          │ │ (Port 8082)         │
                │                     │ │                     │ │                     │
                │ • Auth / JWT        │ │ • Agent 工具 11       │ │ • 商品 CRUD         │
                │ • 租户管理          │ │ • 库存事务            │ │ • 跨服务被调用      │
                │ • SysUser/Roles     │ │ • 入库 / 出库 / 盘点  │ │ • 租户隔离自动      │
                │ • @Scheduled 禁用   │ │ • 订单 / 拣货 / 波次  │ │                     │
                │                     │ │ • BI 数据大屏          │ │                     │
                │                     │ │ • OpenFeign →         │ │                     │
                │                     │ │   goods-service       │ │                     │
                └─────────────────────┘ └─────────────────────┘ └─────────────────────┘
                                       │
                                       │ MySQL 9.4 (共享库)
                                       │ Redis 7 (TokenBucket / 会话记忆 / Agent)
                                       ▼
```

---

## 🧰 技术栈

### 后端

| 类别 | 技术 | 版本 |
|---|---|---|
| 基础框架 | Spring Boot | 3.2.5 |
| 微服务 | Spring Cloud + Cloud Alibaba | 2023.0.1 + 2023.0.1.0 |
| 服务注册 | Spring Cloud Netflix Eureka | — |
| 服务调用 | Spring Cloud OpenFeign | — |
| 容错 | Resilience4j Circuit Breaker | — |
| 网关 | Spring Cloud Gateway (WebFlux) | — |
| 链路追踪 | Micrometer Tracing + W3C traceparent | brave-bridge |
| ORM | MyBatis-Plus 3.5.7 (`spring-boot3-starter`) | 3.5.7 |
| 数据库 | MySQL（实测 9.4.0，兼容 8.x） | 9.4 |
| 缓存 / 限流 | Redis（Token Bucket / Session Memory） | 7 |
| 安全 | Spring Security + jjwt（HMAC-SHA256） | jjwt 0.12.5 |
| 接口文档 | Knife4j OpenAPI3（jakarta 命名空间） | 4.5.0 |
| Java | OpenJDK（实测 17.0.4.1） | 17 |
| 构建 | Maven 3.9.9 | 3.9.9 |
| LLM 接入 | OpenAI 兼容协议（DeepSeek V4-Flash + V3.2 降级） | — |

### 前端

| 类别 | 技术 |
|---|---|
| 框架 | Vue 3.4 + Composition API + `<script setup>` |
| 构建 | Vite |
| UI | Element Plus |
| HTTP | Axios |
| 路由 | Vue Router 4 |

### 基础设施

| 类别 | 技术 |
|---|---|
| 容器化 | Docker + docker-compose |
| 反向代理 | Nginx（前端 + 后端路由） |

---

## 📁 项目结构

```
wms-saas/
├── pom.xml                          # 父工程（统一 Spring Boot/Cloud 版本）
├── docker-compose.yml               # 一键拉起：MySQL + Redis + Backend + Nginx
├── .env.example                     # Docker 环境变量模板
├── README.md                        # ← 本文件：GitHub 项目介绍
│
├── docs/
│   ├── 00-开发日志.md               # 38 个 STEP 的完整开发记录（续接锚点）
│   ├── 01-环境说明.md               # 环境启动命令 + 已踩过的 5 大坑
│   ├── 02-决策记录.md               # D-001 ~ D-016 设计决策（含分歧时的定稿）
│   ├── 03-一期开发项目书.md         # 一期功能清单 / 权限矩阵 / 验收标准
│   ├── 04-ER图.md                   # 20 张表 ER 关系图
│   ├── 05-二期进展开发文档.md       # 二期里程碑 + 微服务拓扑 + 收尾总账
│   └── 06-订单服务拆分评估.md       # STEP-36 预研：依赖摸底 + 三方案对比
│
├── wms-common/                      # 共享模块（64 个共享类）
│   ├── entity/  # 20 个实体 / mapper
│   ├── security/# JwtUtil + JwtFilter
│   ├── tenant/  # TenantContext + 多租户拦截器
│   ├── aspect/  # @RequirePackage / @RequireRole AOP 切面
│   ├── util/    # 雪花 ID / 单号生成器
│   └── common/  # Result / 异常 / 状态枚举
│
├── wms-backend/                     # 主业务服务（Port 8080）
│   ├── controller/  # 13 个（库存/出入库/盘点/订单/拣货/Agent/BI/...）
│   ├── service/    # 9 个领域服务
│   ├── agent/      # AI-Agent 编排（6 个类 / 11 个工具）
│   ├── client/     # OpenFeign Client（GoodsClient）+ IdempotentGetRetryer
│   ├── task/       # @Scheduled 定时任务（租户到期禁用）
│   ├── security/   # SecurityConfig
│   └── db/         # 01-schema.sql + 02-seed.sql + 03-wave.sql
│
├── wms-user-service/                # 用户域微服务（Port 8081）
│   └── controller/  # Auth / SysUser / Roles / Tenant
│
├── wms-goods-service/               # 商品域微服务（Port 8082，被 Feign 调用）
│   └── controller/  # Goods CRUD
│
├── wms-registry/                    # Eureka Server（Port 8761）
│
├── wms-gateway/                     # API 网关（Port 8090）
│   └── filter/  # AuthGlobalFilter / RateLimitResponseRewriteFilter / TraceMdcGlobalFilter
│
└── wms-front/                       # Vue3 前端
    ├── src/views/      # 19 个页面：登录/Dashboard/库存/出入库/...
    ├── src/api/        # 14 个 API 客户端
    ├── src/components/ # Element Plus 业务组件
    └── vite.config.ts  # dev 代理指向 wms-gateway:8090
```

---

## 🚀 快速开始

### 环境要求

| 组件 | 版本 | 说明 |
|---|---|---|
| JDK | 17+ | 已实测 17.0.4.1 |
| Maven | 3.9+ | **必须用 `mvn.cmd`（Git Bash 下 `mvn` 报 ClassNotFoundException）** |
| MySQL | 8.0 / 9.x | 已实测 9.4.0 |
| Redis | 6+ | 已实测 7 |
| Node | 18+ | 前端开发用，已实测 22.22.2 |

### 方式 A：Docker Compose 一键启动（推荐）

```bash
# 1. 克隆仓库
git clone https://github.com/Hylfyyexu/wms-saas.git
cd wms-saas

# 2. 复制并按需修改环境变量
cp .env.example .env

# 3. 构建前端
cd wms-front && npm install && npm run build && cd ..

# 4. 一键启动（MySQL + Redis + Backend + Nginx）
docker-compose up -d

# 5. 访问
# 前台入口：http://localhost
# 接口文档：http://localhost:8080/doc.html
# 测试账号：admin / 123456（水果租户 1001）
```

### 方式 B：本地 IDE 启动（开发调试）

```bash
# 1. 初始化数据库
mysql -uroot -p < wms-backend/db/01-schema.sql
mysql -uroot -p < wms-backend/db/02-seed.sql

# 2. 启动 Redis（Git Bash）
"/c/Redis/redis-server.exe" "/c/Redis/redis.windows.conf"

# 3. 按顺序启动后端服务（Maven 需用 mvn.cmd）
# 顺序：registry → user-service → backend → goods-service → gateway
mvn -pl wms-registry spring-boot:run
mvn -pl wms-user-service spring-boot:run
mvn -pl wms-backend spring-boot:run
mvn -pl wms-goods-service spring-boot:run
mvn -pl wms-gateway spring-boot:run

# 4. 启动前端
cd wms-front && npm install && npm run dev

# 5. 访问
# 前端：http://localhost:5173
# 网关：http://localhost:8090
# Eureka：http://localhost:8761
# Knife4j：http://localhost:8080/doc.html
```

> 详细排障见 [`docs/01-环境说明.md`](docs/01-环境说明.md)

---

## 🎯 核心能力

### 📊 业务模块（14 页面）

| 模块 | 关键能力 |
|---|---|
| 🏠 Dashboard | 工作台（聚合 KPI：今日入库 / 出库 / 待拣货单） |
| 🏢 **租户管理** | 租户 CRUD、套餐权限、到期时间、状态切换 |
| 👥 **账号管理** | SysUser CRUD、角色绑定、BCrypt 加密 |
| 📦 **基础资料** | 仓库 / 库位（含坐标） / SKU（含安全库存）三件套 |
| 📊 **库存** | 全租户库存视图、低库存预警、库存冻结/解冻 |
| 🚚 **入库** | 4 来源（PURCHASE / RETURN / TRANSFER / OTHER）状态机 |
| 📤 **出库** | 4 类型（SALES / PICK / DAMAGE / TRANSFER），**唯一扣减入口** |
| 📝 **盘点** | 盘盈 / 盘亏自动计算，差异调整 |
| 🛒 **订单** | 多平台（TAOBAO/JD/PDD/DOUYIN）导入、自动生成拣货单 |
| 📦 **拣货** | 单订单 + 波次拣货（最近邻贪心路径计算） |
| 📈 **BI 大屏** | 6 维度 KPI：出入库趋势 / 动销率 / 滞销 TOP / 低库存预警 |
| 🤖 **AI 助手** | 自然语言驱动的仓储助手（11 工具 / Function-Call） |

### 🤖 AI-Agent 11 工具

| 工具 | 能力 |
|---|---|
| `query_inventory` | 查库存（按仓库+SKU） |
| `query_goods` | 查商品详情 + 安全库存 |
| `query_inventory_log` | 查流水（滞销/告警/盘点共用） |
| `query_stock_in` | 查入库单（多条件） |
| `query_stock_out` | 查出库单（多条件） |
| `create_stock_in` | 创建入库单（Agent 自动补货用） |
| `create_stock_out` | 创建出库单 |
| `get_low_stock_skus` | 列出低库存 SKU（封装复合查询） |
| `generate_bi_report` | 一键生成 KPI 报表 + 智能补货建议 |
| `forecast_sales` | 按 SKU 时序预测未来 7 日销量 |
| `search_knowledge` | 关键字 LIKE 检索（RAG 轻量版） |

> 实现要点：Function-Call 编排 · Redis 存最近 20 条会话 · DeepSeek V4-Flash 日常 / V3.2 复杂任务降级 · OpenAI 兼容协议支持热切换厂商。

---

## 🌟 项目亮点（秋招可讲）

### 1️⃣ 架构演进：模块化单体 → 完整微服务（38 步完整记录）

按 D-002 到 D-016 共 16 条决策，每步都先勘察依赖、评估风险、确认后再动手：

```
STEP-01 脚手架 → M1 一期业务（19 步）→ 微服务拆分骨架（20）
→ Eureka 注册发现（29）→ 商品域拆分（30）→ OpenFeign 调用（31）
→ Resilience4j 熔断（32）→ 网关限流（33）→ 网关鉴权（34）
→ 429 响应体改写（35）→ 分布式链路追踪（37）→ Feign 幂等重试（38）
```

### 2️⃣ 多租户数据隔离：共享库 + 行级自动拦截 + 白名单

- 自定义 `TenantLineInnerInterceptor` 自动给所有业务 SQL 拼 `tenant_id`
- `sys_user` 因平台管理员 `tenant_id=NULL` 加入白名单，租户查询手动拼条件防越权
- 跨租户真值冒烟：A 租户账号查 B 租户数据必须为空（27 项断言全过）

### 3️⃣ 库存唯一扣减入口 + 乐观锁防超卖

- `StockOutService.execute` 是全仓扣减 `inventory.quantity` 的**唯一**入口
- `PickingService` 只动 `frozen_quantity`（冻结），出库时再解冻并扣减
- 状态机：草稿→待审核→已审核→已完成，绕行即抛 403
- `inventory.version` 乐观锁 + `SELECT FOR UPDATE` 双保险

### 4️⃣ AI-Agent 设计：Function-Call + 业务隔离

- `ToolExecutor` 通过工具名路由到业务 Service，**Agent 包严禁直连数据库**
- 系统 Prompt 限定仓储场景，Tool schema 严格描述入参 / 返回
- Redis 存最近 20 条会话 + DB 存全量（审计 / 复盘 / Redis 过期后回看）

### 5️⃣ 微服务三层容错：重试 + 熔断 + 限流

| 故障类型 | 应对策略 |
|---|---|
| 瞬时抖动（网络闪断、GC 停顿） | **IdempotentGetRetryer** 只对 GET/HEAD/OPTIONS/TRACE 重试 + 指数退避 |
| 持续故障（下游长时间不可用） | **Resilience4j** 熔断 30s 失败率 50% open → 10s 半开探测 |
| 突发流量（恶意刷接口） | **Redis 令牌桶** 网关限流 burstCapacity=20 |

整体止损链：单次 3+5s 超时 × 3 次 ≈ 24s → 熔断 open → 半开 → 恢复。**重试发生在熔断器内部**，不重叠。

### 6️⃣ 网关限流 + 鉴权前置 + 响应体改写

- `AuthGlobalFilter`（@Order(-2)）边界拦截 401，`ServerHttpResponseDecorator` 改写限流器空 body 为项目统一 JSON + `Retry-After: 1`
- **关键**：装饰器必须在限流器之前安装（@Order(0) < 限流器 order 1），否则来不及装
- 网关只校验不重写 → 保留单信任源（token），未来可平滑升级为"信头优先、token 兜底"

### 7️⃣ 链路追踪的 WebFlux 踩坑

`SCG 自带 tracing`（`ObservedRequestHttpHeadersFilter`），但 WebFlux 网关的 MDC 不自动填。需要自建 Filter 写 MDC，**但绝不能 `nextSpan()`**（会被 SCG 覆盖导致链路断裂），**正解是 `Mono.deferContextual` 从 Reactor Context 读 observation**（键名 `micrometer.observation`）。

---

## 📚 文档

| 文档 | 用途 |
|---|---|
| [`docs/00-开发日志.md`](docs/00-开发日志.md) | 38 步开发完整流水（按时间倒序） |
| [`docs/01-环境说明.md`](docs/01-环境说明.md) | 环境基线 + 启动命令 + 已踩过的 5 大坑 |
| [`docs/02-决策记录.md`](docs/02-决策记录.md) | D-001 ~ D-016 设计决策（含风险与取舍） |
| [`docs/03-一期开发项目书.md`](docs/03-一期开发项目书.md) | 功能清单 / 权限矩阵 / 验收标准 |
| [`docs/04-ER图.md`](docs/04-ER图.md) | 20 张表 ER 关系图 |
| [`docs/05-二期进展开发文档.md`](docs/05-二期进展开发文档.md) | 二期里程碑 + 收尾总账 |
| [`docs/06-订单服务拆分评估.md`](docs/06-订单服务拆分评估.md) | STEP-36 预研：依赖摸底 + 三方案对比 |

---

## 🧪 测试与验证

7 个 DB 真值驱动的冒烟测试脚本（`Python + urllib`）：

| 脚本 | 验证 |
|---|---|
| `tenant_verify.py` / `tenant_verify2.py` | 多租户白屏修复 + 跨租户隔离 |
| `wms_statistics_smoke.py` | BI 大屏 27 项断言（含跨租户交叉验证） |
| `wms_agent_step19_smoke.py` | Agent 增强 19 项断言（报表 / 预测 / 检索） |
| `wms_agent_tool_smoke.py` | Agent 8 工具全覆盖 |
| `wms_wave_smoke.py` | 波次拣货 14 项断言 |
| `wms_d005_tenant_expire_smoke.py` | 租户到期自动禁用 33 项严格断言 |

**测试原则**：DB 真值驱动（不写死期望）、自插自清（`SMOKE-` 前缀）、隔离快照（执行前后比对待测行）。

---

## 📜 设计决策摘要

完整 16 条决策见 [`docs/02-决策记录.md`](docs/02-决策记录.md)。核心条目：

| 决策 | 摘要 |
|---|---|
| **D-001** | 库存扣减的唯一入口：只有出库单 execute 才改 `quantity` |
| **D-002** | 订单 → 拣货 → 出库 闭环：拣货完成自动生成出库草稿 |
| **D-003** | 套餐权限切面：`@RequirePackage` + AOP，独立于 RBAC |
| **D-005** | 租户到期自动禁用：`@Scheduled` 每日扫 + 登录/接口联动 |
| **D-013** | AI-Agent 一期 4 任务 8 工具（后续 STEP-19 扩到 11） |
| **D-014** | 滞销阈值三级：30/60/90 天（基于电商行业调研） |
| **D-015** | LLM 接入：OpenAI 兼容协议 + 中转站 + 主备模型分层调度 |
| **D-016** | Feign 幂等重试：仅 GET/HEAD/OPTIONS/TRACE，与熔断分工清晰 |

---

## 🤝 协作约定（若你想继续迭代）

> 这是项目内部的协作约定，不影响使用，但体现工程纪律。

1. **每次改动必须说清三件事**：改了哪些文件（完整路径）· 这段逻辑为什么这么写 · 怎么验证。
2. **每完成一个 STEP**，必须追加一条记录到 `docs/00-开发日志.md`，格式照抄已有条目。
3. **遇到设计歧义**，先查 `docs/02-决策记录.md`；没有的写进决策记录并标注「待确认」，不擅自拍板。
4. **不跨步骤开发**——前一步未验证通过，不写下一步的代码。

---

## 📄 License

MIT © 2026 [Hylfyyexu](https://github.com/Hylfyyexu)

---

<div align="center">

**Built with ❤️ for 秋招**

如果你觉得这个项目有帮助，欢迎 ⭐️ 鼓励一下作者！

[回到顶部 ↑](#电商仓储-saas-wms--ai-agent)

</div>
