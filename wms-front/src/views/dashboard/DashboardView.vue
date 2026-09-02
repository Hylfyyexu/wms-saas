<template>
  <div class="page dashboard">
    <!-- 问候头 -->
    <div class="dash-head">
      <div>
        <h1 class="dash-title">你好，{{ greeting }}</h1>
        <p class="dash-desc">今天是 {{ today }}，以下是仓储运营概览。</p>
      </div>
      <div class="dash-head-right">
        <el-tag :type="tenantTag.type" effect="light" round>
          {{ tenantTag.text }}
        </el-tag>
      </div>
    </div>

    <!-- KPI 卡片 -->
    <div class="kpi-grid">
      <div class="kpi-card" v-for="k in kpis" :key="k.label">
        <div class="kpi-icon" :style="{ background: k.bg, color: k.color }">
          <el-icon :size="22"><component :is="k.icon" /></el-icon>
        </div>
        <div class="kpi-body">
          <div class="kpi-value num">{{ k.value }}</div>
          <div class="kpi-label">{{ k.label }}</div>
        </div>
        <div class="kpi-trend" :style="{ color: k.color }">
          {{ k.trend }}
        </div>
      </div>
    </div>

    <!-- 图表区 -->
    <div class="chart-grid">
      <div class="card chart-card">
        <div class="card-head">
          <span>出入库趋势</span>
          <el-radio-group v-model="trendRange" size="small">
            <el-radio-button value="7">近 7 日</el-radio-button>
            <el-radio-button value="30">近 30 日</el-radio-button>
          </el-radio-group>
        </div>
        <div ref="trendRef" class="chart-box"></div>
      </div>
      <div class="card chart-card">
        <div class="card-head"><span>库存分布</span></div>
        <div ref="pieRef" class="chart-box"></div>
      </div>
    </div>

    <!-- 底部表格 -->
    <div class="card table-card">
      <div class="card-head"><span>最近入库单</span></div>
      <el-table :data="recentIns" size="small" style="width: 100%">
        <el-table-column prop="inNo" label="单号" width="180" />
        <el-table-column prop="source" label="来源" width="120">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ sourceLabel(row.source) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <span class="pill" :class="`pill--${meta(row.status).type}`">{{ meta(row.status).label }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180" />
        <el-table-column prop="remark" label="备注" show-overflow-tooltip />
      </el-table>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import * as echarts from 'echarts'
import { useUserStore } from '@/stores/user'
import { warehouseApi } from '@/api/warehouse'
import { goodsApi } from '@/api/goods'
import { stockInApi } from '@/api/stockIn'
import { stockOutApi } from '@/api/stockOut'
import { orderApi } from '@/api/order'
import { inventoryApi } from '@/api/inventory'
import { statusMeta, STOCK_IN_STATUS, STOCK_IN_SOURCE } from '@/constants/status'

const userStore = useUserStore()

const greeting = computed(() => {
  const n = userStore.user?.nickname || userStore.user?.username || '用户'
  const h = new Date().getHours()
  if (h < 6) return `${n}，夜深了`
  if (h < 12) return `${n}，早上好`
  if (h < 18) return `${n}，下午好`
  return `${n}，晚上好`
})
const today = new Date().toLocaleDateString('zh-CN', {
  year: 'numeric', month: 'long', day: 'numeric', weekday: 'long'
})

const tenantTag = computed(() => {
  if (userStore.isPlatform) return { type: 'warning' as const, text: '平台管理员' }
  if (userStore.isTenantAdmin) return { type: 'primary' as const, text: '租户管理员' }
  return { type: 'info' as const, text: '仓库操作员' }
})

const kpis = ref([
  { label: '仓库总数', value: 0, icon: 'OfficeBuilding', bg: '#e6f1fb', color: '#185fa5', trend: '个仓库' },
  { label: '商品 SKU', value: 0, icon: 'Goods', bg: '#e6f4ee', color: '#127a58', trend: '种商品' },
  { label: '在库数量', value: 0, icon: 'Box', bg: '#fdf3e3', color: '#9a5f0c', trend: '件库存' },
  { label: '待拣货订单', value: 0, icon: 'ShoppingCart', bg: '#fdeeee', color: '#b5322f', trend: '笔待处理' }
])

const trendRange = ref('7')
const trendRef = ref<HTMLElement>()
const pieRef = ref<HTMLElement>()
const recentIns = ref<any[]>([])

let trendChart: echarts.ECharts | null = null
let pieChart: echarts.ECharts | null = null

function sourceLabel(v: string) {
  return STOCK_IN_SOURCE.find((s) => s.value === v)?.label || v
}
function meta(v: number) {
  return statusMeta(STOCK_IN_STATUS, v)
}

const warehousesRef = ref<any[]>([])
let invPool: any[] = []
let insPool: any[] = []
let outsPool: any[] = []

async function loadData() {
  const role = userStore.user?.roleCode
  if (role === 'PLATFORM') {
    // 平台视角：只看仓库总数（平台不进入具体租户业务）
    const wh = (await warehouseApi.page({ pageNum: 1, pageSize: 1 })) as any
    kpis.value[0].value = wh.total || 0
    return
  }
  // 拉取完整数据用于真实聚合（pageSize 拉大以覆盖主要记录）
  const [wh, goods, inv, orders, ins, outs] = await Promise.all([
    warehouseApi.page({ pageNum: 1, pageSize: 100 }),
    goodsApi.page({ pageNum: 1, pageSize: 1000 }),
    inventoryApi.page({ pageNum: 1, pageSize: 1000 }),
    orderApi.page({ pageNum: 1, pageSize: 200 }),
    stockInApi.page({ pageNum: 1, pageSize: 200 }),
    stockOutApi.page({ pageNum: 1, pageSize: 200 })
  ])
  warehousesRef.value = (wh as any).records || []
  const goodsRes = goods as any
  const orderRes = orders as any
  invPool = (inv as any).records || []
  insPool = (ins as any).records || []
  outsPool = (outs as any).records || []

  kpis.value[0].value = (wh as any).total || 0
  kpis.value[1].value = goodsRes.total || 0
  // 在库总量：累加所有库存行 quantity（真实求和）
  const totalQty = invPool.reduce((s: number, r: any) => s + (r.quantity || 0), 0)
  kpis.value[2].value = totalQty
  // 待拣货订单：订单状态 0=待拣货
  kpis.value[3].value = (orderRes.records || []).filter((r: any) => r.status === 0).length

  recentIns.value = insPool.slice(0, 5)
  renderCharts()
}

function pad(n: number) {
  return n < 10 ? `0${n}` : `${n}`
}

// 计算近 N 天每天的出入库单据数（真实数据聚合）
function buildTrend(days: number) {
  const labels: string[] = []
  const inCount: number[] = []
  const outCount: number[] = []
  const now = new Date()
  for (let i = days - 1; i >= 0; i--) {
    const d = new Date(now)
    d.setDate(now.getDate() - i)
    const key = `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
    labels.push(`${d.getMonth() + 1}/${d.getDate()}`)
    inCount.push(insPool.filter((r: any) => (r.createTime || '').slice(0, 10) === key).length)
    outCount.push(outsPool.filter((r: any) => (r.createTime || '').slice(0, 10) === key).length)
  }
  return { labels, inCount, outCount }
}

// 库存按仓库分组求和（真实数据聚合饼图）
function buildPieData() {
  const map = new Map<string, number>()
  invPool.forEach((r: any) => {
    const name = r.warehouseName || `仓库#${r.warehouseId}`
    map.set(name, (map.get(name) || 0) + (r.quantity || 0))
  })
  const colors = ['#185fa5', '#378add', '#85b7eb', '#5dcaa5', '#ba7517']
  return Array.from(map.entries()).map(([name, value], i) => ({
    name,
    value,
    itemStyle: { color: colors[i % colors.length] }
  }))
}

