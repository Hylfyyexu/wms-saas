# -*- coding: utf-8 -*-
"""
D-005 租户到期自动禁用（STEP-21）冒烟测试 —— 8081 临时实例

验证链路：
  1. 定时核心 disableExpiredTenants()：仅禁用「status=1 且 expire_time<now」的租户
  2. 正常租户（未过期）不受影响
  3. 幂等性：重复触发不再产生变更
  4. 登录联动：过期租户被禁用后，其账号登录被拒（复用 STEP-19 链路）
  5. 权限：TenantTestController 仅平台管理员可调（角色拦截）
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
    return post("/api/auth/login", body={"username": username, "password": password})


print("=" * 74)
print("D-005 租户到期自动禁用 冒烟测试（8081 临时实例）")
print("=" * 74)

TEST_TENANT_NAME = "SMOKE-EXPIRE-TEST"
TEST_ADMIN = "smoke_expire_admin"
# tenant.id / sys_user.id 无自增（应用层用雪花 ID），测试用 999xxx 显式指定，避免与真实数据冲突
TID, UID = 999001, 999001

# ---------- 0. 环境预清理（幂等可重跑） ----------
sql(f"DELETE FROM sys_user WHERE id={UID} OR username='{TEST_ADMIN}'")
sql(f"DELETE FROM tenant WHERE id={TID} OR tenant_name='{TEST_TENANT_NAME}'")

# 记录正常租户初始状态
normal_before = {r[0]: r[1] for r in sql(
    "SELECT id, status FROM tenant WHERE id IN (1001,1002) AND is_deleted=0")}
print(f"\n正常租户初始状态: {normal_before}")

# ---------- 1. 构造测试数据：一个过期租户 + 其管理员账号 ----------
# 复用 fruit_admin 的密码 hash（明文同为 123456），避免脚本里再算 bcrypt
pwd_hash = sql("SELECT password FROM sys_user WHERE username='fruit_admin'")[0][0]
role_id = sql("SELECT id FROM sys_role WHERE role_code='TENANT_ADMIN'")[0][0]

sql(f"""INSERT INTO tenant (id, tenant_name, contact, phone, package_id, expire_time, status)
        VALUES ({TID}, '{TEST_TENANT_NAME}', '冒烟测试', '13800000000', 1,
                DATE_SUB(NOW(), INTERVAL 5 DAY), 1)""")
tid = int(sql(f"SELECT id FROM tenant WHERE tenant_name='{TEST_TENANT_NAME}'")[0][0])
assert tid == TID
sql(f"""INSERT INTO sys_user (id, username, password, nickname, role_id, tenant_id, status)
        VALUES ({UID}, '{TEST_ADMIN}', '{pwd_hash}', '冒烟过期租户管理员', {role_id}, {tid}, 1)""")
print(f"已插入过期租户 id={tid}（expire_time=5天前, status=1）+ 管理员 {TEST_ADMIN}")

# ---------- 2. 触发前：过期租户管理员还能登录吗？ ----------
#    expire_time 已过期 → AuthService.login 的 F2 拦截应直接拒绝（无需等到禁用）
js = login(TEST_ADMIN)
check("过期租户账号在禁用前登录即被拒（F2 到期拦截）", js.get("code") != 200,
      f"code={js.get('code')} msg={js.get('message')}")

# ---------- 3. 权限验证：租户管理员不能调禁用端点 ----------
t_admin = login("fruit_admin")
check("fruit_admin 登录成功（未过期租户正常登录）", t_admin.get("code") == 200)
tok = t_admin["data"]["token"]
js = post("/api/test/tenant/disable-expired", token=tok)
check("租户管理员调用禁用端点被拒（角色拦截 403）", js.get("code") == 403,
      f"code={js.get('code')} msg={js.get('message')}")

# ---------- 4. 平台管理员触发禁用 ----------
p = login("admin")
check("平台管理员 admin 登录成功", p.get("code") == 200)
ptok = p["data"]["token"]
js = post("/api/test/tenant/disable-expired", token=ptok)
check("平台管理员调用禁用端点成功", js.get("code") == 200, str(js.get("data")))
n = js.get("data", {}).get("disabledCount", 0) if isinstance(js.get("data"), dict) else 0
check("disabledCount >= 1（至少禁用了测试租户）", n >= 1, f"disabledCount={n}")

# ---------- 5. 数据库真值断言 ----------
row = sql(f"SELECT status FROM tenant WHERE id={tid}")[0][0]
check("过期租户 status 已置 0（1 → 0）", row == "0", f"status={row}")

normal_after = {r[0]: r[1] for r in sql(
    "SELECT id, status FROM tenant WHERE id IN (1001,1002) AND is_deleted=0")}
check("正常租户 1001/1002 状态不变（仍为 1）", normal_after == normal_before,
      f"before={normal_before} after={normal_after}")

# ---------- 6. 幂等性：再触发一次 ----------
js = post("/api/test/tenant/disable-expired", token=ptok)
n2 = js.get("data", {}).get("disabledCount", 0) if isinstance(js.get("data"), dict) else 0
check("幂等：第二次触发 disabledCount=0（已禁用的不再扫到）", js.get("code") == 200 and n2 == 0,
      f"disabledCount={n2}")

# ---------- 7. 禁用后登录：换成「未过期但被禁用」路径再验一次 ----------
#    把测试租户 expire_time 改到未来，但 status 已是 0 → 登录应被「已停用」拦截
sql(f"UPDATE tenant SET expire_time = DATE_ADD(NOW(), INTERVAL 1 YEAR) WHERE id={tid}")
js = login(TEST_ADMIN)
check("被禁用租户（已续期但 status=0）账号登录被拒（F1 停用拦截）", js.get("code") != 200,
      f"code={js.get('code')} msg={js.get('message')}")
check("停用拦截提示含「停用」语义",
      "停用" in (js.get("message") or ""), f"msg={js.get('message')}")

# ---------- 8. 边界：expire_time 为 NULL 的租户不应被禁用 ----------
#    （NULL 表示永久有效，SQL 的 lt 比较天然跳过 NULL —— 这里验证语义）
sql(f"UPDATE tenant SET expire_time=NULL, status=1 WHERE id={tid}")
js = post("/api/test/tenant/disable-expired", token=ptok)
row = sql(f"SELECT status FROM tenant WHERE id={tid}")[0][0]
check("expire_time=NULL（永久）租户不被禁用", row == "1", f"status={row}")

# ---------- 9. 清理测试数据 ----------
sql(f"DELETE FROM sys_user WHERE id={UID} OR username='{TEST_ADMIN}'")
sql(f"DELETE FROM tenant WHERE id={TID} OR tenant_name='{TEST_TENANT_NAME}'")
left = sql(f"SELECT COUNT(*) FROM tenant WHERE tenant_name='{TEST_TENANT_NAME}'")[0][0]
check("测试数据已清理", left == "0")

print("\n" + "=" * 74)
print(f"结果: {len(PASS)} PASS / {len(FAIL)} FAIL")
if FAIL:
    print("失败项:")
    for f in FAIL:
        print("  - " + f)
print("=" * 74)
