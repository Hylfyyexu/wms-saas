import { get, post } from '@/utils/request'

export interface StockOut {
  id: number
  tenantId?: number
  outNo: string
  warehouseId: number
  type: string
  status: number
  operatorId?: number
  auditorId?: number
  auditTime?: string
  remark?: string
  createTime?: string
}

export interface StockOutItem {
  id?: number
  goodsId: number
  quantity: number
  remark?: string
}

export interface StockOutSaveReq {
  warehouseId: number
  type: string
  remark?: string
  items: StockOutItem[]
}

export const stockOutApi = {
  page: (params: Record<string, unknown>) => get('/stock-out/page', params),
  detail: (id: number) => get<{ header: StockOut; items: any[] }>(`/stock-out/${id}`),
  create: (data: StockOutSaveReq) => post('/stock-out', data),
  submit: (id: number) => post(`/stock-out/${id}/submit`),
  audit: (data: { id: number; approve: boolean; remark?: string }) => post('/stock-out/audit', data),
  execute: (id: number) => post(`/stock-out/${id}/execute`)
}
