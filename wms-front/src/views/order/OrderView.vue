<template>
  <div class="page">
    <div class="page-header">
      <div>
        <div class="page-title">电商订单</div>
        <div class="page-desc">导入各平台销售订单，校验库存后生成拣货单，联动出库</div>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">导入订单</el-button>
    </div>

    <!-- 筛选 -->
    <div class="filter-bar">
      <el-input
        v-model="query.orderNo"
        placeholder="订单号"
        clearable
        style="width: 190px"
        @keyup.enter="load"
        @clear="load"
      />
      <el-select v-model="query.platform" placeholder="平台" clearable style="width: 140px" @change="load">
        <el-option v-for="p in ORDER_PLATFORM" :key="p.value" :label="p.label" :value="p.value" />
      </el-select>
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 130px" @change="load">
        <el-option v-for="s in ORDER_STATUS" :key="s.value" :label="s.label" :value="s.value" />
      </el-select>
      <el-button type="primary" plain :icon="Search" @click="load">查询</el-button>
      <el-button :icon="Refresh" @click="reset">重置</el-button>
    </div>

    <!-- 表格 -->
    <div class="card">
      <el-table :data="list" v-loading="loading" style="width: 100%">
        <el-table-column prop="orderNo" label="订单号" width="190">
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="openDetail(row)">{{ row.orderNo }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="平台" width="100">
          <template #default="{ row }">
            <el-tag effect="plain" size="small">{{ platformLabel(row.platform) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="buyerName" label="买家" width="110">
          <template #default="{ row }">{{ row.buyerName || '-' }}</template>
        </el-table-column>
        <el-table-column label="发货仓库" width="150">
          <template #default="{ row }">{{ warehouseName(row.warehouseId) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <span class="pill" :class="`pill--${statusMeta(ORDER_STATUS, row.status).type}`">
              {{ statusMeta(ORDER_STATUS, row.status).label }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="address" label="收货地址" min-width="160" show-overflow-tooltip />
        <el-table-column prop="createTime" label="创建时间" width="170">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 0" link type="primary" @click="createPicking(row)">生成拣货单</el-button>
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

    <!-- 导入订单对话框 -->
    <el-dialog v-model="dialogVisible" title="导入电商订单" width="640px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="订单号" prop="orderNo">
          <el-input v-model="form.orderNo" placeholder="电商平台原始订单号（全局唯一）" />
        </el-form-item>
        <el-form-item label="平台" prop="platform">
          <el-select v-model="form.platform" style="width: 100%">
            <el-option v-for="p in ORDER_PLATFORM" :key="p.value" :label="p.label" :value="p.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="买家">
          <el-input v-model="form.buyerName" placeholder="买家姓名" />
        </el-form-item>
        <el-form-item label="发货仓库" prop="warehouseId">
          <el-select v-model="form.warehouseId" style="width: 100%">
            <el-option v-for="w in warehouses" :key="w.id" :label="w.name" :value="w.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="收货地址">
          <el-input v-model="form.address" type="textarea" :rows="2" placeholder="收货地址" />
        </el-form-item>
        <el-form-item label="商品明细" required>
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
        <el-button type="primary" :loading="saving" @click="save">导入订单</el-button>
      </template>
    </el-dialog>

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" :title="`订单 ${detailHeader?.orderNo || ''}`" size="560px">
      <template v-if="detailHeader">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="订单号">{{ detailHeader.orderNo }}</el-descriptions-item>
          <el-descriptions-item label="平台">{{ platformLabel(detailHeader.platform) }}</el-descriptions-item>
          <el-descriptions-item label="买家">{{ detailHeader.buyerName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <span class="pill" :class="`pill--${statusMeta(ORDER_STATUS, detailHeader.status).type}`">
              {{ statusMeta(ORDER_STATUS, detailHeader.status).label }}
            </span>
          </el-descriptions-item>
          <el-descriptions-item label="仓库">{{ warehouseName(detailHeader.warehouseId) }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ formatTime(detailHeader.createTime) }}</el-descriptions-item>
          <el-descriptions-item label="收货地址" :span="2">{{ detailHeader.address || '-' }}</el-descriptions-item>
        </el-descriptions>

        <div class="detail-items-title">商品明细</div>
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
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Search, Refresh, Delete } from '@element-plus/icons-vue'
import { orderApi, type WmsOrder, type OrderItem } from '@/api/order'
import { pickingApi } from '@/api/picking'
import { warehouseApi, type Warehouse } from '@/api/warehouse'
import { goodsApi, type Goods } from '@/api/goods'
import { useGoodsDict } from '@/composables/useGoodsDict'
import { ORDER_STATUS, ORDER_PLATFORM, statusMeta } from '@/constants/status'

const list = ref<WmsOrder[]>([])
const total = ref(0)
const loading = ref(false)
const warehouses = ref<Warehouse[]>([])
const goodsList = ref<Goods[]>([])
const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const detailVisible = ref(false)
const detailHeader = ref<WmsOrder | null>(null)
const detailItems = ref<any[]>([])

const query = reactive({ pageNum: 1, pageSize: 10, orderNo: '', platform: '', status: undefined as number | undefined })
const form = reactive({
  orderNo: '', platform: '', buyerName: '', warehouseId: undefined as number | undefined,
  address: '', remark: '', items: [] as OrderItem[]
})

const rules: FormRules = {
  orderNo: [{ required: true, message: '请输入订单号', trigger: 'blur' }],
  platform: [{ required: true, message: '请选择平台', trigger: 'change' }],
  warehouseId: [{ required: true, message: '请选择发货仓库', trigger: 'change' }]
}

const { name: gName, sku: gSku } = useGoodsDict()

function platformLabel(v: string) {
  return ORDER_PLATFORM.find((p) => p.value === v)?.label || v || '-'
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
    const res = (await orderApi.page({ ...query })) as any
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
  Object.assign(query, { pageNum: 1, orderNo: '', platform: '', status: undefined })
  load()
}

function addItem() {
  form.items.push({ goodsId: undefined as any, quantity: 1 })
}

function openCreate() {
  Object.assign(form, { orderNo: '', platform: '', buyerName: '', warehouseId: warehouses.value[0]?.id, address: '', remark: '', items: [{ goodsId: undefined as any, quantity: 1 }] })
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
    await orderApi.importOrder({ orderNo: form.orderNo, platform: form.platform, buyerName: form.buyerName, warehouseId: form.warehouseId!, address: form.address, remark: form.remark, items: form.items })
    ElMessage.success('订单导入成功')
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function createPicking(row: WmsOrder | any) {
  await ElMessageBox.confirm(`确认为订单 ${row.orderNo} 生成拣货单？系统将冻结所需库存`, '生成拣货单', { type: 'warning' })
  await pickingApi.createForOrder(row.id)
  ElMessage.success('拣货单已生成，库存已冻结')
  load()
}

async function openDetail(row: WmsOrder | any) {
  const res = (await orderApi.detail(row.id)) as any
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
