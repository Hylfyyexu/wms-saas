# STEP-37 分布式链路追踪 — 验证概览

## 一句话结论

一次跨服务请求现在拥有**同一个 traceId**，四个服务（网关 / user-service / backend / goods-service）的日志都能打出它，排障时 grep 一个 ID 即可串起整条调用链。

---

## 做了什么

| 类别 | 内容 |
|---|---|
| 协议 | W3C `traceparent`：`00-<32位traceId>-<16位spanId>-<2位flags>`（Spring Boot 3.x 默认） |
| Servlet 侧 | 3 个服务加 `actuator` + `micrometer-tracing-bridge-brave`，自动 join 上游 trace、traceId 自动进 MDC |
| Feign 传播 | backend 加 `feign-micrometer`，出站调用自动注入 `traceparent`，下游才能 join 同一条 trace |
| WebFlux 侧 | 新增 `TraceMdcGlobalFilter`：只写 MDC，不造 span（SCG 自带传播） |
| 日志格式 | 4 个服务统一加 `[%X{traceId},%X{spanId}]` |
| 采样率 | `management.tracing.sampling.probability: 1.0`（开发环境全采样，生产建议 0.1） |

**业务代码零改动** —— 只加依赖与配置，不碰任何业务逻辑，随时可回退。

---

## 核心验证证据（实测日志，非编译通过）

一次 `POST /api/order/import` 请求，traceId `6a9845174043a3c6ee053e0132160246`：

| 时间 | 服务 | spanId | 日志内容 |
|---|---|---|---|
| 23:47:35.664 | 网关 8090 | `ee053e0132160246` | `[TRACE] POST /api/order/import` |
| 23:47:35.904 | backend 8080 | `b073ca3048fa4f55` | `SELECT COUNT(*) FROM wms_order WHERE order_no='TRACE1788364054'` |
| 23:47:35.933 | goods-service 8082 | `3a2241bb133f4675` | `SELECT … FROM goods WHERE id=5001` → Total: 0 |
| 23:47:35.940 | backend 8080 | `b073ca3048fa4f55` | 业务异常「商品不存在: 5001」 |

两点说明它不是"看起来对"：

1. **时间戳呈现真实调用顺序**：网关先、backend 次、goods-service 再次、backend 收尾抛异常。
2. **各服务 spanId 互不相同**：说明是真实父子 span 关系，而不是把同一个字符串复制粘贴。

user-service 登录链路同样接入（traceId `6a9842a8ca9ba33189cf64b2485c9a62` 与网关该次 login 完全一致）。

---

## 三个真机踩坑（都写进了代码注释）

调试过程中总共推倒重来了 3 次，每一次都是靠读真实日志定位的：

### 坑 1：自己 `nextSpan()` 会导致链路断裂
第一版 Filter 自己建 span 并注入 `traceparent`，日志里出现了两个 traceId：

- Filter 生成的：`6a9841f81b17…`
- SCG 实际发给下游的：`6a9841f885c9…`

**原因**：Spring Cloud Gateway 自带 tracing，`ObservedRequestHttpHeadersFilter` 后执行，把我的值覆盖了。
**结论**：不要和框架抢着造 span。

### 坑 2：`tracer.currentSpan()` 在 WebFlux 里恒为 null
改成 join 现有 span 后仍然不一致。判断依据：我的 traceId 后半段 == 我的 spanId，这是 brave `nextSpan()` 的典型特征，说明走了"新开"分支而非"join"。
**根因**：WebFlux 的 Observation 走 **Reactor Context** 传播，不进 ThreadLocal。

### 坑 3：observation 不在 exchange attributes 里
`ServerHttpObservationFilter.CURRENT_OBSERVATION_CONTEXT_ATTRIBUTE` 是 **private 常量**，外部引用不到；按字面量拼出相同字符串也取不到值。
**正解**：用 `Mono.deferContextual` 从 Reactor Context 读（key = `micrometer.observation`）。

最终实现保留了三级兜底查找（Reactor Context → exchange 约定 key → 按类型遍历），防止 Spring 升级后静默失效。

---

## 回归验证：5/5 通过

确认新增 tracing 没有破坏 STEP-33 / 34 / 35：

| 检查项 | 期望 | 实际 |
|---|---|---|
| 无 token 访问仓库 | 401 | 401 PASS |
| 坏 token 访问仓库 | 401 | 401 PASS |
| 有效 token 访问仓库 | 200 | 200 PASS |
| 60 并发打登录（限流） | 有 429 | 28 允许 / 32×429 PASS |
| 429 响应体为 JSON | 全部 | 32/32 全为 JSON PASS |

---

## 已知限制与后续

| 项 | 说明 |
|---|---|
| 无可视化 UI | 未接 Zipkin。当前"日志 grep traceId"已满足排障与演示；要 UI 只需再加 `zipkin-reporter-brave` 依赖 |
| 采样率 | 开发环境 100%，生产环境应降到 10% 减少开销 |
| 版本耦合 | 网关 Filter 依赖 micrometer 的 Reactor Context 键名 `micrometer.observation`，升级大版本时需回归一次 |

---

## 提交信息

- commit：`b47bb62`
- 改动：11 个文件（4 个 pom + 4 个 yml + 1 个新增 Filter + 2 份文档）
- 文档：`docs/00-开发日志.md` 新增 STEP-37；`docs/05-二期进展开发文档.md` 新增第十五章
- 累计未推送本地 commit：**11 个**（需经 GitHub Desktop 推送，命令行被墙）