function renderCharts() {
  // 出入库趋势（真实数据：按单据创建日期聚合）
  if (trendRef.value) {
    trendChart = echarts.init(trendRef.value)
    const days = trendRange.value === '7' ? 7 : 30
    const { labels, inCount, outCount } = buildTrend(days)
    trendChart.setOption({
      grid: { left: 40, right: 16, top: 24, bottom: 28 },
      tooltip: { trigger: 'axis' },
      legend: { data: ['入库', '出库'], top: 0, right: 0, icon: 'circle', itemWidth: 8, itemHeight: 8 },
      xAxis: { type: 'category', data: labels, axisLine: { lineStyle: { color: '#e4e9f0' } }, axisLabel: { color: '#93a1b5' } },
      yAxis: { type: 'value', splitLine: { lineStyle: { color: '#eef1f6' } }, axisLabel: { color: '#93a1b5' } },
      series: [
        { name: '入库', type: 'line', smooth: true, data: inCount, itemStyle: { color: '#185fa5' }, areaStyle: { opacity: 0.08 }, lineStyle: { width: 2 } },
        { name: '出库', type: 'line', smooth: true, data: outCount, itemStyle: { color: '#85b7eb' }, areaStyle: { opacity: 0.06 }, lineStyle: { width: 2 } }
      ]
    })
  }
  if (pieRef.value) {
    pieChart = echarts.init(pieRef.value)
    const pieData = buildPieData()
    pieChart.setOption({
      tooltip: { trigger: 'item', formatter: '{b}: {c} 件 ({d}%)' },
      legend: { bottom: 0, icon: 'circle', itemWidth: 8, itemHeight: 8, textStyle: { color: '#55637a' } },
      series: [
        {
          type: 'pie',
          radius: ['46%', '68%'],
          center: ['50%', '44%'],
          avoidLabelOverlap: true,
          itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
          label: { show: false },
          data: pieData
        }
      ]
    })
  }
}

