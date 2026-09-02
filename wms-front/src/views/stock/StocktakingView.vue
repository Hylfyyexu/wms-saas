<template>
  <div class="page">
    <div class="page-header">
      <div>
        <div class="page-title">库存盘点</div>
        <div class="page-desc">发起盘点 → 录入实盘 → 完成确认，按差异修正库存（高级版套餐）</div>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新建盘点单</el-button>
    </div>

    <!-- 筛选 -->
    <div class="filter-bar">
      <el-input
        v-model="query.takeNo"
        placeholder="盘点单号"
        clearable
        style="width: 190px"
        @keyup.enter="load"
        @clear="load"
      />
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 130px" @change="load">
        <el-option v-for="s in STOCKTAKING_STATUS" :key="s.value" :label="s.label" :value="s.value" />
      </el-select>
      <el-button type="primary" plain :icon="Search" @click="load">查询</el-button>
      <el-button :icon="Refresh" @click="reset">重置</el-button>
    </div>

    <!-- 表格 -->
    <div class="card">
      <el-table :data="list" v-loading="loading" style="width: 100%">
        <el-table-column prop="takeNo" label="盘点单号" width="180">
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="openDetail(row)">{{ row.takeNo }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="仓库" width="150">
          <template #default="{ row }">{{ warehouseName(row.warehouseId) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <span class="pill" :class="`pill--${statusMeta(STOCKTAKING_STATUS, row.status).type}`">
              {{ statusMeta(STOCKTAKING_STATUS, row.status).label }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="operatorId" label="经办人" width="90">
          <template #default="{ row }">{{ row.operatorId ? `#${row.operatorId}` : '-' }}</template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip />
        <el-table-column prop="createTime" label="创建时间" width="170">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 0" link type="primary" @click="start(row)">发起盘点</el-button>
            <el-button v-if="row.status === 1" link type="primary" @click="openWork(row)">录入实盘</el-button>
            <el-button v-if="row.status === 2" link type="success" @click="confirm(row)">确认盘点</el-button>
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

    <!-- 新建对话框 -->
    <el-dialog v-model="dialogVisible" title="新建盘点单" width="480px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="盘点仓库" prop="warehouseId">
          <el-select v-model="form.warehouseId" style="width: 100%">
            <el-option v-for="w in warehouses" :key="w.id" :label="w.name" :value="w.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" placeholder="盘点说明" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">创建草稿</el-button>
      </template>
    </el-dialog>

    <!-- 盘点作业抽屉 -->
    <el-drawer v-model="workVisible" :title="`盘点作业 ${workHeader?.takeNo || ''}`" size="680px">
      <template v-if="workHeader">
        <el-alert
          type="info"
          :closable="false"
          style="margin-bottom: 14px"
          :title="`状态：${statusMeta(STOCKTAKING_STATUS, workHeader.status).label} · 共 ${workItems.length} 项，请在下方录入实盘数量`"
        />
        <el-table :data="workItems" style="width: 100%">
          <el-table-column label="商品" min-width="180">
            <template #default="{ row }">
              <div style="font-weight: 500; color: var(--ink-900)">{{ gName(row.goodsId) }}</div>
              <div style="font-size: 12px; color: var(--ink-400); font-family: var(--font-mono)">{{ gSku(row.goodsId) }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="bookQty" label="账面数" width="80" align="right">
            <template #default="{ row }">{{ row.bookQty }}</template>
          </el-table-column>
          <el-table-column label="实盘数" width="120">
            <template #default="{ row }">
              <el-input-number v-model="row.realQty" :min="0" size="small" style="width: 100px" @change="updateReal(workHeader.id, row)" />
            </template>
          </el-table-column>
          <el-table-column label="差异" width="80" align="right">
            <template #default="{ row }">
              <span :style="{ color: diffColor(row) }" style="font-weight: 600">{{ diffQty(row) }}</span>
            </template>
          </el-table-column>
        </el-table>
        <div class="work-footer">
          <el-button :loading="saving" @click="refreshWork">刷新</el-button>
          <el-button v-if="workHeader.status === 1" type="primary" :loading="saving" @click="finish(workHeader)">
            完成实盘录入
          </el-button>
        </div>
      </template>
    </el-drawer>

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" :title="`盘点单 ${detailHeader?.takeNo || ''}`" size="560px">
      <template v-if="detailHeader">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="单号">{{ detailHeader.takeNo }}</el-descriptions-item>
          <el-descriptions-item label="仓库">{{ warehouseName(detailHeader.warehouseId) }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <span class="pill" :class="`pill--${statusMeta(STOCKTAKING_STATUS, detailHeader.status).type}`">
              {{ statusMeta(STOCKTAKING_STATUS, detailHeader.status).label }}
            </span>
          </el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ formatTime(detailHeader.createTime) }}</el-descriptions-item>
          <el-descriptions-item label="备注" :span="2">{{ detailHeader.remark || '-' }}</el-descriptions-item>
        </el-descriptions>

        <div class="detail-items-title">盘点明细</div>
        <el-table :data="detailItems" style="width: 100%">
          <el-table-column label="商品" min-width="170">
            <template #default="{ row }">
              <div style="font-weight: 500; color: var(--ink-900)">{{ gName(row.goodsId) }}</div>
              <div style="font-size: 12px; color: var(--ink-400); font-family: var(--font-mono)">{{ gSku(row.goodsId) }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="bookQty" label="账面" width="70" align="right" />
          <el-table-column prop="realQty" label="实盘" width="70" align="right" />
          <el-table-column label="差异" width="70" align="right">
            <template #default="{ row }">
              <span :style="{ color: diffColor(row) }" style="font-weight: 600">{{ diffQty(row) }}</span>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Search, Refresh } from '@element-plus/icons-vue'
import { stocktakingApi, type Stocktaking, type StocktakingItem } from '@/api/stocktaking'
import { warehouseApi, type Warehouse } from '@/api/warehouse'
import { useGoodsDict } from '@/composables/useGoodsDict'
import { STOCKTAKING_STATUS, statusMeta } from '@/constants/status'

const list = ref<Stocktaking[]>([])
const total = ref(0)
const loading = ref(false)
const warehouses = ref<Warehouse[]>([])
const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const workVisible = ref(false)
const workHeader = ref<Stocktaking | null>(null)
const workItems = ref<StocktakingItem[]>([])
const detailVisible = ref(false)
const detailHeader = ref<Stocktaking | null>(null)
const detailItems = ref<StocktakingItem[]>([])

const query = reactive({ pageNum: 1, pageSize: 10, takeNo: '', status: undefined as number | undefined })
const form = reactive({ warehouseId: undefined as number | undefined, remark: '' })

const rules: FormRules = {
  warehouseId: [{ required: true, message: '请选择仓库', trigger: 'change' }]
}

const { name: gName, sku: gSku } = useGoodsDict()

function warehouseName(id?: number) {
  return warehouses.value.find((w) => w.id === id)?.name || `#${id ?? '-'}`
}
function formatTime(t?: string) {
  return t ? t.replace('T', ' ').slice(0, 19) : '-'
}
function diffQty(row: StocktakingItem | any) {
  return (row.realQty ?? row.bookQty) - row.bookQty
}
function diffColor(row: StocktakingItem | any) {
  const d = diffQty(row)
  if (d > 0) return 'var(--success)'
  if (d < 0) return 'var(--danger)'
  return 'var(--ink-400)'
}

async function load() {
  loading.value = true
  try {
    const res = (await stocktakingApi.page({ ...query })) as any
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
  Object.assign(query, { pageNum: 1, takeNo: '', status: undefined })
  load()
}

function openCreate() {
  Object.assign(form, { warehouseId: warehouses.value[0]?.id, remark: '' })
  dialogVisible.value = true
}

async function save() {
  await formRef.value?.validate().catch(() => Promise.reject())
  saving.value = true
  try {
    await stocktakingApi.create({ warehouseId: form.warehouseId!, remark: form.remark })
    ElMessage.success('盘点单草稿已创建')
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function start(row: Stocktaking | any) {
  await ElMessageBox.confirm(`确认发起盘点 ${row.takeNo}？系统将自动生成该仓库所有库存明细`, '发起盘点', { type: 'warning' })
  await stocktakingApi.start(row.id)
  ElMessage.success('已发起盘点，明细已生成')
  load()
}

async function openWork(row: Stocktaking | any) {
  const res = (await stocktakingApi.detail(row.id)) as any
  workHeader.value = res.header
  workItems.value = (res.items || []).map((it: any) => ({ ...it, realQty: it.realQty ?? it.bookQty }))
  workVisible.value = true
}

async function refreshWork() {
  if (!workHeader.value) return
  const res = (await stocktakingApi.detail(workHeader.value.id)) as any
  workItems.value = (res.items || []).map((it: any) => ({ ...it, realQty: it.realQty ?? it.bookQty }))
}

async function updateReal(id: number, row: StocktakingItem | any) {
  if (!row.id) return
  await stocktakingApi.enterRealQty(id, { itemId: row.id, realQty: row.realQty })
}

async function finish(row: Stocktaking | any) {
  await ElMessageBox.confirm('确认完成实盘录入？完成后将进入待确认状态', '完成录入', { type: 'warning' })
  await stocktakingApi.finish(row.id)
  ElMessage.success('实盘录入完成')
  workVisible.value = false
  load()
}

async function confirm(row: Stocktaking | any) {
  await ElMessageBox.confirm(`确认盘点 ${row.takeNo}？系统将按实盘差异修正库存并记录流水`, '确认盘点', { type: 'warning' })
  saving.value = true
  try {
    await stocktakingApi.confirm(row.id)
    ElMessage.success('盘点确认完成，库存已修正')
    load()
  } finally {
    saving.value = false
  }
}

async function openDetail(row: Stocktaking | any) {
  const res = (await stocktakingApi.detail(row.id)) as any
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
.work-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 16px;
}
</style>
