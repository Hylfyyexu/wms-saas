import { ref } from 'vue'
import { goodsApi, type Goods } from '@/api/goods'

/** 全局商品字典缓存：用于明细表把 goodsId 转成 名称/SKU */
const goodsMap = ref<Record<number, Goods>>({})
const loaded = ref(false)

async function ensureLoaded() {
  if (loaded.value) return
  try {
    const res = await goodsApi.page({ pageNum: 1, pageSize: 1000 })
    const list = (res as unknown as { records: Goods[] }).records || []
    list.forEach((g) => {
      goodsMap.value[g.id] = g
    })
    loaded.value = true
  } catch {
    // 静默失败，明细只显示 ID
  }
}

export function useGoodsDict() {
  function name(id: number | undefined): string {
    if (!id) return '-'
    const g = goodsMap.value[id]
    return g?.name || `#${id}`
  }
  function sku(id: number | undefined): string {
    if (!id) return ''
    return goodsMap.value[id]?.skuCode || ''
  }
  function get(id: number | undefined): Goods | undefined {
    return id ? goodsMap.value[id] : undefined
  }
  return { goodsMap, ensureLoaded, name, sku, get }
}
