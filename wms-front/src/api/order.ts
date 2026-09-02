import { get, post } from '@/utils/request'

export interface WmsOrder {
  id: number
  tenantId?: number
  orderNo: string
  platform: string
  buyerName: string
  buyerPhone?: string
  address?: string
  warehouseId: number
  status: number
  remark?: string
  createTime?: string
}

export interface OrderItem {
  goodsId: number
  quantity: number
}

export interface OrderImportReq {
  orderNo: string
  platform: string
  buyerName: string
  buyerPhone?: string
  address?: string
  warehouseId: number
  remark?: string
  items: OrderItem[]
}

export const orderApi = {
  page: (params: Record<string, unknown>) => get('/order/page', params),
  detail: (id: number) => get<{ header: WmsOrder; items: any[] }>(`/order/${id}`),
  importOrder: (data: OrderImportReq) => post('/order/import', data)
}
