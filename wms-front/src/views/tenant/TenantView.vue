<template>
  <div class="page">
    <div class="page-header">
      <div>
        <div class="page-title">租户管理</div>
        <div class="page-desc">平台侧维护租户档案、分配套餐并控制启停 —— 停用后该租户所有账号无法登录</div>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新建租户</el-button>
    </div>

    <!-- 筛选 -->
    <div class="filter-bar">
      <el-input
        v-model="query.keyword"
        placeholder="租户名称 / 联系人"
        clearable
        style="width: 220px"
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
        <el-table-column label="租户名称" min-width="160">
          <template #default="{ row }">
            <span style="font-weight: 500; color: var(--ink-900)">{{ row.tenantName }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="contact" label="联系人" width="120">
          <template #default="{ row }">{{ row.contact || '-' }}</template>
        </el-table-column>
        <el-table-column prop="phone" label="联系电话" width="140">
          <template #default="{ row }">{{ row.phone || '-' }}</template>
        </el-table-column>
        <el-table-column label="套餐" width="120">
          <template #default="{ row }">
            <el-tag :type="pkgTag(row.packageId)" effect="plain" size="small">{{ pkgName(row.packageId) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="有效期至" width="180">
          <template #default="{ row }">
            <span :class="expired(row.expireTime) ? 'exp-text' : ''">{{ formatTime(row.expireTime) }}</span>
            <el-tag v-if="expired(row.expireTime)" type="danger" size="small" effect="dark" style="margin-left: 4px">已到期</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <span class="pill" :class="`pill--${statusMeta(STATUS_COMMON, row.status).type}`">{{ statusMeta(STATUS_COMMON, row.status).label }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-popconfirm v-if="row.status === 1" title="停用后该租户所有账号将无法登录，确认停用？" @confirm="toggleStatus(row, 0)">
              <template #reference>
                <el-button link type="warning">停用</el-button>
              </template>
            </el-popconfirm>
            <el-button v-else link type="success" @click="toggleStatus(row, 1)">启用</el-button>
            <el-popconfirm title="删除后该租户无法登录，历史单据仍保留（逻辑删除），确认删除？" @confirm="remove(row.id)">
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
    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑租户' : '新建租户'" width="560px" destroy-on-close>
      <el-alert
        v-if="!isEdit"
        type="info"
        :closable="false"
        show-icon
        title="创建租户时会同时创建该租户的初始「租户管理员」账号（同一事务），租户可立即登录。"
        style="margin-bottom: 14px"
      />
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="租户名称" prop="tenantName">
          <el-input v-model="form.tenantName" placeholder="如：橙心优选" />
        </el-form-item>
        <el-form-item label="联系人" prop="contact">
          <el-input v-model="form.contact" placeholder="联系人姓名" />
        </el-form-item>
        <el-form-item label="联系电话" prop="phone">
          <el-input v-model="form.phone" placeholder="手机号" />
        </el-form-item>
        <el-form-item label="套餐" prop="packageId">
          <el-select v-model="form.packageId" style="width: 100%">
            <el-option v-for="p in packages" :key="p.id" :label="p.packageName" :value="p.id">
              <span>{{ p.packageName }}</span>
              <span style="float: right; color: var(--ink-300); font-size: 12px">{{ p.code }}</span>
            </el-option>
          </el-select>
          <div class="form-tip">高级版包含盘点、AI 助手等增值功能（D-003 功能码控制）</div>
        </el-form-item>
        <el-form-item label="有效期至" prop="expireTime">
          <el-date-picker
            v-model="form.expireTime"
            type="datetime"
            placeholder="到期后租户将被定时任务自动停用"
            style="width: 100%"
            value-format="YYYY-MM-DDTHH:mm:ss"
          />
        </el-form-item>
        <template v-if="!isEdit">
          <el-divider content-position="left">初始管理员账号</el-divider>
          <el-form-item label="管理员账号" prop="adminUsername">
            <el-input v-model="form.adminUsername" placeholder="用于租户管理员登录，如 orange_admin" />
          </el-form-item>
          <el-form-item label="初始密码" prop="adminPassword">
            <el-input v-model="form.adminPassword" type="password" show-password placeholder="6 位以上，如 123456" />
          </el-form-item>
        </template>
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
import { tenantApi, type Tenant, type TenantSaveReq, type TenantPackage } from '@/api/tenant'
import { STATUS_COMMON, statusMeta } from '@/constants/status'

const list = ref<Tenant[]>([])
const total = ref(0)
const loading = ref(false)
const packages = ref<TenantPackage[]>([])
const dialogVisible = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()

const query = reactive({ pageNum: 1, pageSize: 10, keyword: '', status: undefined as number | undefined })

/** 默认有效期：当前时间 + 1 年（后端也有兜底，这里给用户可见的默认值） */
function defaultExpire() {
  const d = new Date()
  d.setFullYear(d.getFullYear() + 1)
  return d.toISOString().replace('Z', '').slice(0, 19) // 本机时区近似；后端兜底处理
}

const form = reactive<TenantSaveReq>({
  tenantName: '',
  contact: '',
  phone: '',
  packageId: undefined as unknown as number,
  expireTime: defaultExpire(),
  adminUsername: '',
  adminPassword: ''
})

const rules: FormRules = {
  tenantName: [{ required: true, message: '请输入租户名称', trigger: 'blur' }],
  packageId: [{ required: true, message: '请选择套餐', trigger: 'change' }],
  adminUsername: [{ required: true, message: '请输入初始管理员账号', trigger: 'blur' }],
  adminPassword: [
    { required: true, message: '请输入初始密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' }
  ]
}

function pkgName(id?: number) {
  return packages.value.find((p) => p.id === id)?.packageName || `#${id ?? '-'}`
}
function pkgTag(id?: number) {
  const p = packages.value.find((x) => x.id === id)
  return p?.code === 'PREMIUM' ? 'warning' : 'info'
}
function expired(t?: string) {
  if (!t) return false
  return new Date(t.replace('T', ' ')).getTime() < Date.now()
}
function formatTime(t?: string) {
  return t ? t.replace('T', ' ').slice(0, 19) : '-'
}

async function loadPackages() {
  packages.value = await tenantApi.packages()
}

async function load() {
  loading.value = true
  try {
    const res = (await tenantApi.page({ ...query })) as any
    list.value = res.records || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

function reset() {
  Object.assign(query, { pageNum: 1, keyword: '', status: undefined })
  load()
}

function openCreate() {
  isEdit.value = false
  Object.assign(form, {
    id: undefined, tenantName: '', contact: '', phone: '',
    packageId: packages.value[0]?.id,
    expireTime: defaultExpire(), adminUsername: '', adminPassword: ''
  })
  dialogVisible.value = true
}

function openEdit(row: Tenant | any) {
  isEdit.value = true
  Object.assign(form, {
    id: row.id, tenantName: row.tenantName, contact: row.contact,
    phone: row.phone, packageId: row.packageId, expireTime: row.expireTime,
    adminUsername: undefined, adminPassword: undefined
  })
  dialogVisible.value = true
}

async function save() {
  await formRef.value?.validate().catch(() => Promise.reject())
  saving.value = true
  try {
    if (isEdit.value) {
      // 编辑不携带管理员字段
      const { adminUsername, adminPassword, ...payload } = form
      await tenantApi.update({ ...payload, id: form.id })
      ElMessage.success('更新成功')
    } else {
      await tenantApi.create({ ...form })
      ElMessage.success('租户创建成功，已同步生成租户管理员账号')
    }
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function toggleStatus(row: Tenant | any, status: number) {
  await tenantApi.changeStatus(row.id, status)
  ElMessage.success(status === 1 ? '已启用' : '已停用')
  load()
}

async function remove(id: number) {
  await tenantApi.del(id)
  ElMessage.success('删除成功')
  load()
}

onMounted(async () => {
  await loadPackages()
  load()
})
</script>

<style scoped lang="scss">
.pager {
  display: flex;
  justify-content: flex-end;
  padding: 16px 0 0;
}
.exp-text {
  color: var(--danger, #e24b4a);
}
.form-tip {
  font-size: 12px;
  color: var(--ink-300);
  line-height: 1.6;
  margin-top: 2px;
}
</style>
