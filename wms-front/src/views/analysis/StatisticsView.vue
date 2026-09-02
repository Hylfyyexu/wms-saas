<template>
  <div class="page bi">
    <div class="bi-head">
      <div>
        <h1 class="bi-title">BI 数据分析大屏</h1>
        <p class="bi-desc">库存周转 · 出入库趋势 · 滞销与动销 · 低库存预警（服务端实时聚合）</p>
      </div>
      <el-button :loading="loading" size="small" :icon="Refresh" @click="loadData">刷新数据</el-button>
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
      </div>
    </div>

    <!-- 第一行：趋势 + 动销率 -->
    <div class="chart-grid">
      <div class="card chart-card">
        <div class="card-head">
          <span>出入库量趋势</span>
          <el-radio-group v-model="trendRange" size="small">
            <el-radio-button value="7">近 7 日</el-radio-button>
            <el-radio-button value="30">近 30 日</el-radio-button>
          </el-radio-group>
        </div>
        <div ref="trendRef" class="chart-box"></div>
      </div>
      <div class="card chart-card">
        <div class="card-head"><span>动销率</span></div>
        <div ref="gaugeRef" class="chart-box"></div>
        <div class="gauge-foot">
          近 {{ rate.days }} 天动销 {{ rate.movingSku }} / 上架 {{ rate.totalSku }} SKU
        </div>
      </div>
    </div>

    <!-- 第二行：仓库库存 + 滞销 TOP -->
    <div class="chart-grid">
      <div class="card chart-card">
        <div class="card-head"><span>各仓库库存分布</span></div>
        <div ref="stockRef" class="chart-box"></div>
      </div>
      <div class="card chart-card">
        <div class="card-head"><span>滞销 TOP {{ slow.length }}</span></div>
        <div ref="slowRef" class="chart-box"></div>
      </div>
    </div>

    <!-- 低库存预警表 -->
    <div class="card table-card">
      <div class="card-head">
        <span>低库存预警（可用量 &lt; 安全库存）</span>
        <el-tag v-if="lowStock.length" type="danger" effect="light" round>{{ lowStock.length }} 条</el-tag>
      </div>
      <el-table :data="lowStock" size="small" style="width: 100%">
        <el-table-column prop="warehouseName" label="仓库" width="160" />
        <el-table-column prop="skuCode" label="SKU" width="140" />
        <el-table-column prop="goodsName" label="商品" min-width="160" show-overflow-tooltip />
        <el-table-column prop="availableQty" label="可用量" width="100" align="right" />
        <el-table-column prop="safetyStock" label="安全库存" width="100" align="right" />
        <el-table-column prop="shortageQuantity" label="缺口" width="100" align="right">
          <template #default="{ row }">
            <span class="num danger">{{ row.shortageQuantity }}</span>
          </template>
        </el-table-column>
        <el-table-column label="建议" width="120">
          <template #default="{ row }">
            <el-button size="small" type="primary" link @click="restock(row)">生成补货入库</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!lowStock.length" description="库存水位健康，暂无缺货" :image-size="80" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, watch, onMounted, onBeforeUnmount } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import * as echarts from 'echarts'
import { ElMessage } from 'element-plus'
import { statisticsApi } from '@/api/statistics'
import type {
  StatisticsOverview,
  InOutTrendPoint,
  WarehouseStock,
  SlowMovingItem,
  MovingRate,
  LowStockItem
} from '@/api/statistics'

const loading = ref(false)
const overview = ref<StatisticsOverview | null>(null)
const trend = ref<InOutTrendPoint[]>([])
const stocks = ref<WarehouseStock[]>([])
const slow = ref<SlowMovingItem[]>([])
const rate = ref<MovingRate>({ days: 30, totalSku: 0, movingSku: 0, rate: 0 })
const lowStock = ref<LowStockItem[]>([])

const kpis = ref([
  { label: '仓库总数', value: 0, icon: 'OfficeBuilding', bg: '#e6f1fb', color: '#185fa5' },
  { label: '商品 SKU', value: 0, icon: 'Goods', bg: '#e6f4ee', color: '#127a58' },
  { label: '在库总量', value: 0, icon: 'Box', bg: '#fdf3e3', color: '#9a5f0c' },
  { label: '可用量', value: 0, icon: 'Checked', bg: '#eaf6ec', color: '#2f9e44' },
  { label: '冻结量', value: 0, icon: 'Lock', bg: '#f0ecfb', color: '#6741d9' },
  { label: '低库存预警', value: 0, icon: 'Warning', bg: '#fdeeee', color: '#b5322f' }
])

