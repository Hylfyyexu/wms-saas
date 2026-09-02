import { get } from '@/utils/request'

/** 总览 KPI */
export interface StatisticsOverview {
  warehouseCount: number
  skuCount: number
  totalQty: number
  availableQty: number
  frozenQty: number
  waitPickCount: number
  lowStockCount: number
}

/** 出入库趋势单日 */
export interface InOutTrendPoint {
  date: string
  inQty: number
  outQty: number
}

/** 仓库库存分布 */
export interface WarehouseStock {
  warehouseId: number
  warehouseCode: string
  warehouseName: string
  totalQty: number
  availableQty: number
  skuCount: number
}

/** 滞销 TOP 项 */
export interface SlowMovingItem {
  skuCode: string
  goodsName: string
  unit: string
  safetyStock: number
  availableQty: number
  lastChangeDays: number | null
  warning: 'ok' | 'yellow' | 'red'
}

/** 动销率 */
export interface MovingRate {
  days: number
  totalSku: number
  movingSku: number
  rate: number
}

/** 低库存预警项 */
export interface LowStockItem {
  warehouseId: number
  warehouseCode: string
  warehouseName: string
  skuCode: string
  goodsName: string
  unit: string
  availableQty: number
  safetyStock: number
  shortageQuantity: number
}

export const statisticsApi = {
  overview: () => get<StatisticsOverview>('/statistics/overview'),
  inOutTrend: (days = 30) => get<InOutTrendPoint[]>('/statistics/in-out-trend', { days }),
  warehouseStock: () => get<WarehouseStock[]>('/statistics/warehouse-stock'),
  slowMoving: (topN = 10) => get<SlowMovingItem[]>('/statistics/slow-moving', { topN }),
  movingRate: (days = 30) => get<MovingRate>('/statistics/moving-rate', { days }),
  lowStock: () => get<LowStockItem[]>('/statistics/low-stock')
}
