import { get } from '@/utils/request'

export interface Inventory {
  id: number
  tenantId?: number
  warehouseId: number
  locationId: number
  goodsId: number
  quantity: number
  frozenQuantity: number
  version: number
  createTime?: string
}

export const inventoryApi = {
  page: (params: Record<string, unknown>) => get('/inventory/page', params)
}