const trendRange = ref('30')
const trendRef = ref<HTMLElement>()
const gaugeRef = ref<HTMLElement>()
const stockRef = ref<HTMLElement>()
const slowRef = ref<HTMLElement>()

let trendChart: echarts.ECharts | null = null
let gaugeChart: echarts.ECharts | null = null
let stockChart: echarts.ECharts | null = null
let slowChart: echarts.ECharts | null = null

async function loadData() {
  loading.value = true
  try {
    const [ov, ws, sm, mr, ls] = await Promise.all([
      statisticsApi.overview(),
      statisticsApi.warehouseStock(),
      statisticsApi.slowMoving(10),
      statisticsApi.movingRate(30),
      statisticsApi.lowStock()
    ])
    overview.value = ov
    stocks.value = ws
    slow.value = sm
    rate.value = mr
    lowStock.value = ls

    kpis.value[0].value = ov.warehouseCount
    kpis.value[1].value = ov.skuCount
    kpis.value[2].value = ov.totalQty
    kpis.value[3].value = ov.availableQty
    kpis.value[4].value = ov.frozenQty
    kpis.value[5].value = ov.lowStockCount

    await loadTrend()
    renderGauge()
    renderStock()
    renderSlow()
  } catch (e: any) {
    ElMessage.error(e?.message || '加载 BI 数据失败')
  } finally {
    loading.value = false
  }
}

async function loadTrend() {
  const days = trendRange.value === '7' ? 7 : 30
  trend.value = await statisticsApi.inOutTrend(days)
  renderTrend()
}

function renderTrend() {
  if (!trendRef.value) return
  if (!trendChart) trendChart = echarts.init(trendRef.value)
  const labels = trend.value.map((d) => d.date.slice(5))
  trendChart.setOption({
    grid: { left: 44, right: 16, top: 28, bottom: 28 },
    tooltip: { trigger: 'axis' },
    legend: { data: ['入库量', '出库量'], top: 0, right: 0, icon: 'circle', itemWidth: 8, itemHeight: 8 },
    xAxis: { type: 'category', data: labels, axisLine: { lineStyle: { color: '#e4e9f0' } }, axisLabel: { color: '#93a1b5' } },
    yAxis: { type: 'value', splitLine: { lineStyle: { color: '#eef1f6' } }, axisLabel: { color: '#93a1b5' } },
    series: [
      { name: '入库量', type: 'line', smooth: true, data: trend.value.map((d) => d.inQty), itemStyle: { color: '#185fa5' }, areaStyle: { opacity: 0.08 }, lineStyle: { width: 2 } },
      { name: '出库量', type: 'line', smooth: true, data: trend.value.map((d) => d.outQty), itemStyle: { color: '#85b7eb' }, areaStyle: { opacity: 0.06 }, lineStyle: { width: 2 } }
    ]
  })
}

function renderGauge() {
  if (!gaugeRef.value) return
  if (!gaugeChart) gaugeChart = echarts.init(gaugeRef.value)
  const r = rate.value.rate
  gaugeChart.setOption({
    series: [
      {
        type: 'gauge',
        startAngle: 210,
        endAngle: -30,
        min: 0,
        max: 100,
        progress: { show: true, width: 14, roundCap: true },
        axisLine: { lineStyle: { width: 14, color: [[1, '#eef1f6']] } },
        axisTick: { show: false },
        splitLine: { show: false },
        axisLabel: { show: false },
        pointer: { show: false },
        anchor: { show: false },
        itemStyle: { color: r >= 60 ? '#2f9e44' : r >= 30 ? '#f08c00' : '#e03131' },
        detail: { valueAnimation: true, fontSize: 30, fontWeight: 600, offsetCenter: [0, 0], formatter: '{value}%', color: '#1f2d3d' },
        data: [{ value: r }]
      }
    ]
  })
}

