#!/bin/bash
# 全业务流端到端功能测试 v2（修正：先建库位再入库）
set +e
GATEWAY="http://localhost:8090"
PASS=0; FAIL=0; ERRORS=()
TOKEN=$(curl -s -X POST "$GATEWAY/api/auth/login" -H "Content-Type: application/json" \
  -d '{"username":"fruit_op1","password":"123456"}' | grep -oP '"token":"[^"]+' | sed 's/"token":"//')
AUTH="Authorization: Bearer $TOKEN"
echo "══════════════════════════════════════════════════════════"
echo "  全业务流端到端测试 v2  fruit_op1(tenant=1001)  $(date +%H:%M:%S)"
echo "══════════════════════════════════════════════════════════"
check() {
  local name="$1" cmd="$2" expect="$3"
  local resp; resp=$(eval "$cmd" 2>&1)
  if echo "$resp" | grep -qE "$expect"; then echo "[PASS] $name"; PASS=$((PASS+1))
  else echo "[FAIL] $name"; echo "        resp: $(echo "$resp" | head -c 260)"; FAIL=$((FAIL+1)); ERRORS+=("$name"); fi
}

echo "─── A. 仓库 + 库位（写路径）───"
WH_CODE="WH-FUNC-$(date +%s)"
WHID=$(curl -s -X POST "$GATEWAY/api/warehouse" -H "Content-Type: application/json" -H "$AUTH" \
  -d "{\"warehouseCode\":\"$WH_CODE\",\"name\":\"功能测试仓\",\"type\":1,\"address\":\"测试地址\",\"status\":1}" \
  | grep -oP '"data":\s*\K[0-9]+' | head -1)
echo "  仓库ID = $WHID"
check "A.1 仓库创建" "echo '$WHID'" '[0-9]+'
LOCID=$(curl -s -X POST "$GATEWAY/api/location" -H "Content-Type: application/json" -H "$AUTH" \
  -d "{\"warehouseId\":$WHID,\"locationCode\":\"A-01-01\",\"type\":2,\"status\":1,\"coorX\":1,\"coorY\":1}" \
  | grep -oP '"data":\s*\K[0-9]+' | head -1)
echo "  库位ID = $LOCID"
check "A.2 库位创建" "echo '$LOCID'" '[0-9]+'

echo "─── B. 取本租户商品ID ───"
GOODS_ID=$(curl -s "$GATEWAY/api/goods/page?current=1&size=5" -H "$AUTH" \
  | python -c "import json,sys; d=json.load(sys.stdin); rs=d['data']['records']; print(rs[0]['id'] if rs else '')" 2>/dev/null)
echo "  商品ID = $GOODS_ID"

echo "─── C. 入库全链路 ───"
IN_ID=$(curl -s -X POST "$GATEWAY/api/stock-in" -H "Content-Type: application/json" -H "$AUTH" \
  -d "{\"warehouseId\":$WHID,\"source\":\"PURCHASE\",\"remark\":\"功能测试采购入库\",\"items\":[{\"goodsId\":$GOODS_ID,\"quantity\":30}]}" \
  | grep -oP '"data":\s*\K[0-9]+' | head -1)
check "C.1 入库单创建" "echo '$IN_ID'" '[0-9]+'
check "C.2 入库单提交" "curl -s -X POST '$GATEWAY/api/stock-in/$IN_ID/submit' -H '$AUTH'" '"code":200'
check "C.3 入库单审核通过" "curl -s -X POST '$GATEWAY/api/stock-in/audit' -H 'Content-Type: application/json' -H '$AUTH' -d '{\"id\":$IN_ID,\"approve\":true}'" '"code":200'
INV_BEFORE=$(curl -s "$GATEWAY/api/inventory/page?current=1&size=50" -H "$AUTH" \
  | python -c "import json,sys; d=json.load(sys.stdin); recs=d['data']['records'];
print(sum(r.get('quantity',0) or 0 for r in recs if r.get('warehouseId')==$WHID and r.get('goodsId')==$GOODS_ID))" 2>/dev/null)
echo "  执行前库存 = ${INV_BEFORE:-0}"
check "C.4 入库单执行（有库位应成功）" "curl -s -X POST '$GATEWAY/api/stock-in/$IN_ID/execute' -H '$AUTH'" '"code":200'
sleep 1
INV_AFTER=$(curl -s "$GATEWAY/api/inventory/page?current=1&size=50" -H "$AUTH" \
  | python -c "import json,sys; d=json.load(sys.stdin); recs=d['data']['records'];
print(sum(r.get('quantity',0) or 0 for r in recs if r.get('warehouseId')==$WHID and r.get('goodsId')==$GOODS_ID))" 2>/dev/null)
echo "  执行后库存 = ${INV_AFTER:-0}"
check "C.5 库存+30" "echo $(( ${INV_AFTER:-0} - ${INV_BEFORE:-0} ))" '^30$'

echo "─── D. 出库全链路 ───"
OUT_ID=$(curl -s -X POST "$GATEWAY/api/stock-out" -H "Content-Type: application/json" -H "$AUTH" \
  -d "{\"warehouseId\":$WHID,\"type\":\"SALES\",\"remark\":\"功能测试销售出库\",\"items\":[{\"goodsId\":$GOODS_ID,\"quantity\":10}]}" \
  | grep -oP '"data":\s*\K[0-9]+' | head -1)
check "D.1 出库单创建" "echo '$OUT_ID'" '[0-9]+'
check "D.2 出库单提交" "curl -s -X POST '$GATEWAY/api/stock-out/$OUT_ID/submit' -H '$AUTH'" '"code":200'
check "D.3 出库单审核通过" "curl -s -X POST '$GATEWAY/api/stock-out/audit' -H 'Content-Type: application/json' -H '$AUTH' -d '{\"id\":$OUT_ID,\"approve\":true}'" '"code":200'
check "D.4 出库单执行" "curl -s -X POST '$GATEWAY/api/stock-out/$OUT_ID/execute' -H '$AUTH'" '"code":200'
sleep 1
INV_FINAL=$(curl -s "$GATEWAY/api/inventory/page?current=1&size=50" -H "$AUTH" \
  | python -c "import json,sys; d=json.load(sys.stdin); recs=d['data']['records'];
print(sum(r.get('quantity',0) or 0 for r in recs if r.get('warehouseId')==$WHID and r.get('goodsId')==$GOODS_ID))" 2>/dev/null)
echo "  出库后库存 = ${INV_FINAL:-0}"
check "D.5 库存-10" "echo $(( ${INV_FINAL:-0} - ${INV_AFTER:-0} ))" '^-10$'

echo "─── E. 统计（租户隔离：fruit_op1 应得本租户数据）───"
check "E.1 统计接口租户隔离返回200" "curl -s '$GATEWAY/api/statistics/overview' -H '$AUTH'" '"code":200'

echo "══════════════════════════════════════════════════════════"
echo "  结果: PASS=$PASS  FAIL=$FAIL"
[ $FAIL -gt 0 ] && { echo "  失败:"; for e in "${ERRORS[@]}"; do echo "    - $e"; done; }
echo "══════════════════════════════════════════════════════════"
