<template>
  <div class="page">
    <div class="page-header">
      <div>
        <div class="page-title">商品 SKU</div>
        <div class="page-desc">维护商品档案与安全库存，出入库明细均基于商品 SKU</div>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新建商品</el-button>
    </div>

    <!-- 筛选 -->
    <div class="filter-bar">
      <el-input
        v-model="query.skuCode"
        placeholder="SKU 编码"
        clearable
        style="width: 180px"
        @keyup.enter="load"
        @clear="load"
      />
      <el-input
        v-model="query.name"
        placeholder="商品名称"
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
        <el-table-column prop="skuCode" label="SKU" width="150">
          <template #default="{ row }">
            <span style="font-weight: 500; color: var(--ink-900); font-family: var(--font-mono)">{{ row.skuCode }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="name" label="商品名称" min-width="180">
          <template #default="{ row }">{{ row.name }}</template>
        </el-table-column>
        <el-table-column prop="barcode" label="条码" width="140">
          <template #default="{ row }">
            <span style="font-family: var(--font-mono); color: var(--ink-500)">{{ row.barcode || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="spec" label="规格" width="120">
          <template #default="{ row }">{{ row.spec || '-' }}</template>
        </el-table-column>
        <el-table-column prop="unit" label="单位" width="80">
          <template #default="{ row }">{{ row.unit || '-' }}</template>
        </el-table-column>
        <el-table-column prop="safetyStock" label="安全库存" width="110" align="right">
          <template #default="{ row }">
            <span style="font-weight: 600">{{ row.safetyStock ?? '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <span class="pill" :class="row.status === 1 ? 'pill--success' : 'pill--muted'">
              {{ row.status === 1 ? '启用' : '停用' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-popconfirm title="确定删除该商品？" @confirm="remove(row.id)">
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
    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑商品' : '新建商品'" width="540px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="SKU 编码" prop="skuCode">
          <el-input v-model="form.skuCode" placeholder="如 SKU-10001" :disabled="isEdit" />
        </el-form-item>
        <el-form-item label="商品名称" prop="name">
          <el-input v-model="form.name" placeholder="请输入商品名称" />
        </el-form-item>
        <el-form-item label="条码">
          <el-input v-model="form.barcode" placeholder="EAN/UPC 条码" />
        </el-form-item>
        <el-form-item label="规格">
          <el-input v-model="form.spec" placeholder="如 500ml×24" />
        </el-form-item>
        <el-form-item label="单位">
          <el-input v-model="form.unit" placeholder="如 箱 / 瓶" style="width: 140px" />
        </el-form-item>
        <el-form-item label="安全库存">
          <el-input-number v-model="form.safetyStock" :min="0" style="width: 140px" />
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
import { goodsApi, type Goods, type GoodsSaveReq } from '@/api/goods'
import { STATUS_COMMON } from '@/constants/status'

const list = ref<Goods[]>([])
const total = ref(0)
const loading = ref(false)
const dialogVisible = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()

const query = reactive({ pageNum: 1, pageSize: 10, skuCode: '', name: '', status: undefined as number | undefined })
const form = reactive<GoodsSaveReq>({ skuCode: '', name: '', barcode: '', spec: '', unit: '', safetyStock: 0, status: 1 })

const rules: FormRules = {
  skuCode: [{ required: true, message: '请输入 SKU 编码', trigger: 'blur' }],
  name: [{ required: true, message: '请输入商品名称', trigger: 'blur' }]
}

function formatTime(t?: string) {
  return t ? t.replace('T', ' ').slice(0, 19) : '-'
}

async function load() {
  loading.value = true
  try {
    const res = (await goodsApi.page({ ...query })) as any
    list.value = res.records || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

function reset() {
  Object.assign(query, { pageNum: 1, skuCode: '', name: '', status: undefined })
  load()
}

function openCreate() {
  isEdit.value = false
  Object.assign(form, { id: undefined, skuCode: '', name: '', barcode: '', spec: '', unit: '', safetyStock: 0, status: 1 })
  dialogVisible.value = true
}

function openEdit(row: Goods | any) {
  isEdit.value = true
  Object.assign(form, {
    id: row.id, skuCode: row.skuCode, name: row.name, barcode: row.barcode,
    spec: row.spec, unit: row.unit, safetyStock: row.safetyStock, status: row.status
  })
  dialogVisible.value = true
}

async function save() {
  await formRef.value?.validate().catch(() => Promise.reject())
  saving.value = true
  try {
    if (isEdit.value) {
      await goodsApi.update({ ...form })
      ElMessage.success('更新成功')
    } else {
      await goodsApi.create({ ...form })
      ElMessage.success('创建成功')
    }
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function remove(id: number) {
  await goodsApi.del(id)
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