function renderStock() {
  if (!stockRef.value) return
  if (!stockChart) stockChart = echarts.init(stockRef.value)
  const colors = ['#185fa5', '#378add', '#85b7eb', '#5dcaa5', '#ba7517', '#9c6ade']
  stockChart.setOption({
    grid: { left: 44, right: 16, top: 28, bottom: 28 },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    legend: { data: ['在库量', '可用量'], top: 0, right: 0, icon: 'circle', itemWidth: 8, itemHeight: 8 },
    xAxis: { type: 'category', data: stocks.value.map((s) => s.warehouseName), axisLine: { lineStyle: { color: '#e4e9f0' } }, axisLabel: { color: '#93a1b5' } },
    yAxis: { type: 'value', splitLine: { lineStyle: { color: '#eef1f6' } }, axisLabel: { color: '#93a1b5' } },
    series: [
      { name: '在库量', type: 'bar', data: stocks.value.map((s) => s.totalQty), itemStyle: { color: '#185fa5', borderRadius: [4, 4, 0, 0] } },
      { name: '可用量', type: 'bar', data: stocks.value.map((s) => s.availableQty), itemStyle: { color: colors[2], borderRadius: [4, 4, 0, 0] } }
    ]
  })
}

function renderSlow() {
  if (!slowRef.value) return
  if (!slowChart) slowChart = echarts.init(slowRef.value)
  const top = [...slow.value].slice(0, 10).reverse()
  slowChart.setOption({
    grid: { left: 110, right: 36, top: 10, bottom: 20 },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, formatter: (p: any) => `${p[0].name}<br/>滞销 ${p[0].value} 天` },
    xAxis: { type: 'value', name: '天', splitLine: { lineStyle: { color: '#eef1f6' } }, axisLabel: { color: '#93a1b5' } },
    yAxis: { type: 'category', data: top.map((s) => `${s.goodsName}`), axisLine: { lineStyle: { color: '#e4e9f0' } }, axisLabel: { color: '#55637a', width: 100, overflow: 'truncate' } },
    series: [
      {
        type: 'bar',
        data: top.map((s) => ({ value: s.lastChangeDays ?? 999, itemStyle: { color: s.warning === 'red' ? '#e03131' : s.warning === 'yellow' ? '#f08c00' : '#85b7eb', borderRadius: [0, 4, 4, 0] } })),
        label: { show: true, position: 'right', color: '#55637a', formatter: (p: any) => (p.value >= 999 ? '从未动销' : `${p.value}天`) }
      }
    ]
  })
}

function restock(row: any) {
  ElMessage.info(`已为 ${row.warehouseName} 的 ${row.goodsName} 预留补货入口（二期 STEP-19 打通 Agent 自动生成入库单）`)
}

function resize() {
  trendChart?.resize()
  gaugeChart?.resize()
  stockChart?.resize()
  slowChart?.resize()
}

watch(trendRange, () => loadTrend())

onMounted(() => {
  loadData()
  window.addEventListener('resize', resize)
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  trendChart?.dispose()
  gaugeChart?.dispose()
  stockChart?.dispose()
  slowChart?.dispose()
})
</script>

<style scoped lang="scss">
.bi { max-width: 1400px; }
.bi-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 20px;
}
.bi-title { font-size: 24px; font-weight: 600; color: var(--ink-900); letter-spacing: -0.01em; }
.bi-desc { margin-top: 6px; color: var(--ink-400); font-size: 14px; }

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 16px;
}
.kpi-card {
  background: var(--bg-card);
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  padding: 16px;
  display: flex;
  align-items: center;
  gap: 12px;
  transition: box-shadow 0.2s;
  &:hover { box-shadow: var(--shadow-md); }
}
.kpi-icon {
  width: 42px;
  height: 42px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.kpi-body { min-width: 0; }
.kpi-value { font-size: 24px; font-weight: 600; color: var(--ink-900); line-height: 1.1; }
.kpi-label { font-size: 12px; color: var(--ink-400); margin-top: 4px; }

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
.gauge-foot { text-align: center; color: var(--ink-400); font-size: 13px; margin-top: -8px; }
.table-card { padding: 20px; }

.num.danger { color: #e03131; font-weight: 600; }

@media (max-width: 1100px) {
  .kpi-grid { grid-template-columns: repeat(3, 1fr); }
  .chart-grid { grid-template-columns: 1fr; }
}
@media (max-width: 640px) {
  .kpi-grid { grid-template-columns: repeat(2, 1fr); }
}
</style>
