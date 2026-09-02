# -*- coding: utf-8 -*-
"""
D-013 Agent 扩展（STEP-20）冒烟测试 —— 数据库真值驱动版

设计原则：不硬编码任何 seed 数值（演示操作会持续改变库存/流水），
全部期望值从 MySQL 实时算出，再与工具返回逐条比对。
覆盖 3 个新工具：query_inventory_log / query_stock_out / get_low_stock_skus
"""
import json
import subprocess
import urllib.request
import urllib.parse

BASE = "http://localhost:8081"
MYSQL = r"C:/Program Files/MySQL/MySQL Server 9.4/bin/mysql"
PASS, FAIL = [], []


def check(name, cond, detail=""):
    (PASS if cond else FAIL).append(name)
    print(("  [PASS] " if cond else "  [FAIL] ") + name + (f" -> {detail}" if detail else ""))


def sql(query):
    """执行 MySQL，返回行列表（每行是字符串数组）"""
    out = subprocess.run([MYSQL, "-uroot", "-p123456", "--default-character-set=utf8mb4",
                          "-N", "-B", "wms", "-e", query],
                         capture_output=True)
    text = out.stdout.decode("utf-8", errors="replace")
    # Windows 下 mysql 行尾是 \r\n，必须逐列 strip，否则仓库编码会带 \r 导致匹配失败
    return [[c.strip() for c in ln.split("\t")]
            for ln in text.strip().split("\n") if ln.strip()]


def post(path, token=None, params=None, body=None):
    url = BASE + path
    if params:
        url += "?" + urllib.parse.urlencode(params)
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method="POST")
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        return json.loads(e.read().decode())


def login(username, password="123456"):
    js = post("/api/auth/login", body={"username": username, "password": password})
    if js.get("code") != 200:
        raise SystemExit(f"登录失败 {username}: {js}")
    return js["data"]["token"]


def tool(token, name, arguments=None):
    js = post("/api/test/agent-tool/execute", token=token,
              params={"tool": name, "arguments": arguments} if arguments else {"tool": name})
    if js.get("code") != 200:
        return None
    return json.loads(js["data"])


def expect_low_stock(tenant_id):
    """按工具语义算期望低库存：仓库×SKU 聚合可用量 < 安全库存"""
    rows = sql(f"""
        SELECT w.warehouse_code, g.sku_code,
               g.safety_stock - IFNULL(SUM(i.quantity - i.frozen_quantity), 0) AS shortage
        FROM warehouse w
        JOIN goods g ON g.tenant_id = w.tenant_id AND g.is_deleted = 0 AND g.status = 1
        LEFT JOIN inventory i ON i.goods_id = g.id AND i.warehouse_id = w.id
             AND i.tenant_id = g.tenant_id AND i.is_deleted = 0
        WHERE w.is_deleted = 0 AND w.tenant_id = {tenant_id}
        GROUP BY w.warehouse_code, g.sku_code, g.safety_stock
        HAVING IFNULL(SUM(i.quantity - i.frozen_quantity), 0) < g.safety_stock
    """)
    return {(r[0], r[1]): int(r[2]) for r in rows}


print("=" * 74)
print("D-013 Agent 工具扩展 冒烟测试 —— 数据库真值驱动（8081 临时实例）")
print("=" * 74)

