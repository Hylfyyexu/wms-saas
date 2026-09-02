import { get, post } from '@/utils/request'

export interface Stocktaking {
  id: number
  tenantId?: number
  takeNo: string
  warehouseId: number
  status: number
  operatorId?: number
  confirmTime?: string
  remark?: string
  createTime?: string
}

export interface StocktakingItem {
  id: number
  goodsId: number
  locationId: number
  bookQty: number
  realQty: number
  diffQty: number
}

export const stocktakingApi = {
  page: (params: Record<string, unknown>) => get('/stocktaking/page', params),
  detail: (id: number) => get<{ header: Stocktaking; items: StocktakingItem[] }>(`/stocktaking/${id}`),
  create: (data: { warehouseId: number; remark?: string }) => post('/stocktaking', data),
  start: (id: number) => post(`/stocktaking/${id}/start`),
  enterRealQty: (id: number, data: { itemId: number; realQty: number }) => post(`/stocktaking/${id}/real`, data),
  finish: (id: number) => post(`/stocktaking/${id}/finish`),
  confirm: (id: number) => post(`/stocktaking/${id}/confirm`)
}
