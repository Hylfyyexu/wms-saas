# STEP-18 · BI 数据分析大屏 — 交付概览

> 二期里程碑 STEP-18 完成。与 M4 工作台 Dashboard（前端客户端聚合）**互补而非重复**：本里程碑走**服务端实时聚合**，口径统一、可被 Agent / 导出复用，且随数据增长不会因前端拉全量明细而变慢。

## 做了什么

**后端（服务端聚合，零自定义 SQL）**
- `service/StatisticsService.java`：6 个租户内内存聚合方法——`overview`(KPI) / `inOutTrend`(出入库趋势) / `warehouseStock`(各仓库存) / `slowMoving`(滞销 TOP) / `movingRate`(动销率) / `lowStock`(低库存预警)。全部走 `LambdaQueryWrapper` + `Map.merge`，租户隔离由 `TenantLineInnerInterceptor` 自动拼 `tenant_id`。
- `controller/StatisticsController.java`：`/api/statistics/*` 6 个 GET 接口。

**前端（大屏页）**
- `api/statistics.ts`：6 接口 + 类型定义。
- `views/analysis/StatisticsView.vue`：6 KPI 卡 + 出入库趋势折线（7/30 日切换）+ 动销率仪表盘 + 各仓库库存柱状 + 滞销 TOP 横向条 + 低库存预警表（含「生成补货入库」预留入口）。
- `router/index.ts` + `layout/MainLayout.vue`：新增「BI 数据分析」路由与侧边栏菜单。

**文档 / 脚本**
- `docs/05-二期进展开发文档.md`：STEP-18 标记 ✅ 并补交付物清单（注明 PDF 导出未做）。
- `docs/00-开发日志.md`：新增 STEP-25 记录（目标/改动/逻辑/验证/下一步）。
- `wms_statistics_smoke.py`：27 项 DB 真值驱动冒烟脚本。

## 指标口径
- 在库量 = Σquantity；可用量 = Σ(quantity − frozen)。
- 出入库趋势：取自 `inventory_log`（IN 取正、OUT 取绝对值），按天连续归并。
- 动销率 = 统计窗口内产生过 OUT 流水的上架 SKU 数 / 上架 SKU 总数。
- 滞销 TOP = 距最近一次库存流水天数最长（从未动销排最前，warning 红/黄/绿 = 60/30 天）。

## 验证（DB 真值驱动，27/27 PASS）
- `mvn -o compile` ✓（125 源）、`npm run build`（vue-tsc + vite）✓。
- 另起临时实例 `--server.port=8089`（共享同一 MySQL/Redis，不动用户 8080）→ 跑 `wms_statistics_smoke.py` **27/27 PASS**，含租户隔离交叉验证：overview 仓库数 / SKU 数 = DB 直查 `tenant_id=1001 AND is_deleted=0`（与 @TableLogic 口径一致）；Σ各仓可用 = overview 可用；低库存每条 availableQty < safetyStock 且缺口自洽；动销率 movingSku ≤ totalSku 且 rate 计算正确。
- 验证后已停 8089 实例、清理 `run-8089.log`，确认 8080 仍 200。

## 提交状态
- 本地提交 `a745c3e`（9 文件 +1058/−1）。README 未改动（按项目约定二期完善后再重写）。
- 未推送（命令行直连 GitHub 被墙，待用户在 GitHub Desktop 推送）。累计未推送：`dbeb802`(STEP-15) + `a745c3e`(STEP-18)。

## 遗留 / 下一步
- PDF 导出未做（原里程碑含），列入后续。
- 用户 8080 仍是旧代码，需重新联网打 jar 部署后 BI 接口 / 大屏页才对 UI 生效。
- 下一步候选：STEP-19 Agent 增强（RAG 客服 / 销量预测 / 报表自然语言生成，复用本次 statistics 聚合能力）；STEP-16/17 需平台 OAuth 凭据（本机无），暂跳过。

---

# STEP-19 · Agent 增强（复用 statistics 聚合的 3 个新工具）— 已交付

> 追加在 STEP-18 之后的二期里程碑。全部复用 `StatisticsService` 聚合结果，**零新增表、零新增基础设施（不含向量库）**，且可经 `AgentToolTestController` 绕过大模型直接验证。

## 做了什么
- `agent/ToolExecutor.java`：`execute` 的 switch 加 3 分支 `generate_bi_report` / `forecast_sales` / `search_knowledge`；新增 `generateBiReport` / `forecastSales` / `searchKnowledge` + helpers `avgOf` / `nullToZero`；注入 `StatisticsService` 与 `WmsOrderMapper`。
- `agent/ToolRegistry.java`：`@PostConstruct init()` 注册 `biReportTool()` / `forecastSalesTool()` / `searchKnowledgeTool()`（Function-Call param schema）。
- `agent/AgentService.java`：`systemPrompt` 增补 3 个工具描述 + 3 个典型任务（报表生成 / 销量预测 / 知识检索）。
- 文档 / 脚本：`docs/05` 标记 STEP-19 ✅、`docs/00` 新增 STEP-26 记录、`wms_agent_step19_smoke.py`（19 项直测脚本）。

## 三个工具的能力
- `generate_bi_report`：聚合 overview + 各仓库存 + 滞销 TOP + 动销率 + 低库存 TOP，输出 `kpis / warehouseStock / slowMovingTop / movingRate / lowStockTop / suggestions`（智能补货建议 = TOP3 缺口 SKU + TOP3 红色滞销 + 动销率健康建议），让自然语言报表有结构化底座。
- `forecast_sales`：从 `inventory_log` OUT 流水按 SKU 算「日均出库量」，`predictedNext7 = round(日均值 × 7)`；趋势 = 近 7 日均值 vs 前 7 日均值（up/down/flat）。
- `search_knowledge`：轻量 RAG，对 `goods`(name/sku_code) 与 `wms_order`(buyer_name/order_no/address/remark) 做关键字 `LIKE`，租户隔离由 `TenantLineInnerInterceptor` 自动保证。

## 验证（DB 真值驱动，19/19 PASS）
- `mvn -o compile` ✓（125 源）；联网打 jar → 临时实例 `--server.port=8089` → 经 `AgentToolTestController` 跑 `wms_agent_step19_smoke.py` **19/19 PASS**：报表结构完整且 suggestions 非空；预测 `predictedNext7 ∈ [0, 历史总量]` 且 trend 合法；`search_knowledge` 用 `FRU-APL-001` 命中本租户（tenant=1001）真实商品。验证后已停 8089、清 temp log，8080 仍 200。

## 提交状态
- 本地提交 `548e741`（7 文件 +384/−1，含自动生成的 `wms-front/src/components.d.ts` 补 `ElEmpty`）。README 未改动。
- 累计未推送：`dbeb802`(STEP-15) + `a745c3e`(STEP-18) + `548e741`(STEP-19)，待用户在 GitHub Desktop 推送。

## 遗留 / 下一步
- 向量库版 RAG（语义检索）未做（当前 keyword LIKE）；PDF 导出未做（同 STEP-18）。
- STEP-16/17 需平台 OAuth 凭据（本机无），暂跳过；下一候选 STEP-20 微服务拆分，或先 GitHub Desktop 推送累计提交。
