<template>
  <div class="page">
    <div class="page-header">
      <div>
        <div class="page-title">库存查询</div>
        <div class="page-desc">实时查看各仓库商品库存与可用量，支持低库存预警筛选</div>
      </div>
    </div>

    <!-- 筛选 -->
    <div class="filter-bar">
      <el-select v-model="query.warehouseId" placeholder="仓库" clearable style="width: 170px" @change="load">
        <el-option v-for="w in warehouses" :key="w.id" :label="w.name" :value="w.id" />
      </el-select>
      <el-select
        v-model="query.goodsId"
        placeholder="商品"
        clearable
        filterable
        style="width: 220px"
        @change="load"
      >
        <el-option v-for="g in goodsList" :key="g.id" :label="`${g.name} (${g.skuCode})`" :value="g.id" />
      </el-select>
      <el-checkbox v-model="lowStockOnly" style="margin-left: 4px" @change="load">仅看低库存</el-checkbox>
      <el-button type="primary" plain :icon="Search" @click="load">查询</el-button>
      <el-button :icon="Refresh" @click="reset">重置</el-button>
    </div>

    <!-- 表格 -->
    <div class="card">
      <el-table :data="list" v-loading="loading" style="width: 100%">
        <el-table-column label="商品" min-width="200">
          <template #default="{ row }">
            <div style="font-weight: 500; color: var(--ink-900)">{{ row.goodsName || `#${row.goodsId}` }}</div>
            <div style="font-size: 12px; color: var(--ink-400); font-family: var(--font-mono)">{{ row.skuCode }}</div>
          </template>
        </el-table-column>
        <el-table-column label="仓库" width="140">
          <template #default="{ row }">{{ row.warehouseName || `#${row.warehouseId}` }}</template>
        </el-table-column>
        <el-table-column label="库位" width="130">
          <template #default="{ row }">
            <span style="font-family: var(--font-mono); color: var(--ink-700)">{{ row.locationCode || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="quantity" label="在库量" width="100" align="right">
          <template #default="{ row }">
            <span style="font-weight: 600">{{ row.quantity }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="frozenQuantity" label="冻结量" width="100" align="right">
          <template #default="{ row }">
            <span style="color: var(--ink-400)">{{ row.frozenQuantity }}</span>
          </template>
        </el-table-column>
        <el-table-column label="可用量" width="100" align="right">
          <template #default="{ row }">
            <span class="pill" :class="row.availableQuantity <= 0 ? 'pill--danger' : 'pill--success'">
              {{ row.availableQuantity }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="安全库存" width="110" align="right">
          <template #default="{ row }">
            <span style="color: var(--ink-400)">{{ row.safetyStock ?? '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="库存状态" width="110">
          <template #default="{ row }">
            <span class="pill" :class="stockPill(row)">{{ stockLabel(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="updateTime" label="更新时间" width="180">
          <template #default="{ row }">{{ formatTime(row.updateTime || row.createTime) }}</template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="query.pageNum"
          v-model:page-size="query.pageSize"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @change="load"
        />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { Search, Refresh } from '@element-plus/icons-vue'
import { inventoryApi } from '@/api/inventory'
import { warehouseApi, type Warehouse } from '@/api/warehouse'
import { goodsApi, type Goods } from '@/api/goods'

const list = ref<any[]>([])
const total = ref(0)
const loading = ref(false)
const warehouses = ref<Warehouse[]>([])
const goodsList = ref<Goods[]>([])
const lowStockOnly = ref(false)

const query = reactive({ pageNum: 1, pageSize: 10, warehouseId: undefined as number | undefined, goodsId: undefined as number | undefined })

async function load() {
  loading.value = true
  try {
    const params: Record<string, unknown> = {
      pageNum: query.pageNum,
      pageSize: query.pageSize,
      warehouseId: query.warehouseId,
      goodsId: query.goodsId
    }
    if (lowStockOnly.value) params.lowStock = 1
    const res = (await inventoryApi.page(params)) as any
    list.value = res.records || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

async function loadOptions() {
  const [wr, gr] = await Promise.all([
    warehouseApi.page({ pageNum: 1, pageSize: 100, status: 1 }),
    goodsApi.page({ pageNum: 1, pageSize: 1000 })
  ])
  warehouses.value = (wr as any).records || []
  goodsList.value = (gr as any).records || []
}

function stockPill(row: any) {
  if (row.availableQuantity <= 0) return 'pill--danger'
  if (stockLow(row)) return 'pill--warning'
  return 'pill--success'
}
function stockLow(row: any) {
  const safety = row.safetyStock ?? 0
  return row.availableQuantity < safety
}
function stockLabel(row: any) {
  if (row.availableQuantity <= 0) return '缺货'
  if (stockLow(row)) return '低库存'
  return '充足'
}
function formatTime(t?: string) {
  return t ? t.replace('T', ' ').slice(0, 19) : '-'
}
function reset() {
  Object.assign(query, { pageNum: 1, pageSize: 10, warehouseId: undefined, goodsId: undefined })
  lowStockOnly.value = false
  load()
}

onMounted(async () => {
  await loadOptions()
  load()
})
</script>

<style scoped lang="scss">
.pager {
  display: flex;
  justify-content: flex-end;
  padding: 16px 0 0;
}
</style>
