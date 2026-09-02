import json, urllib.request

def login(u):
    req = urllib.request.Request('http://localhost:8080/api/auth/login',
        data=json.dumps({'username':u,'password':'123456'}).encode(),
        headers={'Content-Type':'application/json'})
    return json.load(urllib.request.urlopen(req))['data']['token']

def api(token, path):
    req = urllib.request.Request('http://localhost:8080'+path,
        headers={'Authorization':'Bearer '+token})
    return json.load(urllib.request.urlopen(req))

t1 = login('fruit_admin')
t2 = login('digital_admin')
ta = login('admin')

print('='*60)
print('【仓库列表】跨租户隔离验证')
for name, t in [('租户1001水果', t1), ('租户1002数码', t2), ('平台admin', ta)]:
    d = api(t, '/api/warehouse/page?page=1&size=100')
    recs = d.get('data',{}).get('records',[]) if isinstance(d.get('data'),dict) else d.get('data',[])
    whs = [r.get('name') or r.get('warehouseName') for r in recs]
    print(f'  {name}: 仓库数={len(recs)} -> {whs}')

print('='*60)
print('【商品列表】跨租户隔离验证')
for name, t in [('租户1001水果', t1), ('租户1002数码', t2), ('平台admin', ta)]:
    d = api(t, '/api/goods/page?page=1&size=100')
    recs = d.get('data',{}).get('records',[]) if isinstance(d.get('data'),dict) else d.get('data',[])
    goods = [r.get('name') or r.get('goodsName') for r in recs][:8]
    print(f'  {name}: 商品数={len(recs)} -> {goods}')
