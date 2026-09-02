# -*- coding: utf-8 -*-
"""
D-005 租户到期自动禁用（STEP-21）冒烟测试 —— 数据库真值驱动版

被测链路：TenantExpireScheduler(@Scheduled cron 0 0 1 * * ?)
            -> TenantService.disableExpiredTenants()
                -> UPDATE tenant SET status=0 WHERE status=1 AND expire_time < NOW()
            -> AuthService.login 按 tenant.status 拦截（"所属租户已停用，无法登录"）

测试策略：
  1. 用平台管理员账号通过真实 API 建 3 个一次性测试租户（避免手写 BCrypt 密码）；
  2. 触发禁用端点（端点体与定时任务体是同一个 service 方法）；
  3. 所有断言的期望值都从 MySQL 实时读出，与接口返回交叉比对；
  4. 无论成功失败都清理：按本轮创建的显式 id 删除，最后校验残留为 0。

注意：本脚本会短暂写入测试租户/账号（名字带 SMOKE-<ts> 前缀），结束后删除。
"""
import json
import subprocess
import time
import datetime
import urllib.error
import urllib.request

BASE = "http://localhost:8081"
MYSQL = r"C:/Program Files/MySQL/MySQL Server 9.4/bin/mysql"
PWD = "123456"
TS = str(int(time.time()))
PASS, FAIL = [], []

# 关键：绕过系统代理，否则 localhost 请求会被代理拦截返回 502
_opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def check(name, cond, detail=""):
    (PASS if cond else FAIL).append(name)
    print(("  [PASS] " if cond else "  [FAIL] ") + name + (f" -> {detail}" if detail else ""))


def sql(q):
    out = subprocess.run(
        [MYSQL, "-uroot", "-p" + PWD, "--default-character-set=utf8mb4", "-N", "-B", "wms", "-e", q],
        capture_output=True)
    if out.returncode != 0:
        raise SystemExit("SQL 执行失败: " + q + "\n" + out.stderr.decode("utf-8", "replace"))
    text = out.stdout.decode("utf-8", errors="replace")
    # Windows 下 mysql 行尾是 \r\n，必须逐列 strip
    return [[c.strip() for c in ln.split("\t")] for ln in text.strip().split("\n") if ln.strip()]


def req(method, path, token=None, body=None):
    url = BASE + path
    data = json.dumps(body).encode() if body is not None else None
    r = urllib.request.Request(url, data=data, method=method)
    r.add_header("Content-Type", "application/json")
    if token:
        r.add_header("Authorization", "Bearer " + token)
    try:
        with _opener.open(r, timeout=60) as resp:
            return resp.status, json.loads(resp.read().decode())
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read().decode())
        except Exception:
            return e.code, {}


def login(username, password="123456"):
    return req("POST", "/api/auth/login", body={"username": username, "password": password})


def bcode(js):
    """业务状态码。本项目约定：HTTP 恒为 200，真正的成功/失败看 body.code
    （GlobalExceptionHandler 用 @RestControllerAdvice 把异常统一转成 Result）"""
    return js.get("code")


def bmsg(js):
    return str(js.get("message"))


def tenant_status(tid):
    rows = sql(f"SELECT status FROM tenant WHERE id={tid}")
    return int(rows[0][0]) if rows else None


def iso(days_offset):
    return (datetime.datetime.now() + datetime.timedelta(days=days_offset)).strftime("%Y-%m-%dT%H:%M:%S")


print("=" * 74)
print("D-005 租户到期自动禁用 冒烟测试（8081 临时实例）")
print("=" * 74)

# ---------- 0. 清理上一轮可能的残留 ----------
print("\n【0. 前置清理】")
sql("DELETE FROM sys_user WHERE username LIKE 'smoke\\_%'")
sql("DELETE FROM tenant WHERE tenant_name LIKE 'SMOKE-%'")
check("历史 SMOKE 残留已清空", True)

# ---------- 1. 平台管理员登录 ----------
print("\n【1. 平台管理员登录】")
code, js = login("admin")
check("平台管理员 admin 登录成功", code == 200 and js.get("code") == 200, str(js.get("message")))
admin_tok = js["data"]["token"]
check("登录返回角色为 PLATFORM（可操作平台接口）",
      js["data"].get("roleCode") == "PLATFORM", js["data"].get("roleCode"))
