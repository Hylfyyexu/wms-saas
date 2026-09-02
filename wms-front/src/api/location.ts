import { get, post, put, del } from '@/utils/request'

export interface Location {
  id: number
  tenantId?: number
  warehouseId: number
  locationCode: string
  type: number
  status: number
  /** 拣货坐标 X（栅格列），波次拣货路径规划用 */
  coorX?: number
  /** 拣货坐标 Y（栅格行），波次拣货路径规划用 */
  coorY?: number
  createTime?: string
}

export interface LocationSaveReq {
  id?: number
  warehouseId: number
  locationCode: string
  type: number
  status: number
  /** 拣货坐标 X（栅格列），波次拣货路径规划用，默认 0 */
  coorX?: number
  /** 拣货坐标 Y（栅格行），波次拣货路径规划用，默认 0 */
  coorY?: number
}

export const locationApi = {
  page: (params: Record<string, unknown>) => get('/location/page', params),
  get: (id: number) => get(`/location/${id}`),
  create: (data: LocationSaveReq) => post('/location', data),
  update: (data: LocationSaveReq) => put('/location', data),
  del: (id: number) => del(`/location/${id}`)
}
