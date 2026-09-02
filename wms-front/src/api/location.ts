import { get, post, put, del } from '@/utils/request'

export interface Location {
  id: number
  tenantId?: number
  warehouseId: number
  locationCode: string
  type: number
  status: number
  createTime?: string
}

export interface LocationSaveReq {
  id?: number
  warehouseId: number
  locationCode: string
  type: number
  status: number
}

export const locationApi = {
  page: (params: Record<string, unknown>) => get('/location/page', params),
  get: (id: number) => get(`/location/${id}`),
  create: (data: LocationSaveReq) => post('/location', data),
  update: (data: LocationSaveReq) => put('/location', data),
  del: (id: number) => del(`/location/${id}`)
}
