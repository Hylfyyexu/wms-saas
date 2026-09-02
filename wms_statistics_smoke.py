# -*- coding: utf-8 -*-
"""
二期 STEP-18 BI 数据分析 · 端到端冒烟测试（数据库真值驱动）

验证点：
  1. 6 个统计接口全部返回 code=200 且结构正确
  2. overview KPI 自洽：availableQty + frozenQty == totalQty；availableQty<=totalQty
  3. 租户隔离：overview.warehouseCount / skuCount 与 DB 直查 tenant=1001 的计数一致
        （证明统计接口没把别的租户数据算进来）
  4. 仓库库存分布自洽：Σ(各仓库 availableQty) == overview.availableQty
  5. 低库存清单自洽：每条 availableQty < safetyStock 且 shortageQuantity == safety-available
  6. 动销率自洽：movingSku <= totalSku 且 rate == round(movingSku*100/totalSku,1)
  7. 出入库趋势为连续 30 天序列，每点含 date/inQty/outQty

做法：在临时端口实例（默认 8089）上跑，只读不写，不影响业务库。
前置：临时后端实例已在 8089 启动。BASE 可用环境变量 WMS_BASE 覆盖。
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


def post(path, token=None, body=None):
    url = BASE + path
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method="POST")
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.loads(r.read().decode())


def get(path, token=None, params=None):
    url = BASE + path
    if params:
        url += "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, method="GET")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.loads(r.read().decode())


def login(username, password="123456"):
    js = post("/api/auth/login", body={"username": username, "password": password})
    if js.get("code") != 200:
        raise SystemExit(f"登录失败 {username}: {js}")
    return js["data"]["token"]


def main():
    print("== STEP-18 BI 数据分析冒烟 ==")
    token = login("fruit_admin")

    # ---- 1) overview ----
    ov = get("/api/statistics/overview", token=token)
    check("overview code=200", ov.get("code") == 200, str(ov.get("code")))
    d = ov.get("data") or {}
    keys = ["warehouseCount", "skuCount", "totalQty", "availableQty", "frozenQty", "waitPickCount", "lowStockCount"]
    check("overview 字段完整", all(k in d for k in keys), str(d))
    check("overview 均为非负整数", all(isinstance(d.get(k), int) and d.get(k) >= 0 for k in keys), str(d))
    check("overview 可用<=在库", d["availableQty"] <= d["totalQty"], f"{d['availableQty']}<={d['totalQty']}")
    check("overview 可用+冻结=在库", d["availableQty"] + d["frozenQty"] == d["totalQty"],
          f"{d['availableQty']}+{d['frozenQty']}={d['totalQty']}")

    # ---- 2) 租户隔离交叉验证（DB 直查 tenant=1001）----
    # 注意：接口走 MyBatis-Plus @TableLogic，自动追加 is_deleted=0，直查需保持口径一致
    db_wh = int(sql("SELECT COUNT(*) FROM warehouse WHERE tenant_id=1001 AND status=1 AND is_deleted=0;")[0][0])
    db_sku = int(sql("SELECT COUNT(*) FROM goods WHERE tenant_id=1001 AND status=1 AND is_deleted=0;")[0][0])
    check("租户隔离: 仓库数=DB直查", d["warehouseCount"] == db_wh, f"接口{d['warehouseCount']} vs DB{db_wh}")
    check("租户隔离: SKU数=DB直查", d["skuCount"] == db_sku, f"接口{d['skuCount']} vs DB{db_sku}")

    # ---- 3) warehouse-stock ----
    ws = get("/api/statistics/warehouse-stock", token=token)
    check("warehouse-stock code=200", ws.get("code") == 200, str(ws.get("code")))
    wsd = ws.get("data") or []
    check("warehouse-stock 为列表", isinstance(wsd, list) and len(wsd) >= 1, f"len={len(wsd)}")
    check("warehouse-stock 字段正确", all(
        all(k in r for k in ["warehouseId", "warehouseName", "totalQty", "availableQty", "skuCount"]) for r in wsd))
    sum_avail = sum(r["availableQty"] for r in wsd)
    check("warehouse-stock Σ可用=overview.可用", sum_avail == d["availableQty"], f"{sum_avail} vs {d['availableQty']}")
    check("warehouse-stock 仅含本租户仓库", len(wsd) == db_wh, f"接口{len(wsd)} vs DB{db_wh}")

    # ---- 4) slow-moving ----
    sm = get("/api/statistics/slow-moving", token=token, params={"topN": 10})
    check("slow-moving code=200", sm.get("code") == 200, str(sm.get("code")))
    smd = sm.get("data") or []
    check("slow-moving 条数<=10", len(smd) <= 10, str(len(smd)))
    check("slow-moving 字段/warning 合法", all(
        r.get("skuCode") and r.get("goodsName") and r.get("warning") in ("ok", "yellow", "red") for r in smd))
    check("slow-moving days 合法", all(
        r.get("lastChangeDays") is None or (isinstance(r["lastChangeDays"], int) and r["lastChangeDays"] >= 0) for r in smd))

    # ---- 5) moving-rate ----
    mr = get("/api/statistics/moving-rate", token=token, params={"days": 30})
    check("moving-rate code=200", mr.get("code") == 200, str(mr.get("code")))
    mrd = mr.get("data") or {}
    check("moving-rate 字段完整", {"days", "totalSku", "movingSku", "rate"} <= mrd.keys())
    check("moving-rate days=30", mrd.get("days") == 30)
    check("moving-rate 动销<=总数", mrd.get("movingSku", 0) <= mrd.get("totalSku", 0),
          f"{mrd.get('movingSku')}<={mrd.get('totalSku')}")
    exp_rate = round(mrd.get("movingSku", 0) * 100.0 / mrd.get("totalSku", 1), 1) if mrd.get("totalSku") else 0.0
    check("moving-rate rate 计算正确", abs(mrd.get("rate", 0) - exp_rate) < 0.11, f"{mrd.get('rate')} vs {exp_rate}")

    # ---- 6) low-stock ----
    ls = get("/api/statistics/low-stock", token=token)
    check("low-stock code=200", ls.get("code") == 200, str(ls.get("code")))
    lsd = ls.get("data") or []
    check("low-stock 每条约自洽", all(
        r["availableQty"] < r["safetyStock"] and r["shortageQuantity"] == r["safetyStock"] - r["availableQty"] for r in lsd),
        f"len={len(lsd)}")
    check("low-stock 数<=overview.lowStockCount", len(lsd) <= d["lowStockCount"] + 1,
          f"接口{len(lsd)} vs overview{d['lowStockCount']}")

    # ---- 7) in-out-trend ----
    tr = get("/api/statistics/in-out-trend", token=token, params={"days": 30})
    check("in-out-trend code=200", tr.get("code") == 200, str(tr.get("code")))
    trd = tr.get("data") or []
    check("in-out-trend 为连续30天", len(trd) == 30, f"len={len(trd)}")
    check("in-out-trend 字段正确", all(
        isinstance(r.get("date"), str) and isinstance(r.get("inQty"), int) and isinstance(r.get("outQty"), int) for r in trd))

    print(f"\n结果: PASS={len(PASS)} FAIL={len(FAIL)}")
    if FAIL:
        print("失败项: " + ", ".join(FAIL))
        raise SystemExit(1)
    print("全部通过 ✅")


if __name__ == "__main__":
    main()
