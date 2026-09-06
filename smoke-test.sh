#!/bin/bash
# wms-saas 端到端功能冒烟测试
# 测试时间：2026-09-05 20:50
# 测试目标：覆盖所有主要 Controller 的关键接口

set +e

GATEWAY="http://localhost:8090"
PASS=0
FAIL=0
ERRORS=()

# 拿两个 token
TOKEN_ADMIN=$(curl -s -X POST "$GATEWAY/api/auth/login" -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"123456"}' | grep -oP '"token":"[^"]+' | sed 's/"token":"//')
TOKEN_FRUIT=$(curl -s -X POST "$GATEWAY/api/auth/login" -H "Content-Type: application/json" \
  -d '{"username":"fruit_op1","password":"123456"}' | grep -oP '"token":"[^"]+' | sed 's/"token":"//')

echo "════════════════════════════════════════════════════════════"
echo "  WMS-Saas 端到端冒烟测试  2026-09-05"
echo "════════════════════════════════════════════════════════════"
echo ""

check() {
    local name="$1"; local cmd="$2"; local expect="$3"
    local resp=$(eval "$cmd" 2>&1)
    local code=$(echo "$resp" | python -c "import json,sys; d=json.loads(sys.stdin.read().split('\n')[0] if sys.stdin.read else '{}'); print(d.get('code','-'))" 2>/dev/null)
    if echo "$resp" | grep -qE "$expect"; then
        echo "[PASS] $name (code=$code)"
        PASS=$((PASS+1))
    else
        echo "[FAIL] $name"
        echo "        resp: $(echo "$resp" | head -c 200)"
        FAIL=$((FAIL+1))
        ERRORS+=("$name")
    fi
}

echo "─── 1. 网关鉴权 ───"
check "1.1 无 token 访问 /api/goods/page" \
  "curl -s '$GATEWAY/api/goods/page?current=1&size=10'" \
  '401|Unauthorized'

check "1.2 错 token 访问" \
  "curl -s '$GATEWAY/api/goods/page' -H 'Authorization: Bearer fake.token.here'" \
  '401|Unauthorized|invalid'

echo ""
echo "─── 2. 商品服务（fruit_op1 多租户）───"
check "2.1 fruit_op1 查商品（应返回 6 条 tenant=1001）" \
  "curl -s '$GATEWAY/api/goods/page?current=1&size=20' -H 'Authorization: Bearer $TOKEN_FRUIT'" \
  '"total":6'

check "2.2 fruit_op1 按 skuCode 查" \
  "curl -s '$GATEWAY/api/goods/page?current=1&size=10&skuCode=FRU-APL-001' -H 'Authorization: Bearer $TOKEN_FRUIT'" \
  'SKU|sku_code'

check "2.3 fruit_op1 查不存在的商品 ID" \
  "curl -s '$GATEWAY/api/goods/999999' -H 'Authorization: Bearer $TOKEN_FRUIT'" \
  '404|不存在|empty'

echo ""
echo "─── 3. 仓库 / 库位 ───"
check "3.1 fruit_op1 查仓库列表" \
  "curl -s '$GATEWAY/api/warehouse/page?current=1&size=10' -H 'Authorization: Bearer $TOKEN_FRUIT'" \
  '"code":200'

check "3.2 fruit_op1 查库位列表" \
  "curl -s '$GATEWAY/api/location/page?current=1&size=10' -H 'Authorization: Bearer $TOKEN_FRUIT'" \
  '"code":200'

echo ""
echo "─── 4. 库存 ───"
check "4.1 fruit_op1 查库存列表" \
  "curl -s '$GATEWAY/api/inventory/page?current=1&size=10' -H 'Authorization: Bearer $TOKEN_FRUIT'" \
  '"code":200'

echo ""
echo "─── 5. 统计 ───"
check "5.1 平台总览统计" \
  "curl -s '$GATEWAY/api/statistics/overview' -H 'Authorization: Bearer $TOKEN_ADMIN'" \
  '"code":200'

check "5.2 入出库趋势" \
  "curl -s '$GATEWAY/api/statistics/in-out-trend?days=7' -H 'Authorization: Bearer $TOKEN_ADMIN'" \
  '"code":200'

check "5.3 仓库库存分布" \
  "curl -s '$GATEWAY/api/statistics/warehouse-stock' -H 'Authorization: Bearer $TOKEN_ADMIN'" \
  '"code":200'

echo ""
echo "─── 6. AI Agent ───"
check "6.1 Agent 对话（库存查询）" \
  "curl -s -X POST '$GATEWAY/api/agent/chat' -H 'Content-Type: application/json' -H 'Authorization: Bearer $TOKEN_FRUIT' -d '{\"message\":\"水果库存有多少？\"}'" \
  '"code":200'

echo ""
echo "════════════════════════════════════════════════════════════"
echo "  结果汇总:  PASS=$PASS  FAIL=$FAIL"
if [ $FAIL -gt 0 ]; then
    echo "  失败项:"
    for e in "${ERRORS[@]}"; do echo "    - $e"; done
fi
echo "════════════════════════════════════════════════════════════"
