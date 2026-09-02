/** 单据状态映射（与后端枚举一致） */

export const STOCK_IN_STATUS = [
  { value: 0, label: '草稿', type: 'muted' },
  { value: 1, label: '待审核', type: 'warning' },
  { value: 2, label: '已审核', type: 'info' },
  { value: 3, label: '已完成', type: 'success' },
  { value: 4, label: '已驳回', type: 'danger' }
]

export const STOCK_OUT_STATUS = [
  { value: 0, label: '草稿', type: 'muted' },
  { value: 1, label: '待审核', type: 'warning' },
  { value: 2, label: '已审核', type: 'info' },
  { value: 3, label: '已完成', type: 'success' },
  { value: 4, label: '已驳回', type: 'danger' }
]

export const STOCKTAKING_STATUS = [
  { value: 0, label: '草稿', type: 'muted' },
  { value: 1, label: '盘点中', type: 'info' },
  { value: 2, label: '待确认', type: 'warning' },
  { value: 3, label: '已完成', type: 'success' }
]

export const ORDER_STATUS = [
  { value: 0, label: '待拣货', type: 'warning' },
  { value: 1, label: '拣货中', type: 'info' },
  { value: 2, label: '已拣货', type: 'success' },
  { value: 3, label: '已发货', type: 'success' },
  { value: 4, label: '已取消', type: 'danger' }
]

export const PICKING_STATUS = [
  { value: 0, label: '待拣货', type: 'warning' },
  { value: 1, label: '拣货中', type: 'info' },
  { value: 2, label: '已完成', type: 'success' },
  { value: 3, label: '已取消', type: 'danger' }
]

export const WAREHOUSE_TYPE = [
  { value: 1, label: '普通仓' },
  { value: 2, label: '冷链仓' },
  { value: 3, label: '危险品仓' }
]

export const LOCATION_TYPE = [
  { value: 1, label: '收货区' },
  { value: 2, label: '存储区' },
  { value: 3, label: '拣货区' },
  { value: 4, label: '发货区' }
]

export const STOCK_IN_SOURCE = [
  { value: 'PURCHASE', label: '采购入库' },
  { value: 'RETURN', label: '退货入库' },
  { value: 'OTHER', label: '其他入库' }
]

export const STOCK_OUT_TYPE = [
  { value: 'SALES', label: '销售出库' },
  { value: 'PICK', label: '拣货出库' },
  { value: 'DAMAGE', label: '破损出库' },
  { value: 'TRANSFER', label: '调拨出库' }
]

export const ORDER_PLATFORM = [
  { value: 'TAOBAO', label: '淘宝' },
  { value: 'JD', label: '京东' },
  { value: 'PDD', label: '拼多多' },
  { value: 'DOUYIN', label: '抖音' },
  { value: 'OTHER', label: '其他' }
]

export const STATUS_COMMON = [
  { value: 1, label: '启用', type: 'success' },
  { value: 0, label: '停用', type: 'muted' }
]

export function statusMeta(list: { value: number; label: string; type?: string }[], v: number) {
  return list.find((s) => s.value === v) || { label: `未知(${v})`, type: 'muted' }
}
