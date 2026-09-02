import json, urllib.request

def login(u):
    req = urllib.request.Request('http://localhost:8080/api/auth/login',
        data=json.dumps({'username':u,'password':'123456'}).encode(),
        headers={'Content-Type':'application/json'})
    return json.load(urllib.request.urlopen(req))['data']['token']

def api(token, path):
    req = urllib.request.Request('http://localhost:8080'+path,
        headers={'Authorization':'Bearer '+token})
    try:
        return json.load(urllib.request.urlopen(req))
    except Exception as e:
        return {'error': str(e)}

t1 = login('fruit_admin')
t2 = login('digital_admin')
ta = login('admin')

print('【库存列表】跨租户隔离')
for name, t in [('租户1001水果', t1), ('租户1002数码', t2)]:
    d = api(t, '/api/inventory/page?page=1&size=100')
    recs = d.get('data',{}).get('records',[]) if isinstance(d.get('data'),dict) else d.get('data',[])
    print(f'  {name}: 库存记录数={len(recs)}')

print('【平台admin访问租户管理】')
d = api(ta, '/api/tenant/page?page=1&size=100')
print(f'  响应: {json.dumps(d, ensure_ascii=False)[:300]}')

print('【越权测试】租户1001的token访问租户1002的仓库ID')
# 先拿1002的仓库ID
d2 = api(t2, '/api/warehouse/page?page=1&size=100')
recs2 = d2.get('data',{}).get('records',[])
if recs2:
    wid = recs2[0].get('id')
    d_cross = api(t1, f'/api/warehouse/{wid}')
    print(f'  租户1001访问1002仓库id={wid}: {json.dumps(d_cross, ensure_ascii=False)[:200]}')
