<template>
  <div class="page">
    <div class="page-header">
      <div>
        <div class="page-title">波次拣货</div>
        <div class="page-desc">聚合同一仓库的多个待拣货单为一个波次，按库位坐标生成最优行走路径</div>
      </div>
    </div>

    <!-- 筛选 -->
    <div class="filter-bar">
      <el-select v-model="query.warehouseId" placeholder="仓库" clearable style="width: 200px" @change="load">
        <el-option v-for="w in warehouses" :key="w.id" :label="w.name" :value="w.id" />
      </el-select>
      <el-button type="primary" plain :icon="Search" @click="load">查询</el-button>
      <el-button :icon="Refresh" @click="reset">重置</el-button>
      <span class="tip">仅列出【待拣货】状态的拣货单，勾选后点「生成波次」</span>
    </div>

    <!-- 待拣货单表格 -->
    <div class="card">
      <div class="toolbar">
        <el-button
          type="primary"
          :icon="Share"
          :disabled="selectedIds.length === 0"
          :loading="creating"
          @click="createWave"
        >
          生成波次（已选 {{ selectedIds.length }} 单）
        </el-button>
      </div>
      <el-table
        :data="list"
        v-loading="loading"
        style="width: 100%"
        row-key="id"
        @selection-change="onSelect"
      >
        <el-table-column type="selection" width="46" />
        <el-table-column prop="pickNo" label="拣货单号" width="190" />
        <el-table-column label="仓库" min-width="150">
          <template #default="{ row }">{{ warehouseName(row.warehouseId) }}</template>
        </el-table-column>
        <el-table-column prop="batchNo" label="已分配波次" width="150">
          <template #default="{ row }">
            <el-tag v-if="row.batchNo" effect="plain" size="small" type="success">{{ row.batchNo }}</el-tag>
            <span v-else class="muted">未分配</span>
          </template>
        </el-table-column>
        <el-table-column prop="operatorId" label="拣货员" width="90">
          <template #default="{ row }">{{ row.operatorId ? `#${row.operatorId}` : '-' }}</template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" min-width="170">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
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

    <!-- 波次结果 -->
    <div v-if="waveResult" class="card result-card">
      <div class="result-head">
        <div>
          <div class="result-title">波次已生成：<span class="wave-no">{{ waveResult.waveNo }}</span></div>
          <div class="result-sub">共聚合 {{ waveResult.pickingCount }} 个拣货单，建议按以下顺序行走</div>
        </div>
        <el-button text :icon="Document" @click="waveResult = null">收起</el-button>
      </div>

      <el-timeline class="wave-path">
        <el-timeline-item
          v-for="node in waveResult.path"
          :key="node.step"
          :timestamp="`(${node.coorX}, ${node.coorY})`"
          placement="top"
          type="primary"
          :hollow="node.step > 1"
        >
          <div class="node-card">
            <div class="node-head">
              <span class="step-badge">第 {{ node.step }} 站</span>
              <span class="loc-code">{{ node.locationCode }}</span>
            </div>
            <div class="node-items">
              <div v-for="it in node.items" :key="it.pickingId" class="item-row">
                <span class="item-goods">{{ gName(it.goodsId) }}</span>
                <span class="item-meta">{{ gSku(it.goodsId) }} · 单号 {{ it.pickNo }}</span>
                <span class="item-qty">×{{ it.quantity }}</span>
              </div>
            </div>
          </div>
        </el-timeline-item>
      </el-timeline>
    </div>

    <!-- 查询已有波次路径 -->
    <div class="card query-card">
      <div class="query-head">查询已有波次路径</div>
      <div class="filter-bar">
        <el-input v-model="queryWaveNo" placeholder="输入波次号，如 WV20260902xxxx" clearable style="width: 260px" @keyup.enter="queryPath" />
        <el-button type="primary" plain :icon="Search" @click="queryPath">查询路径</el-button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Search, Refresh, Share, Document } from '@element-plus/icons-vue'
import { pickingApi, waveApi, type Picking, type WaveResult } from '@/api/picking'
import { warehouseApi, type Warehouse } from '@/api/warehouse'
import { useGoodsDict } from '@/composables/useGoodsDict'

const list = ref<Picking[]>([])
const total = ref(0)
const loading = ref(false)
const warehouses = ref<Warehouse[]>([])
const selectedIds = ref<number[]>([])
const creating = ref(false)
const waveResult = ref<WaveResult | null>(null)
const queryWaveNo = ref('')

const query = reactive({ pageNum: 1, pageSize: 10, warehouseId: undefined as number | undefined, status: 0 })

const { name: gName, sku: gSku } = useGoodsDict()

function warehouseName(id?: number) {
  return warehouses.value.find((w) => w.id === id)?.name || `#${id ?? '-'}`
}
function formatTime(t?: string) {
  return t ? t.replace('T', ' ').slice(0, 19) : '-'
}
function onSelect(rows: any[]) {
  selectedIds.value = rows.map((r) => r.id)
}

async function loadWarehouses() {
  const res = (await warehouseApi.page({ pageNum: 1, pageSize: 100, status: 1 })) as any
  warehouses.value = res.records || []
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
function reset() {
  Object.assign(query, { pageNum: 1, warehouseId: undefined, status: 0 })
  load()
}

async function createWave() {
  if (!query.warehouseId) {
    ElMessage.warning('请先选择仓库')
    return
  }
  if (selectedIds.value.length === 0) return
  creating.value = true
  try {
    const res = await waveApi.create(query.warehouseId, selectedIds.value)
    waveResult.value = res
    selectedIds.value = []
    ElMessage.success(`波次 ${res.waveNo} 已生成`)
    load()
  } catch {
    /* 错误已在拦截器提示 */
  } finally {
    creating.value = false
  }
}

async function queryPath() {
  if (!queryWaveNo.value) {
    ElMessage.warning('请输入波次号')
    return
  }
  const res = await waveApi.path(queryWaveNo.value)
  waveResult.value = { waveNo: queryWaveNo.value, pickingCount: 0, path: res }
}

onMounted(async () => {
  await loadWarehouses()
  load()
})
</script>

<style scoped lang="scss">
.tip {
  font-size: 12px;
  color: var(--ink-400);
  margin-left: 4px;
}
.toolbar {
  margin-bottom: 12px;
}
.muted {
  color: var(--ink-400);
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding: 16px 0 0;
}
.result-card {
  margin-top: 16px;
  border: 1px solid var(--brand-200);
}
.result-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 8px;
}
.result-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--ink-900);
}
.wave-no {
  font-family: var(--font-mono);
  color: var(--brand-600);
}
.result-sub {
  font-size: 12px;
  color: var(--ink-400);
  margin-top: 4px;
}
.wave-path {
  padding: 8px 0 0 4px;
}
.node-card {
  background: var(--bg);
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 10px 14px;
}
.node-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}
.step-badge {
  background: var(--brand-600);
  color: #fff;
  font-size: 12px;
  font-weight: 600;
  border-radius: 6px;
  padding: 2px 8px;
}
.loc-code {
  font-family: var(--font-mono);
  font-weight: 600;
  color: var(--ink-900);
}
.node-items {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.item-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.item-goods {
  font-weight: 500;
  color: var(--ink-900);
}
.item-meta {
  font-size: 12px;
  color: var(--ink-400);
  font-family: var(--font-mono);
}
.item-qty {
  margin-left: auto;
  font-weight: 600;
  color: var(--brand-600);
}
.query-card {
  margin-top: 16px;
}
.query-head {
  font-size: 13px;
  font-weight: 500;
  color: var(--ink-900);
  margin-bottom: 12px;
}
</style>