for tenant, user in ((1001, "fruit_admin"), (1002, "digital_admin")):
    print(f"\n【租户 {tenant} / {user}】")
    tok = login(user)

    # ---------- get_low_stock_skus ----------
    exp = expect_low_stock(tenant)
    r = tool(tok, "get_low_stock_skus")
    got = {(row["warehouseCode"], row["skuCode"]): row["shortageQuantity"]
           for row in r["data"]["lowStockSkus"]}
    print(f"   DB 期望缺货 {len(exp)} 项，工具返回 {len(got)} 项")
    check(f"{tenant} get_low_stock_skus 集合与 DB 真值完全一致", exp == got,
          f"期望 {exp} / 实际 {got}")
    check(f"{tenant} 缺货量数值与 DB 一致（safety - 可用量）",
          all(v == exp[k] for k, v in got.items() if k in exp))
    check(f"{tenant} 每行都满足 可用量 < 安全库存",
          all(row["availableQuantity"] < row["safetyStock"] for row in r["data"]["lowStockSkus"]))
    check(f"{tenant} 返回含 skuCode/仓库/缺货量字段",
          all({"skuCode", "warehouseCode", "availableQuantity",
               "safetyStock", "shortageQuantity"} <= set(row)
              for row in r["data"]["lowStockSkus"]))

    # ---------- query_inventory_log ----------
    n30 = int(sql(f"SELECT COUNT(*) FROM inventory_log WHERE tenant_id={tenant} "
                  f"AND create_time >= NOW() - INTERVAL 30 DAY")[0][0])
    r = tool(tok, "query_inventory_log", '{"days":30}')
    check(f"{tenant} 流水条数与 DB 一致（30天窗口）", r["data"]["count"] == min(n30, 50),
          f"DB={n30} 工具={r['data']['count']}")

    n1 = int(sql(f"SELECT COUNT(*) FROM inventory_log WHERE tenant_id={tenant} "
                 f"AND create_time >= NOW() - INTERVAL 1 DAY")[0][0])
    n365 = int(sql(f"SELECT COUNT(*) FROM inventory_log WHERE tenant_id={tenant} "
                   f"AND create_time >= NOW() - INTERVAL 3650 DAY")[0][0])
    c1 = tool(tok, "query_inventory_log", '{"days":1}')["data"]["count"]
    c365 = tool(tok, "query_inventory_log", '{"days":3650}')["data"]["count"]
    check(f"{tenant} days 时间窗口单调生效（1天 <= 30天 <= 3650天）",
          c1 <= r["data"]["count"] <= c365, f"1天={c1} 30天={r['data']['count']} 全量={c365}")
    check(f"{tenant} days=1 条数与 DB 一致", c1 == min(n1, 50), f"DB={n1} 工具={c1}")
    check(f"{tenant} days=3650 条数与 DB 一致", c365 == min(n365, 50), f"DB={n365} 工具={c365}")

    logs = r["data"]["logs"]
    check(f"{tenant} 流水补全 skuCode（join goods 生效）", all(x["skuCode"] for x in logs))
    check(f"{tenant} 流水补全仓库编码（join warehouse 生效）",
          all(x["warehouseCode"] for x in logs))
    check(f"{tenant} 流水含变动前后数量（滞销/告警分析需要）",
          all("beforeQty" in x and "afterQty" in x and "changeQty" in x for x in logs))

    # changeType 过滤
    if logs:
        ct = logs[0]["changeType"]
        rc = tool(tok, "query_inventory_log", '{"changeType":"%s","days":3650}' % ct)
        check(f"{tenant} changeType={ct} 过滤后类型单一",
              all(x["changeType"] == ct for x in rc["data"]["logs"]))

    # skuCode 过滤
    if logs:
        sku = logs[0]["skuCode"]
        rs = tool(tok, "query_inventory_log", '{"skuCode":"%s","days":3650}' % sku)
        check(f"{tenant} skuCode={sku} 过滤后 SKU 单一",
              all(x["skuCode"] == sku for x in rs["data"]["logs"]))
        check(f"{tenant} skuCode 过滤后条数 <= 全量", rs["data"]["count"] <= c365)

    # ---------- D-014 滞销判定辅助字段 ----------
    sku_row = sql(f"SELECT g.sku_code, MAX(l.create_time) FROM goods g "
                  f"LEFT JOIN inventory_log l ON l.goods_id = g.id AND l.tenant_id = g.tenant_id "
                  f"WHERE g.tenant_id = {tenant} AND g.is_deleted = 0 AND g.status = 1 "
                  f"GROUP BY g.sku_code ORDER BY g.sku_code LIMIT 1")
    if sku_row:
        sku = sku_row[0][0]
        last = sku_row[0][1]
        r = tool(tok, "query_inventory_log", '{"skuCode":"%s","days":3650}' % sku)
        d = r["data"]
        check(f"{tenant} 指定 SKU 时返回 daysSinceLastChange（D-014）",
              "daysSinceLastChange" in d, str(d.get("daysSinceLastChange")))
        if last and last not in ("NULL", "None"):
            db_days = int(sql(f"SELECT DATEDIFF(NOW(), '{last}')")[0][0])
            check(f"{tenant} daysSinceLastChange 与 DB 一致（{sku}）",
                  d.get("daysSinceLastChange") == db_days,
                  f"DB={db_days} 工具={d.get('daysSinceLastChange')}")
        else:
            check(f"{tenant} 从未动销的 SKU 返回 null 而非报错（{sku}）",
                  d.get("daysSinceLastChange") is None)
        if d.get("daysSinceLastChange") is not None and d["daysSinceLastChange"] >= 30:
            check(f"{tenant} 达到阈值时给出 slowMovingHint 预警", "slowMovingHint" in d,
                  str(d.get("slowMovingHint")))

    # ---------- query_stock_out ----------
    r = tool(tok, "query_stock_out")
    check(f"{tenant} query_stock_out 返回 success 且含分页结构",
          r["success"] and "records" in r["data"] and "total" in r["data"])
    out_all = r["data"]["records"]
    check(f"{tenant} 出库单均属本租户（租户隔离）",
          all(x["tenantId"] == tenant for x in out_all), f"共 {len(out_all)} 条")
    r0 = tool(tok, "query_stock_out", '{"status":0}')
    check(f"{tenant} 按 status=0 过滤生效",
          all(x["status"] == 0 for x in r0["data"]["records"]))
    rt = tool(tok, "query_stock_out", '{"type":"SALES"}')
    check(f"{tenant} 按 type=SALES 过滤生效",
          all(x["type"] == "SALES" for x in rt["data"]["records"]))

    # ---------- 仓库过滤 ----------
    whs = [w[0] for w in sql(f"SELECT warehouse_code FROM warehouse WHERE tenant_id={tenant} "
                             f"AND is_deleted=0 ORDER BY id")]
    if whs:
        rw = tool(tok, "get_low_stock_skus", '{"warehouseCode":"%s"}' % whs[0])
        check(f"{tenant} 按仓库 {whs[0]} 过滤后仓库单一",
              all(x["warehouseCode"] == whs[0] for x in rw["data"]["lowStockSkus"]))
        if len(whs) > 1:
            exp_w = {k: v for k, v in exp.items() if k[0] == whs[0]}
            got_w = {(x["warehouseCode"], x["skuCode"]): x["shortageQuantity"]
                     for x in rw["data"]["lowStockSkus"]}
            check(f"{tenant} 单仓库缺货集合与 DB 一致", exp_w == got_w,
                  f"期望 {exp_w} 实际 {got_w}")

