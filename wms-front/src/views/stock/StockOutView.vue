<template>
  <div class="page">
    <div class="page-header">
      <div>
        <div class="page-title">出库单</div>
        <div class="page-desc">销售/拣货等出库作业，执行时校验可用库存并扣减，不足整单拦截</div>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新建出库单</el-button>
    </div>

    <!-- 筛选 -->
    <div class="filter-bar">
      <el-input
        v-model="query.outNo"
        placeholder="出库单号"
        clearable
        style="width: 190px"
        @keyup.enter="load"
        @clear="load"
      />
      <el-select v-model="query.type" placeholder="出库类型" clearable style="width: 150px" @change="load">
        <el-option v-for="s in STOCK_OUT_TYPE" :key="s.value" :label="s.label" :value="s.value" />
      </el-select>
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 130px" @change="load">
        <el-option v-for="s in STOCK_OUT_STATUS" :key="s.value" :label="s.label" :value="s.value" />
      </el-select>
      <el-button type="primary" plain :icon="Search" @click="load">查询</el-button>
      <el-button :icon="Refresh" @click="reset">重置</el-button>
    </div>

    <!-- 表格 -->
    <div class="card">
      <el-table :data="list" v-loading="loading" style="width: 100%">
        <el-table-column prop="outNo" label="出库单号" width="180">
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="openDetail(row)">{{ row.outNo }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="120">
          <template #default="{ row }">
            <el-tag effect="plain" size="small">{{ typeLabel(row.type) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="仓库" width="150">
          <template #default="{ row }">{{ warehouseName(row.warehouseId) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <span class="pill" :class="`pill--${statusMeta(STOCK_OUT_STATUS, row.status).type}`">
              {{ statusMeta(STOCK_OUT_STATUS, row.status).label }}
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
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 0" link type="primary" @click="submit(row)">提交</el-button>
            <el-button v-if="row.status === 1" link type="success" @click="openAudit(row, true)">通过</el-button>
            <el-button v-if="row.status === 1" link type="danger" @click="openAudit(row, false)">驳回</el-button>
            <el-button v-if="row.status === 2" link type="warning" @click="execute(row)">执行出库</el-button>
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
    <el-dialog v-model="dialogVisible" title="新建出库单" width="640px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="出库仓库" prop="warehouseId">
          <el-select v-model="form.warehouseId" style="width: 100%">
            <el-option v-for="w in warehouses" :key="w.id" :label="w.name" :value="w.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="出库类型" prop="type">
          <el-select v-model="form.type" style="width: 100%">
            <el-option v-for="s in STOCK_OUT_TYPE" :key="s.value" :label="s.label" :value="s.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" placeholder="备注说明" />
        </el-form-item>
        <el-form-item label="出库明细" required>
          <div class="items-editor">
            <div v-for="(item, idx) in form.items" :key="idx" class="item-row">
              <el-select v-model="item.goodsId" placeholder="选择商品" filterable style="flex: 2">
                <el-option v-for="g in goodsList" :key="g.id" :label="`${g.name} (${g.skuCode})`" :value="g.id" />
              </el-select>
              <el-input-number v-model="item.quantity" :min="1" placeholder="数量" style="width: 130px" />
              <el-button link type="danger" :icon="Delete" @click="form.items.splice(idx, 1)" />
            </div>
            <el-button plain :icon="Plus" @click="addItem" style="width: 100%; margin-top: 8px">添加商品行</el-button>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">创建草稿</el-button>
      </template>
    </el-dialog>

    <!-- 驳回对话框 -->
    <el-dialog v-model="rejectVisible" title="驳回原因" width="440px" destroy-on-close>
      <el-input v-model="rejectRemark" type="textarea" :rows="3" placeholder="请输入驳回原因" />
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="saving" @click="doReject">确认驳回</el-button>
      </template>
    </el-dialog>

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" :title="`出库单 ${detailHeader?.outNo || ''}`" size="560px">
      <template v-if="detailHeader">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="单号">{{ detailHeader.outNo }}</el-descriptions-item>
          <el-descriptions-item label="类型">{{ typeLabel(detailHeader.type) }}</el-descriptions-item>
          <el-descriptions-item label="仓库">{{ warehouseName(detailHeader.warehouseId) }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <span class="pill" :class="`pill--${statusMeta(STOCK_OUT_STATUS, detailHeader.status).type}`">
              {{ statusMeta(STOCK_OUT_STATUS, detailHeader.status).label }}
            </span>
          </el-descriptions-item>
          <el-descriptions-item label="经办人">{{ detailHeader.operatorId || '-' }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ formatTime(detailHeader.createTime) }}</el-descriptions-item>
          <el-descriptions-item label="备注" :span="2">{{ detailHeader.remark || '-' }}</el-descriptions-item>
        </el-descriptions>

        <div class="detail-items-title">出库明细</div>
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
          <el-table-column prop="remark" label="备注" min-width="100" show-overflow-tooltip />
        </el-table>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Search, Refresh, Delete } from '@element-plus/icons-vue'
import { stockOutApi, type StockOut, type StockOutItem } from '@/api/stockOut'
import { warehouseApi, type Warehouse } from '@/api/warehouse'
import { goodsApi, type Goods } from '@/api/goods'
import { useGoodsDict } from '@/composables/useGoodsDict'
import { STOCK_OUT_TYPE, STOCK_OUT_STATUS, statusMeta } from '@/constants/status'

const list = ref<StockOut[]>([])
const total = ref(0)
const loading = ref(false)
const warehouses = ref<Warehouse[]>([])
const goodsList = ref<Goods[]>([])
const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const rejectVisible = ref(false)
const rejectRemark = ref('')
const rejectId = ref<number>()
const detailVisible = ref(false)
const detailHeader = ref<StockOut | null>(null)
const detailItems = ref<any[]>([])

const query = reactive({ pageNum: 1, pageSize: 10, outNo: '', type: '', status: undefined as number | undefined })
const form = reactive({ warehouseId: undefined as number | undefined, type: '', remark: '', items: [] as StockOutItem[] })

const rules: FormRules = {
  warehouseId: [{ required: true, message: '请选择仓库', trigger: 'change' }],
  type: [{ required: true, message: '请选择出库类型', trigger: 'change' }]
}

const { name: gName, sku: gSku } = useGoodsDict()

function typeLabel(v: string) {
  return STOCK_OUT_TYPE.find((s) => s.value === v)?.label || v || '-'
}
function warehouseName(id?: number) {
  return warehouses.value.find((w) => w.id === id)?.name || `#${id ?? '-'}`
}
function formatTime(t?: string) {
  return t ? t.replace('T', ' ').slice(0, 19) : '-'
}

async function load() {
  loading.value = true
  try {
    const res = (await stockOutApi.page({ ...query })) as any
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

function reset() {
  Object.assign(query, { pageNum: 1, outNo: '', type: '', status: undefined })
  load()
}

function addItem() {
  form.items.push({ goodsId: undefined as any, quantity: 1 })
}

function openCreate() {
  Object.assign(form, { warehouseId: warehouses.value[0]?.id, type: '', remark: '', items: [{ goodsId: undefined as any, quantity: 1 }] })
  dialogVisible.value = true
}

async function save() {
  await formRef.value?.validate().catch(() => Promise.reject())
  if (!form.items.length || form.items.some((i) => !i.goodsId)) {
    ElMessage.warning('请选择商品并填写明细')
    return
  }
  saving.value = true
  try {
    await stockOutApi.create({ warehouseId: form.warehouseId!, type: form.type, remark: form.remark, items: form.items })
    ElMessage.success('出库单草稿已创建')
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function submit(row: StockOut | any) {
  await ElMessageBox.confirm(`确认提交出库单 ${row.outNo} 进入审核？`, '提交', { type: 'warning' })
  await stockOutApi.submit(row.id)
  ElMessage.success('已提交，等待审核')
  load()
}

function openAudit(row: StockOut | any, approve: boolean) {
  if (approve) {
    doAudit(row.id, true)
  } else {
    rejectId.value = row.id
    rejectRemark.value = ''
    rejectVisible.value = true
  }
}

async function doAudit(id: number, approve: boolean, remark = '') {
  await stockOutApi.audit({ id, approve, remark })
  ElMessage.success(approve ? '已通过' : '已驳回')
  rejectVisible.value = false
  load()
}

function doReject() {
  if (!rejectId.value) return
  doAudit(rejectId.value, false, rejectRemark.value)
}

async function execute(row: StockOut | any) {
  await ElMessageBox.confirm(`确认执行出库 ${row.outNo}？执行后扣减库存，库存不足将整单拦截`, '执行出库', { type: 'warning' })
  saving.value = true
  try {
    await stockOutApi.execute(row.id)
    ElMessage.success('出库完成，库存已扣减')
    load()
  } finally {
    saving.value = false
  }
}

async function openDetail(row: StockOut | any) {
  const res = (await stockOutApi.detail(row.id)) as any
  detailHeader.value = res.header
  detailItems.value = res.items || []
  detailVisible.value = true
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
.items-editor {
  width: 100%;
  .item-row {
    display: flex;
    align-items: center;
    gap: 10px;
    margin-bottom: 8px;
  }
}
.detail-items-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--ink-900);
  margin: 20px 0 10px;
}
</style>
