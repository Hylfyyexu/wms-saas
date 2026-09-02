<template>
  <div class="page">
    <div class="page-header">
      <div>
        <div class="page-title">库位管理</div>
        <div class="page-desc">为仓库维护库位分区，商品库存精确到具体库位</div>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新建库位</el-button>
    </div>

    <!-- 筛选 -->
    <div class="filter-bar">
      <el-select v-model="query.warehouseId" placeholder="仓库" clearable style="width: 160px" @change="load">
        <el-option v-for="w in warehouses" :key="w.id" :label="w.name" :value="w.id" />
      </el-select>
      <el-input
        v-model="query.locationCode"
        placeholder="库位编码"
        clearable
        style="width: 180px"
        @keyup.enter="load"
        @clear="load"
      />
      <el-select v-model="query.type" placeholder="库位类型" clearable style="width: 140px" @change="load">
        <el-option v-for="t in LOCATION_TYPE" :key="t.value" :label="t.label" :value="t.value" />
      </el-select>
      <el-button type="primary" plain :icon="Search" @click="load">查询</el-button>
      <el-button :icon="Refresh" @click="reset">重置</el-button>
    </div>

    <!-- 表格 -->
    <div class="card">
      <el-table :data="list" v-loading="loading" style="width: 100%">
        <el-table-column prop="locationCode" label="库位编码" width="160">
          <template #default="{ row }">
            <span style="font-weight: 500; color: var(--ink-900); font-family: var(--font-mono)">{{ row.locationCode }}</span>
          </template>
        </el-table-column>
        <el-table-column label="所属仓库" min-width="160">
          <template #default="{ row }">{{ warehouseName(row.warehouseId) }}</template>
        </el-table-column>
        <el-table-column label="库位类型" width="120">
          <template #default="{ row }">
            <el-tag effect="plain" size="small">{{ typeLabel(row.type) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="拣货坐标" width="120">
          <template #default="{ row }">
            <span style="font-family: var(--font-mono); color: var(--ink-700)">
              ({{ row.coorX ?? 0 }}, {{ row.coorY ?? 0 }})
            </span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <span class="pill" :class="statusMeta(STATUS_COMMON, row.status).type === 'success' ? 'pill--success' : 'pill--muted'">
              {{ statusMeta(STATUS_COMMON, row.status).label }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-popconfirm title="确定删除该库位？" @confirm="remove(row.id)">
              <template #reference>
                <el-button link type="danger">删除</el-button>
              </template>
            </el-popconfirm>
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

    <!-- 新建/编辑对话框 -->
    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑库位' : '新建库位'" width="480px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="所属仓库" prop="warehouseId">
          <el-select v-model="form.warehouseId" style="width: 100%" :disabled="isEdit">
            <el-option v-for="w in warehouses" :key="w.id" :label="w.name" :value="w.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="库位编码" prop="locationCode">
          <el-input v-model="form.locationCode" placeholder="如 A-01-01" :disabled="isEdit" />
        </el-form-item>
        <el-form-item label="库位类型" prop="type">
          <el-select v-model="form.type" style="width: 100%">
            <el-option v-for="t in LOCATION_TYPE" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="拣货坐标" prop="coor">
          <div style="display: flex; gap: 10px; align-items: center">
            <span style="color: var(--ink-400)">X</span>
            <el-input-number v-model="form.coorX" :min="0" controls-position="right" style="width: 110px" />
            <span style="color: var(--ink-400)">Y</span>
            <el-input-number v-model="form.coorY" :min="0" controls-position="right" style="width: 110px" />
            <span style="font-size: 12px; color: var(--ink-400)">栅格坐标，波次拣货路径规划用</span>
          </div>
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-radio-group v-model="form.status">
            <el-radio :value="1">启用</el-radio>
            <el-radio :value="0">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Search, Refresh } from '@element-plus/icons-vue'
import { locationApi, type Location, type LocationSaveReq } from '@/api/location'
import { warehouseApi, type Warehouse } from '@/api/warehouse'
import { LOCATION_TYPE, STATUS_COMMON, statusMeta } from '@/constants/status'

const list = ref<Location[]>([])
const total = ref(0)
const loading = ref(false)
const warehouses = ref<Warehouse[]>([])
const dialogVisible = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()

const query = reactive({ pageNum: 1, pageSize: 10, warehouseId: undefined as number | undefined, locationCode: '', type: undefined as number | undefined })
const form = reactive<LocationSaveReq>({ warehouseId: 0, locationCode: '', type: 1, status: 1, coorX: 0, coorY: 0 })

const rules: FormRules = {
  warehouseId: [{ required: true, message: '请选择仓库', trigger: 'change' }],
  locationCode: [{ required: true, message: '请输入库位编码', trigger: 'blur' }],
  type: [{ required: true, message: '请选择库位类型', trigger: 'change' }]
}

function typeLabel(v: number) {
  return LOCATION_TYPE.find((t) => t.value === v)?.label || v
}
function warehouseName(id?: number) {
  return warehouses.value.find((w) => w.id === id)?.name || `#${id ?? '-'}`
}
function formatTime(t?: string) {
  return t ? t.replace('T', ' ').slice(0, 19) : '-'
}

async function loadWarehouses() {
  const res = (await warehouseApi.page({ pageNum: 1, pageSize: 100, status: 1 })) as any
  warehouses.value = res.records || []
}

async function load() {
  loading.value = true
  try {
    const res = (await locationApi.page({ ...query })) as any
    list.value = res.records || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

function reset() {
  Object.assign(query, { pageNum: 1, warehouseId: undefined, locationCode: '', type: undefined })
  load()
}

function openCreate() {
  isEdit.value = false
  Object.assign(form, { id: undefined, warehouseId: warehouses.value[0]?.id || 0, locationCode: '', type: 1, status: 1, coorX: 0, coorY: 0 })
  dialogVisible.value = true
}

function openEdit(row: Location | any) {
  isEdit.value = true
  Object.assign(form, { id: row.id, warehouseId: row.warehouseId, locationCode: row.locationCode, type: row.type, status: row.status, coorX: row.coorX ?? 0, coorY: row.coorY ?? 0 })
  dialogVisible.value = true
}

async function save() {
  await formRef.value?.validate().catch(() => Promise.reject())
  saving.value = true
  try {
    if (isEdit.value) {
      await locationApi.update({ ...form })
      ElMessage.success('更新成功')
    } else {
      await locationApi.create({ ...form })
      ElMessage.success('创建成功')
    }
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function remove(id: number) {
  await locationApi.del(id)
  ElMessage.success('删除成功')
  load()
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
</style>