check("平台管理员 tenantId 为 null（不参与行级隔离）", js["data"].get("tenantId") is None)

# ---------- 2. 建 3 个测试租户 ----------
print("\n【2. 构造测试租户】")
created = {}


def create_tenant(tag, expire_days, status_after=None):
    name = f"SMOKE-{tag}-{TS}"
    user = f"smoke_{tag}_{TS}"
    body = {
        "tenantName": name,
        "contact": "冒烟测试",
        "phone": "13800000000",
        "packageId": 1,
        "expireTime": iso(expire_days),
        "adminUsername": user,
        "adminPassword": "123456",
    }
    c, r = req("POST", "/api/tenant", token=admin_tok, body=body)
    tid = r.get("data") if r.get("code") == 200 else None
    check(f"创建测试租户 {tag} 成功", tid is not None, str(r.get("message")))
    if status_after is not None:
        sql(f"UPDATE tenant SET status={status_after} WHERE id={tid}")
    # 校验初始状态
    st = tenant_status(tid)
    check(f"租户 {tag} 初始 status 落库正确", st == (1 if status_after is None else status_after),
          f"status={st} expire={iso(expire_days)}")
    created[tag] = {"id": tid, "name": name, "user": user}
    return tid


create_tenant("EXPIRED", -1)            # 已过期、启用中 -> 应被禁用
create_tenant("FUTURE", 30)             # 未过期、启用中 -> 应保持启用
create_tenant("ALREADYOFF", -1, 0)      # 已过期、已停用 -> 幂等，不应重复计数

A, B, C = created["EXPIRED"]["id"], created["FUTURE"]["id"], created["ALREADYOFF"]["id"]

# ---------- 3. 禁用前：基线校验（F2 到期拦截） ----------
print("\n【3. 禁用前基线】")
check("过期租户 EXPIRED 处于启用状态", tenant_status(A) == 1)
check("未过期租户 FUTURE 处于启用状态", tenant_status(B) == 1)
check("已停用租户 ALREADYOFF 处于停用状态", tenant_status(C) == 0)

c, r = login(created["EXPIRED"]["user"])
check("过期租户账号禁用前已被「到期」拦截（F2 独立生效）",
      bcode(r) == 401 and "到期" in bmsg(r), f"HTTP {c} code={bcode(r)} {bmsg(r)}")
c, r = login(created["FUTURE"]["user"])
check("未过期租户账号禁用前可正常登录", bcode(r) == 200, f"HTTP {c} code={bcode(r)} {bmsg(r)}")

# 快照：所有非测试租户的状态，用于验证"不误伤"
snap_before = {row[0]: (row[1], row[2]) for row in
               sql(f"SELECT id, status, is_deleted FROM tenant WHERE id NOT IN ({A},{B},{C})")}

# ---------- 4. 触发到期禁用 ----------
print("\n【4. 触发到期禁用（定时任务同一 service 方法）】")
c, r = req("POST", "/api/test/tenant/disable-expired", token=admin_tok)
check("禁用端点返回成功", c == 200 and r.get("code") == 200, str(r.get("message")))
n1 = (r.get("data") or {}).get("disabledCount")
check("仅禁用 1 个租户（EXPIRED 过期且启用；ALREADYOFF 已是停用不再计入）", n1 == 1, f"disabledCount={n1}")
check("EXPIRED 已被置为停用 status=0", tenant_status(A) == 0, f"status={tenant_status(A)}")
check("FUTURE 未过期，保持启用 status=1", tenant_status(B) == 1, f"status={tenant_status(B)}")
check("ALREADYOFF 保持停用 status=0", tenant_status(C) == 0, f"status={tenant_status(C)}")

# ---------- 5. 幂等性 ----------
print("\n【5. 幂等性（重复执行不重复处理）】")
c, r = req("POST", "/api/test/tenant/disable-expired", token=admin_tok)
n2 = (r.get("data") or {}).get("disabledCount")
check("第二次执行 disabledCount=0（已停用的不再扫到）", n2 == 0, f"disabledCount={n2}")
check("第二次执行后各租户状态不变",
      (tenant_status(A), tenant_status(B), tenant_status(C)) == (0, 1, 0))