print("\n【跨租户隔离】")
t1, t2 = login("fruit_admin"), login("digital_admin")
s1 = {x["skuCode"] for x in tool(t1, "get_low_stock_skus")["data"]["lowStockSkus"]}
s2 = {x["skuCode"] for x in tool(t2, "get_low_stock_skus")["data"]["lowStockSkus"]}
check("两租户低库存 SKU 无交集", not (s1 & s2), f"交集 {s1 & s2}")
check("1001 查 1002 商品 → 友好提示（查不到）",
      "不存在" in str(tool(t1, "query_inventory_log", '{"skuCode":"DIG-CBL-001"}')["data"]))
check("1002 查 1001 商品 → 友好提示（查不到）",
      "不存在" in str(tool(t2, "query_inventory_log", '{"skuCode":"FRU-APL-001"}')["data"]))
o1 = tool(t1, "query_stock_out")["data"]["records"]
check("1001 出库单不含 1002 的单据", all(x["tenantId"] == 1001 for x in o1))

print("\n【健壮性 / 参数兜底】")
t = t1
check("不存在的仓库 → 友好提示",
      "不存在" in str(tool(t, "get_low_stock_skus", '{"warehouseCode":"NOPE"}')["data"]))
check("未知工具 → 不抛异常，返回友好提示",
      "未知工具" in str(tool(t, "not_exist_tool")["data"]))
check("无参数调用 get_low_stock_skus 不报错（required 为空）",
      tool(t, "get_low_stock_skus")["success"] is True)
check("days 传非法值 <=0 时回退默认 30 天（不崩溃）",
      tool(t, "query_inventory_log", '{"days":-5}')["success"] is True)

print("\n" + "=" * 74)
print(f"结果: {len(PASS)} PASS / {len(FAIL)} FAIL")
if FAIL:
    print("失败项:")
    for f in FAIL:
        print("  - " + f)
print("=" * 74)
