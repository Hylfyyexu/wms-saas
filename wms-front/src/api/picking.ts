import { get, post } from '@/utils/request'
import request from '@/utils/request'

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

/** 波次路径节点（按库位坐标最近邻贪心排序后的一段） */
export interface WaveNode {
  step: number
  locationId: number
  locationCode: string
  coorX: number
  coorY: number
  items: {
    pickingId: number
    pickNo: string
    goodsId: number
    quantity: number
  }[]
}

export interface WaveResult {
  waveNo: string
  pickingCount: number
  path: WaveNode[]
}

export const pickingApi = {
  page: (params: Record<string, unknown>) => get('/picking/page', params),
  detail: (id: number) => get<{ header: Picking; items: any[] }>(`/picking/${id}`),
  createForOrder: (orderId: number) => post(`/picking/order/${orderId}`),
  start: (id: number) => post(`/picking/${id}/start`),
  complete: (id: number) => post(`/picking/${id}/complete`)
}

/** 波次拣货接口（二期 STEP-15） */
export const waveApi = {
  /** 聚合同一仓库的多个待拣货单为波次（warehouseId 走 query，pickingIds 走 body） */
  create: (warehouseId: number, pickingIds: number[]) =>
    request
      .post('/picking/wave/create', pickingIds, { params: { warehouseId } })
      .then((r: any) => r.data as WaveResult),
  /** 查询波次建议拣货路径（按库位坐标贪心排序） */
  path: (batchNo: string) => get<WaveNode[]>(`/picking/wave/${batchNo}/path`)
}
