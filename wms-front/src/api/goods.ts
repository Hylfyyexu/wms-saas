import { get, post, put, del } from '@/utils/request'

export interface Goods {
  id: number
  tenantId?: number
  skuCode: string
  name: string
  barcode?: string
  spec?: string
  unit?: string
  image?: string
  safetyStock?: number
  status: number
  createTime?: string
}

export interface GoodsSaveReq {
  id?: number
  skuCode: string
  name: string
  barcode?: string
  spec?: string
  unit?: string
  image?: string
  safetyStock?: number
  status: number
}

export const goodsApi = {
  page: (params: Record<string, unknown>) => get('/goods/page', params),
  get: (id: number) => get(`/goods/${id}`),
  create: (data: GoodsSaveReq) => post('/goods', data),
  update: (data: GoodsSaveReq) => put('/goods', data),
  del: (id: number) => del(`/goods/${id}`)
}
