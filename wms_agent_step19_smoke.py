# -*- coding: utf-8 -*-
"""
二期 STEP-19 Agent 增强 · 工具直测冒烟（绕过 LLM，直连 ToolExecutor）

验证点：
  1. generate_bi_report：返回结构化报告（kpis / warehouseStock / slowMovingTop / movingRate / lowStockTop / suggestions），且建议非空
  2. forecast_sales：返回按 SKU 的销量预测（items 列表，每条含 predictedNext7 / trend），predictedNext7>=0
  3. search_knowledge：按关键词检索商品/订单（用 DB 直查的真实 skuCode 检索，断言能命中本租户商品）

做法：通过 STEP-20 预留的 AgentToolTestController（POST /api/test/agent-tool/execute?tool=...）
      以当前登录租户身份直接执行工具，验证「工具名→执行→JSON」链路与结构。
      临时端口实例（默认 8089）跑，共享同一 MySQL/Redis，不动用户 8080。
"""
import os
import json
import subprocess
import urllib.request
import urllib.parse

BASE = os.environ.get("WMS_BASE", "http://localhost:8089")
MYSQL = r"C:/Program Files/MySQL/MySQL Server 9.4/bin/mysql"
PASS, FAIL = [], []


def check(name, cond, detail=""):
    (PASS if cond else FAIL).append(name)
    print(("  [PASS] " if cond else "  [FAIL] ") + name + (f" -> {detail}" if detail else ""))


def sql(query, db="wms"):
    out = subprocess.run([MYSQL, "-uroot", "-p123456", "--default-character-set=utf8mb4",
                          "-N", "-B", db, "-e", query], capture_output=True)
    return [[c.strip() for c in ln.split("\t")]
            for ln in out.stdout.decode("utf-8", errors="replace").strip().split("\n") if ln.strip()]


def post(path, token=None, params=None, body=None):
    url = BASE + path
    if params:
        url += "?" + urllib.parse.urlencode(params)
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method="POST")
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.loads(r.read().decode())


def login(username, password="123456"):
    js = post("/api/auth/login", body={"username": username, "password": password})
    if js.get("code") != 200:
        raise SystemExit(f"登录失败 {username}: {js}")
    return js["data"]["token"]


def run_tool(tool, token, arguments=None):
    """调用 AgentToolTestController 直接执行工具，返回解析后的 data 对象。"""
    params = {"tool": tool}
    if arguments is not None:
        params["arguments"] = json.dumps(arguments)
    js = post("/api/test/agent-tool/execute", token=token, params=params)
    if js.get("code") != 200:
        raise SystemExit(f"工具 {tool} 执行失败: {js}")
    # data 是 ToolExecutor.ok() 返回的 JSON 字符串，需再解析一层
    inner = js["data"]
    if isinstance(inner, str):
        inner = json.loads(inner)
    return inner


def main():
    print("== STEP-19 Agent 增强冒烟 ==")
    token = login("fruit_admin")

    # ---- 1) generate_bi_report ----
    rep = run_tool("generate_bi_report", token)
    check("generate_bi_report success=true", rep.get("success") is True, str(rep.get("success")))
    d = rep.get("data") or {}
    for k in ["kpis", "warehouseStock", "slowMovingTop", "movingRate", "lowStockTop", "suggestions"]:
        check(f"report 含 {k}", k in d, str(list(d.keys())))
    check("report.suggestions 非空", isinstance(d.get("suggestions"), list) and len(d["suggestions"]) > 0,
          f"len={len(d.get('suggestions') or [])}")
    kpis = d.get("kpis") or {}
    check("report.kpis 字段完整", {"warehouseCount", "skuCount", "totalQty", "availableQty", "lowStockCount"} <= kpis.keys())

    # ---- 2) forecast_sales ----
    fc = run_tool("forecast_sales", token, {"days": 30, "topN": 10})
    check("forecast_sales success=true", fc.get("success") is True)
    items = fc.get("data", {}).get("items") or []
    check("forecast.items 为列表", isinstance(items, list))
    check("forecast 每条含预测字段", all(
        all(x in it for x in ["skuCode", "goodsName", "predictedNext7", "trend"]) for it in items))
    check("forecast.predictedNext7 均>=0", all(it["predictedNext7"] >= 0 for it in items), f"len={len(items)}")
    check("forecast.trend 取值合法", all(it["trend"] in ("up", "down", "flat") for it in items))
    # 交叉验证：预测总量应不超过历史总出库（趋势为平直时）
    for it in items:
        check(f"forecast {it['skuCode']} 预测<=历史总量", it["predictedNext7"] <= max(it["totalOut"], 1),
              f"预测{it['predictedNext7']} 总量{it['totalOut']}")

    # ---- 3) search_knowledge（用 DB 直查的真实 skuCode 检索）----
    real_sku = sql("SELECT sku_code FROM goods WHERE tenant_id=1001 AND is_deleted=0 LIMIT 1;")
    if real_sku:
        kw = real_sku[0][0]
        sk = run_tool("search_knowledge", token, {"keyword": kw})
        check("search_knowledge success=true", sk.get("success") is True)
        sd = sk.get("data") or {}
        check("search_knowledge 命中本租户商品", sd.get("goodsCount", 0) >= 1, f"goodsCount={sd.get('goodsCount')} keyword={kw}")
        check("search_knowledge 商品含 skuCode", any(g.get("skuCode") == kw for g in sd.get("goods", [])))
    else:
        check("search_knowledge 前置：存在可检索 SKU", False, "DB 无 tenant=1001 商品")

    print(f"\n结果: PASS={len(PASS)} FAIL={len(FAIL)}")
    if FAIL:
        print("失败项: " + ", ".join(FAIL))
        raise SystemExit(1)
    print("全部通过 ✅")


if __name__ == "__main__":
    main()
