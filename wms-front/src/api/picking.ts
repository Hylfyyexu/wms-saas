import { get, post } from '@/utils/request'

export interface Picking {
  id: number
  tenantId?: number
  pickNo: string
  warehouseId: number
  batchNo?: string
  status: number
  operatorId?: number
  finishTime?: string
  remark?: string
  createTime?: string
}

export const pickingApi = {
  page: (params: Record<string, unknown>) => get('/picking/page', params),
  detail: (id: number) => get<{ header: Picking; items: any[] }>(`/picking/${id}`),
  createForOrder: (orderId: number) => post(`/picking/order/${orderId}`),
  start: (id: number) => post(`/picking/${id}/start`),
  complete: (id: number) => post(`/picking/${id}/complete`)
}
