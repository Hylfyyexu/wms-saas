<template>
  <div class="page">
    <div class="page-header">
      <div>
        <div class="page-title">拣货单</div>
        <div class="page-desc">按订单生成拣货任务，冻结库存，拣货完成后自动生成出库单</div>
      </div>
    </div>

    <!-- 筛选 -->
    <div class="filter-bar">
      <el-input
        v-model="query.pickNo"
        placeholder="拣货单号"
        clearable
        style="width: 190px"
        @keyup.enter="load"
        @clear="load"
      />
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 130px" @change="load">
        <el-option v-for="s in PICKING_STATUS" :key="s.value" :label="s.label" :value="s.value" />
      </el-select>
      <el-button type="primary" plain :icon="Search" @click="load">查询</el-button>
      <el-button :icon="Refresh" @click="reset">重置</el-button>
    </div>

    <!-- 表格 -->
    <div class="card">
      <el-table :data="list" v-loading="loading" style="width: 100%">
        <el-table-column prop="pickNo" label="拣货单号" width="190">
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="openDetail(row)">{{ row.pickNo }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="仓库" width="150">
          <template #default="{ row }">{{ warehouseName(row.warehouseId) }}</template>
        </el-table-column>
        <el-table-column prop="batchNo" label="批次" width="110">
          <template #default="{ row }">{{ row.batchNo || '-' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <span class="pill" :class="`pill--${statusMeta(PICKING_STATUS, row.status).type}`">
              {{ statusMeta(PICKING_STATUS, row.status).label }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="operatorId" label="拣货员" width="90">
          <template #default="{ row }">{{ row.operatorId ? `#${row.operatorId}` : '-' }}</template>
        </el-table-column>
        <el-table-column prop="finishTime" label="完成时间" width="170">
          <template #default="{ row }">{{ formatTime(row.finishTime) }}</template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="170">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 0" link type="primary" @click="start(row)">开始拣货</el-button>
            <el-button v-if="row.status === 1" link type="success" @click="complete(row)">完成拣货</el-button>
            <el-button link @click="openDetail(row)">详情</el-button>
          </template>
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

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" :title="`拣货单 ${detailHeader?.pickNo || ''}`" size="560px">
      <template v-if="detailHeader">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="拣货单号">{{ detailHeader.pickNo }}</el-descriptions-item>
          <el-descriptions-item label="仓库">{{ warehouseName(detailHeader.warehouseId) }}</el-descriptions-item>
          <el-descriptions-item label="批次">{{ detailHeader.batchNo || '-' }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <span class="pill" :class="`pill--${statusMeta(PICKING_STATUS, detailHeader.status).type}`">
              {{ statusMeta(PICKING_STATUS, detailHeader.status).label }}
            </span>
          </el-descriptions-item>
          <el-descriptions-item label="拣货员">{{ detailHeader.operatorId || '-' }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ formatTime(detailHeader.createTime) }}</el-descriptions-item>
          <el-descriptions-item label="完成时间" :span="2">{{ formatTime(detailHeader.finishTime) }}</el-descriptions-item>
        </el-descriptions>

        <div class="detail-items-title">拣货明细</div>
        <el-table :data="detailItems" style="width: 100%">
          <el-table-column label="商品" min-width="180">
            <template #default="{ row }">
              <div style="font-weight: 500; color: var(--ink-900)">{{ gName(row.goodsId) }}</div>
              <div style="font-size: 12px; color: var(--ink-400); font-family: var(--font-mono)">{{ gSku(row.goodsId) }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="quantity" label="数量" width="80" align="right">
            <template #default="{ row }"><span style="font-weight: 600">{{ row.quantity }}</span></template>
          </el-table-column>
        </el-table>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh } from '@element-plus/icons-vue'
import { pickingApi, type Picking } from '@/api/picking'
import { warehouseApi, type Warehouse } from '@/api/warehouse'
import { useGoodsDict } from '@/composables/useGoodsDict'
import { PICKING_STATUS, statusMeta } from '@/constants/status'

const list = ref<Picking[]>([])
const total = ref(0)
const loading = ref(false)
const warehouses = ref<Warehouse[]>([])
const detailVisible = ref(false)
const detailHeader = ref<Picking | null>(null)
const detailItems = ref<any[]>([])

const query = reactive({ pageNum: 1, pageSize: 10, pickNo: '', status: undefined as number | undefined })

const { name: gName, sku: gSku } = useGoodsDict()

function warehouseName(id?: number) {
  return warehouses.value.find((w) => w.id === id)?.name || `#${id ?? '-'}`
}
function formatTime(t?: string) {
  return t ? t.replace('T', ' ').slice(0, 19) : '-'
}

async function load() {
  loading.value = true
  try {
    const res = (await pickingApi.page({ ...query })) as any
    list.value = res.records || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

async function loadWarehouses() {
  const res = (await warehouseApi.page({ pageNum: 1, pageSize: 100, status: 1 })) as any
  warehouses.value = res.records || []
}

function reset() {
  Object.assign(query, { pageNum: 1, pickNo: '', status: undefined })
  load()
}

async function start(row: Picking | any) {
  await ElMessageBox.confirm(`确认开始拣货 ${row.pickNo}？`, '开始拣货', { type: 'warning' })
  await pickingApi.start(row.id)
  ElMessage.success('已开始拣货')
  load()
}

async function complete(row: Picking | any) {
  await ElMessageBox.confirm(`确认完成拣货 ${row.pickNo}？将解冻库存并自动生成出库单草稿`, '完成拣货', { type: 'warning' })
  loading.value = true
  try {
    await pickingApi.complete(row.id)
    ElMessage.success('拣货完成，已自动生成出库单')
    load()
  } finally {
    loading.value = false
  }
}

async function openDetail(row: Picking | any) {
  const res = (await pickingApi.detail(row.id)) as any
  detailHeader.value = res.header
  detailItems.value = res.items || []
  detailVisible.value = true
}

onMounted(async () => {
  await loadWarehouses()
  load()
})
</script>

<style scoped lang="scss">
.pager {
  display: flex;
  justify-content: flex-end;
  padding: 16px 0 0;
}
.detail-items-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--ink-900);
  margin: 20px 0 10px;
}
</style>
