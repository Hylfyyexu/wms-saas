import { get, post } from '@/utils/request'

export interface StockIn {
  id: number
  tenantId?: number
  inNo: string
  warehouseId: number
  source: string
  status: number
  operatorId?: number
  auditorId?: number
  auditTime?: string
  remark?: string
  createTime?: string
}

export interface StockInItem {
  id?: number
  goodsId: number
  quantity: number
  remark?: string
}

export interface StockInSaveReq {
  warehouseId: number
  source: string
  remark?: string
  items: StockInItem[]
}

export const stockInApi = {
  page: (params: Record<string, unknown>) => get('/stock-in/page', params),
  detail: (id: number) => get<{ header: StockIn; items: any[] }>(`/stock-in/${id}`),
  create: (data: StockInSaveReq) => post('/stock-in', data),
  submit: (id: number) => post(`/stock-in/${id}/submit`),
  audit: (data: { id: number; approve: boolean; remark?: string }) => post('/stock-in/audit', data),
  execute: (id: number) => post(`/stock-in/${id}/execute`)
}