function resize() {
  trendChart?.resize()
  pieChart?.resize()
}

onMounted(() => {
  loadData()
  window.addEventListener('resize', resize)
})
// 切换 7/30 日时重新渲染趋势图（数据来自已拉取的 pool）
watch(trendRange, () => {
  if (trendRef.value && trendChart) {
    const days = trendRange.value === '7' ? 7 : 30
    const { labels, inCount, outCount } = buildTrend(days)
    trendChart.setOption({
      xAxis: { type: 'category', data: labels },
      series: [
        { data: inCount },
        { data: outCount }
      ]
    })
  }
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  trendChart?.dispose()
  pieChart?.dispose()
})
</script>

<style scoped lang="scss">
.dashboard { max-width: 1400px; }
.dash-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 20px;
}
.dash-title { font-size: 24px; font-weight: 600; color: var(--ink-900); letter-spacing: -0.01em; }
.dash-desc { margin-top: 6px; color: var(--ink-400); font-size: 14px; }

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
  margin-bottom: 16px;
}
.kpi-card {
  background: var(--bg-card);
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  padding: 20px;
  display: flex;
  align-items: center;
  gap: 16px;
  transition: box-shadow 0.2s;
  &:hover { box-shadow: var(--shadow-md); }
}
.kpi-icon {
  width: 48px;
  height: 48px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.kpi-body { flex: 1; }
.kpi-value { font-size: 28px; font-weight: 600; color: var(--ink-900); line-height: 1.1; }
.kpi-label { font-size: 13px; color: var(--ink-400); margin-top: 4px; }
.kpi-trend { font-size: 12px; white-space: nowrap; }

.chart-grid {
  display: grid;
  grid-template-columns: 3fr 2fr;
  gap: 16px;
  margin-bottom: 16px;
}
.chart-card { padding: 20px; }
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
  font-size: 15px;
  font-weight: 500;
  color: var(--ink-900);
}
.chart-box { height: 300px; }
.table-card { padding: 20px; }

@media (max-width: 1100px) {
  .kpi-grid { grid-template-columns: repeat(2, 1fr); }
  .chart-grid { grid-template-columns: 1fr; }
}
</style>
