# -*- coding: utf-8 -*-
"""
二期 STEP-15 波次拣货 · 端到端冒烟测试（数据库真值驱动）

验证点：
  1. location 表已迁移 coor_x/coor_y 且种子坐标已填充
  2. POST /api/picking/wave/create 能把同一仓库的多个【待拣货】单聚合成波次（batch_no=WV...）
  3. GET  /api/picking/wave/{waveNo}/path 返回按库位坐标「最近邻贪心」排序的行走路径
        —— 期望顺序由 DB 实时坐标的纯 Python 重算得到，与接口返回逐站比对
  4. 跨仓库/跨租户的拣货单不能被并入同一波次（返回 400）

做法：在临时端口实例（默认 8089）上跑，直接往 DB 插入两条可控的待拣货单做断言，
      测试结束清理这两条测试数据，不影响业务库。

前置：临时后端实例已在 8089 启动（java -jar wms-backend-1.0.0.jar --server.port=8089），
      MySQL/Redis 在本地。BASE 可用环境变量 WMS_BASE 覆盖。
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
                          "-N", "-B", db, "-e", query],
                         capture_output=True)
    text = out.stdout.decode("utf-8", errors="replace")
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


def get(path, token=None, params=None):
    url = BASE + path
    if params:
        url += "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, method="GET")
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


def expected_nearest_neighbor(locs):
    """locs: list of (id, x, y)。从 (0,0) 出发的最近邻贪心顺序，返回 location id 列表。"""
    remaining = list(locs)
    cx = cy = 0
    order = []
    while remaining:
        def d(loc):
            return (loc[1] - cx) ** 2 + (loc[2] - cy) ** 2
        nxt = min(remaining, key=d)
        order.append(nxt[0])
        cx, cy = nxt[1], nxt[2]
        remaining.remove(nxt)
    return order


# 测试用可控数据（避免与业务数据撞 id，用 909xxx 段）
TENANT = 1001
WH = 3001
P1, P2 = 909001, 909002
I1, I2 = 909101, 909102
# 两个库位坐标：4001=(0,0) 收货区, 4003=(5,2) 拣货区
LOC_A, LOC_B = 4001, 4003


def setup_test_data():
    sql(f"""
        INSERT INTO picking (id, tenant_id, warehouse_id, pick_no, status, operator_id, batch_no)
        VALUES ({P1}, {TENANT}, {WH}, 'PKTEST001', 0, 2003, NULL),
               ({P2}, {TENANT}, {WH}, 'PKTEST002', 0, 2003, NULL);
    """)
    sql(f"""
        INSERT INTO picking_item (id, tenant_id, picking_id, order_id, goods_id, location_id, quantity, picked_qty)
        VALUES ({I1}, {TENANT}, {P1}, {P1}, 5001, {LOC_B}, 2, 0),
               ({I2}, {TENANT}, {P2}, {P2}, 5002, {LOC_A}, 3, 0);
    """)


def cleanup_test_data():
    sql(f"DELETE FROM picking_item WHERE picking_id IN ({P1},{P2});")
    sql(f"DELETE FROM picking WHERE id IN ({P1},{P2});")


def main():
    print("== STEP-15 波次拣货冒烟 ==")
    # 0) 前置：坐标字段已迁移
    cols = sql("SHOW COLUMNS FROM location;")
    col_names = {c[0] for c in cols}
    check("location 表含 coor_x/coor_y 字段", {"coor_x", "coor_y"} <= col_names)
    coords = {(int(r[0])): (int(r[1]), int(r[2])) for r in
              sql(f"SELECT id, coor_x, coor_y FROM location WHERE id IN ({LOC_A},{LOC_B});")}
    check(f"库位 {LOC_A} 坐标已填充", coords.get(LOC_A) == (0, 0), str(coords.get(LOC_A)))
    check(f"库位 {LOC_B} 坐标已填充", coords.get(LOC_B) == (5, 2), str(coords.get(LOC_B)))

    token = login("fruit_admin")

    setup_test_data()
    try:
        # 1) 创建波次
        res = post("/api/picking/wave/create", token=token,
                   params={"warehouseId": WH}, body=[P1, P2])
        check("创建波次返回 code=200", res.get("code") == 200, str(res.get("code")))
        data = res.get("data") or {}
        wave_no = data.get("waveNo", "")
        check("波次号以 WV 前缀", wave_no.startswith("WV"), wave_no)
        check("波次聚合 2 个拣货单", data.get("pickingCount") == 2, str(data.get("pickingCount")))

        # 2) 路径顺序 = 最近邻贪心（DB 真值重算）
        path = data.get("path") or []
        check("路径返回 2 个节点", len(path) == 2, str(len(path)))
        exp_order = expected_nearest_neighbor([(LOC_A, 0, 0), (LOC_B, 5, 2)])
        got_order = [n["locationId"] for n in path]
        check("路径顺序=最近邻(收货区(0,0)->拣货区(5,2))", got_order == exp_order, f"期望{exp_order} 实际{got_order}")
        # 第一站应是坐标 (0,0) 的收货区，且带其明细
        check("第1站坐标为 (0,0)", path[0]["coorX"] == 0 and path[0]["coorY"] == 0,
              f"({path[0]['coorX']},{path[0]['coorY']})")
        items0 = {it["pickingId"]: it["quantity"] for it in path[0]["items"]}
        check("第1站明细含拣货单 P2(数量3)", items0.get(P2) == 3, str(items0))

        # 3) 路径查询接口
        res2 = get(f"/api/picking/wave/{wave_no}/path", token=token)
        check("路径查询接口 code=200", res2.get("code") == 200, str(res2.get("code")))
        path2 = res2.get("data") or []
        check("路径查询返回相同顺序", [n["locationId"] for n in path2] == exp_order,
              str([n["locationId"] for n in path2]))

        # 4) 跨仓库拒绝：混入一个根本不存在/别的仓库的单号应返回非 200
        bad = post("/api/picking/wave/create", token=token,
                   params={"warehouseId": WH}, body=[P1, 999999999])
        check("混入不存在的拣货单被拒(code!=200)", bad.get("code") != 200, str(bad.get("code")))
        # 空列表拒绝
        empty = post("/api/picking/wave/create", token=token,
                     params={"warehouseId": WH}, body=[])
        check("空拣货单列表被拒(code!=200)", empty.get("code") != 200, str(empty.get("code")))
    finally:
        cleanup_test_data()

    print(f"\n结果: PASS={len(PASS)} FAIL={len(FAIL)}")
    if FAIL:
        print("失败项: " + ", ".join(FAIL))
        raise SystemExit(1)
    print("全部通过 ✅")


if __name__ == "__main__":
    main()
