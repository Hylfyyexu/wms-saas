<template>
  <div class="page">
    <div class="page-header">
      <div>
        <div class="page-title">仓库管理</div>
        <div class="page-desc">维护仓库档案，出入库作业均需归属到具体仓库</div>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新建仓库</el-button>
    </div>

    <!-- 筛选 -->
    <div class="filter-bar">
      <el-input
        v-model="query.warehouseCode"
        placeholder="仓库编码"
        clearable
        style="width: 180px"
        @keyup.enter="load"
        @clear="load"
      />
      <el-input
        v-model="query.name"
        placeholder="仓库名称"
        clearable
        style="width: 180px"
        @keyup.enter="load"
        @clear="load"
      />
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 140px" @change="load">
        <el-option v-for="s in STATUS_COMMON" :key="s.value" :label="s.label" :value="s.value" />
      </el-select>
      <el-button type="primary" plain :icon="Search" @click="load">查询</el-button>
      <el-button :icon="Refresh" @click="reset">重置</el-button>
    </div>

    <!-- 表格 -->
    <div class="card">
      <el-table :data="list" v-loading="loading" style="width: 100%">
        <el-table-column prop="warehouseCode" label="仓库编码" width="140">
          <template #default="{ row }">
            <span style="font-weight: 500; color: var(--ink-900); font-family: var(--font-mono)">{{ row.warehouseCode }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="name" label="仓库名称" min-width="160" />
        <el-table-column label="仓库类型" width="120">
          <template #default="{ row }">
            <el-tag effect="plain" size="small">{{ typeLabel(row.type) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="address" label="地址" min-width="200" show-overflow-tooltip />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <span class="pill" :class="`pill--${statusMeta(STATUS_COMMON, row.status).type}`">{{ statusMeta(STATUS_COMMON, row.status).label }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-popconfirm title="确定删除该仓库？" @confirm="remove(row.id)">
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
    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑仓库' : '新建仓库'" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="仓库编码" prop="warehouseCode">
          <el-input v-model="form.warehouseCode" placeholder="如 WH-A01" :disabled="isEdit" />
        </el-form-item>
        <el-form-item label="仓库名称" prop="name">
          <el-input v-model="form.name" placeholder="请输入仓库名称" />
        </el-form-item>
        <el-form-item label="仓库类型" prop="type">
          <el-select v-model="form.type" style="width: 100%">
            <el-option v-for="t in WAREHOUSE_TYPE" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="地址" prop="address">
          <el-input v-model="form.address" placeholder="请输入仓库地址" />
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
import { warehouseApi, type Warehouse, type WarehouseSaveReq } from '@/api/warehouse'
import { WAREHOUSE_TYPE, STATUS_COMMON, statusMeta } from '@/constants/status'

const list = ref<Warehouse[]>([])
const total = ref(0)
const loading = ref(false)
const dialogVisible = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()

const query = reactive({ pageNum: 1, pageSize: 10, warehouseCode: '', name: '', status: undefined as number | undefined })
const form = reactive<WarehouseSaveReq>({ warehouseCode: '', name: '', type: 1, address: '', status: 1 })

const rules: FormRules = {
  warehouseCode: [{ required: true, message: '请输入仓库编码', trigger: 'blur' }],
  name: [{ required: true, message: '请输入仓库名称', trigger: 'blur' }]
}

function typeLabel(v: number) {
  return WAREHOUSE_TYPE.find((t) => t.value === v)?.label || v
}
function formatTime(t?: string) {
  return t ? t.replace('T', ' ').slice(0, 19) : '-'
}

async function load() {
  loading.value = true
  try {
    const res = (await warehouseApi.page({ ...query })) as any
    list.value = res.records || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

function reset() {
  Object.assign(query, { pageNum: 1, warehouseCode: '', name: '', status: undefined })
  load()
}

function openCreate() {
  isEdit.value = false
  Object.assign(form, { id: undefined, warehouseCode: '', name: '', type: 1, address: '', status: 1 })
  dialogVisible.value = true
}

function openEdit(row: Warehouse | any) {
  isEdit.value = true
  Object.assign(form, {
    id: row.id, warehouseCode: row.warehouseCode, name: row.name,
    type: row.type, address: row.address, status: row.status
  })
  dialogVisible.value = true
}

async function save() {
  await formRef.value?.validate().catch(() => Promise.reject())
  saving.value = true
  try {
    if (isEdit.value) {
      await warehouseApi.update({ ...form })
      ElMessage.success('更新成功')
    } else {
      await warehouseApi.create({ ...form })
      ElMessage.success('创建成功')
    }
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function remove(id: number) {
  await warehouseApi.del(id)
  ElMessage.success('删除成功')
  load()
}

onMounted(load)
</script>

<style scoped lang="scss">
.pager {
  display: flex;
  justify-content: flex-end;
  padding: 16px 0 0;
}
</style>
