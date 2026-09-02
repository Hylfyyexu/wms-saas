import { get, post, put, del } from '@/utils/request'

export interface Warehouse {
  id: number
  tenantId?: number
  warehouseCode: string
  name: string
  type: number
  address?: string
  status: number
  createTime?: string
}

export interface WarehouseSaveReq {
  id?: number
  warehouseCode: string
  name: string
  type: number
  address?: string
  status: number
}

export const warehouseApi = {
  page: (params: Record<string, unknown>) => get('/warehouse/page', params),
  get: (id: number) => get(`/warehouse/${id}`),
  create: (data: WarehouseSaveReq) => post('/warehouse', data),
  update: (data: WarehouseSaveReq) => put('/warehouse', data),
  del: (id: number) => del(`/warehouse/${id}`)
}