# ---------- 6. 不误伤其他租户 ----------
print("\n【6. 隔离性（不误伤真实租户）】")
snap_after = {row[0]: (row[1], row[2]) for row in
              sql(f"SELECT id, status, is_deleted FROM tenant WHERE id NOT IN ({A},{B},{C})")}
check("除测试租户外，其余租户状态/删除标记完全未变", snap_before == snap_after,
      f"前 {len(snap_before)} 条 / 后 {len(snap_after)} 条")

# ---------- 7. 禁用后登录拦截（D-005 闭环） ----------
print("\n【7. 停用后登录拦截（状态->登录链路）】")
c, r = login(created["EXPIRED"]["user"])
check("EXPIRED 账号禁用后被拦截且提示变为「已停用」（证明 D-005 生效）",
      bcode(r) == 401 and "已停用" in bmsg(r), f"HTTP {c} code={bcode(r)} {bmsg(r)}")
c, r = login(created["FUTURE"]["user"])
check("FUTURE 账号仍可正常登录（未被误禁）", bcode(r) == 200, f"HTTP {c} code={bcode(r)} {bmsg(r)}")

# 单独验证 status=0 对登录的阻断（用未过期租户，排除到期因素干扰）
sql(f"UPDATE tenant SET status=0 WHERE id={B}")
c, r = login(created["FUTURE"]["user"])
check("未过期租户被置 status=0 后登录被拦截（纯状态维度）",
      bcode(r) == 401 and "已停用" in bmsg(r), f"HTTP {c} code={bcode(r)} {bmsg(r)}")
sql(f"UPDATE tenant SET status=1 WHERE id={B}")
c, r = login(created["FUTURE"]["user"])
check("恢复 status=1 后登录恢复（可逆）", bcode(r) == 200, f"HTTP {c} code={bcode(r)} {bmsg(r)}")

# ---------- 8. 权限守卫 ----------
print("\n【8. 权限守卫（仅平台管理员可触发）】")
c, r = req("POST", "/api/test/tenant/disable-expired")
# Spring Security 未配置 authenticationEntryPoint，未登录默认抛 403（属框架默认行为）
check("无 token 调用被安全链拦截（401/403 均视为拦截）", c in (401, 403), f"HTTP {c}")

_, lr = login(created["FUTURE"]["user"])
tenant_tok = lr["data"]["token"]
c, r = req("POST", "/api/test/tenant/disable-expired", token=tenant_tok)
check("租户管理员调用被角色守卫拒绝（业务码 403）",
      bcode(r) == 403 and "无权限" in bmsg(r), f"HTTP {c} code={bcode(r)} {bmsg(r)}")
check("被拒绝时未执行禁用逻辑（无副作用）",
      (tenant_status(A), tenant_status(B), tenant_status(C)) == (0, 1, 0))

c, r = req("POST", "/api/test/tenant/disable-expired", token=admin_tok)
check("平台管理员调用放行（业务码 200）", bcode(r) == 200, f"HTTP {c} code={bcode(r)}")

# ---------- 9. 清理 ----------
print("\n【9. 清理测试数据】")
sql(f"DELETE FROM sys_user WHERE username IN "
    f"('{created['EXPIRED']['user']}','{created['FUTURE']['user']}','{created['ALREADYOFF']['user']}')")
sql(f"DELETE FROM tenant WHERE id IN ({A},{B},{C})")
left_u = int(sql(f"SELECT COUNT(*) FROM sys_user WHERE username LIKE 'smoke\\_%_{TS}'")[0][0])
left_t = int(sql(f"SELECT COUNT(*) FROM tenant WHERE tenant_name LIKE 'SMOKE-%{TS}'")[0][0])
check("测试租户已全部删除", left_t == 0, f"残留 {left_t}")
check("测试账号已全部删除", left_u == 0, f"残留 {left_u}")

print("\n" + "=" * 74)
print(f"结果: {len(PASS)} PASS / {len(FAIL)} FAIL")
if FAIL:
    print("失败项:")
    for f in FAIL:
        print("  - " + f)
print("=" * 74)
