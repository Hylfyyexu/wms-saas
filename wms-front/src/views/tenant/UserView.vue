<template>
  <div class="page">
    <div class="page-header">
      <div>
        <div class="page-title">账号管理</div>
        <div class="page-desc">
          {{ isPlatform ? '维护平台侧账号（无租户归属，仅平台管理员可见）' : '维护本租户下操作员账号 —— 账号自动归属当前租户，隔离由后端强制（D-004）' }}
        </div>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新建{{ createRoleLabel }}</el-button>
    </div>

    <!-- 筛选 -->
    <div class="filter-bar">
      <el-input
        v-model="query.keyword"
        placeholder="用户名 / 昵称"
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
        <el-table-column label="用户名" min-width="140">
          <template #default="{ row }">
            <span style="font-weight: 500; color: var(--ink-900); font-family: var(--font-mono)">{{ row.username }}</span>
            <el-tag v-if="row.id === myId" type="info" size="small" effect="plain" style="margin-left: 6px">我</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="nickname" label="昵称" min-width="130">
          <template #default="{ row }">{{ row.nickname || '-' }}</template>
        </el-table-column>
        <el-table-column label="角色" width="130">
          <template #default="{ row }">
            <el-tag effect="plain" size="small">{{ roleName(row.roleId) }}</el-tag>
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
            <el-button link type="warning" @click="openResetPwd(row)">重置密码</el-button>
            <el-popconfirm v-if="row.id !== myId" title="确定删除该账号？" @confirm="remove(row.id)">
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
    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑账号' : `新建${createRoleLabel}`" width="480px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="用户名" prop="username">
          <el-input v-model="form.username" placeholder="登录用户名，全局唯一" :disabled="isEdit" />
        </el-form-item>
        <el-form-item v-if="!isEdit" label="初始密码" prop="password">
          <el-input v-model="form.password" type="password" show-password placeholder="6 位以上，如 123456" />
        </el-form-item>
        <el-form-item label="昵称" prop="nickname">
          <el-input v-model="form.nickname" placeholder="真实姓名 / 昵称" />
        </el-form-item>
        <el-form-item v-if="isEdit" label="状态" prop="status">
          <el-radio-group v-model="form.status" :disabled="form.id === myId">
            <el-radio :value="1">启用</el-radio>
            <el-radio :value="0">停用</el-radio>
          </el-radio-group>
          <div v-if="form.id === myId" class="form-tip">不能停用当前登录账号</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码对话框 -->
    <el-dialog v-model="pwdVisible" title="重置密码" width="420px" destroy-on-close>
      <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" label-width="90px">
        <el-form-item label="账号">
          <span style="font-family: var(--font-mono)">{{ pwdTarget?.username }}</span>
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input v-model="pwdForm.newPassword" type="password" show-password placeholder="6 位以上" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pwdVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingPwd" @click="savePwd">确认重置</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Search, Refresh } from '@element-plus/icons-vue'
import { sysUserApi, type SysUser, type SysUserSaveReq, type SysRole } from '@/api/sysUser'
import { useUserStore } from '@/stores/user'
import { STATUS_COMMON, statusMeta } from '@/constants/status'

const userStore = useUserStore()
const myId = computed(() => userStore.user?.userId)
const isPlatform = computed(() => userStore.user?.roleCode === 'PLATFORM')

const list = ref<SysUser[]>([])
const total = ref(0)
const loading = ref(false)
const roles = ref<SysRole[]>([])
const dialogVisible = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()

/** 本页可创建的角色（后端强制：平台→平台管理员 / 租户管理员→操作员） */
const createRoleLabel = computed(() => {
  if (isPlatform.value) return '平台管理员'
  const op = roles.value.find((r) => r.roleCode === 'OPERATOR')
  return op ? op.roleName : '操作员'
})

const query = reactive({ pageNum: 1, pageSize: 10, keyword: '', status: undefined as number | undefined })
const form = reactive<SysUserSaveReq>({ username: '', nickname: '', password: '', status: 1 })

const rules: FormRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { pattern: /^[a-zA-Z][a-zA-Z0-9_]{2,31}$/, message: '字母开头，3~32 位字母/数字/下划线', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请设置初始密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' }
  ]
}

/** 角色列展示：id → 角色名（roles 接口返回管辖域内全部角色） */
function roleName(roleId: number) {
  return roles.value.find((r) => r.id === roleId)?.roleName || `#${roleId}`
}
function formatTime(t?: string) {
  return t ? t.replace('T', ' ').slice(0, 19) : '-'
}

async function loadRoles() {
  roles.value = await sysUserApi.roles()
}

async function load() {
  loading.value = true
  try {
    const res = (await sysUserApi.page({ ...query })) as any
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
  Object.assign(form, { id: undefined, username: '', nickname: '', password: '', status: 1 })
  dialogVisible.value = true
}

function openEdit(row: SysUser | any) {
  isEdit.value = true
  Object.assign(form, { id: row.id, username: row.username, nickname: row.nickname, password: undefined, status: row.status })
  dialogVisible.value = true
}

async function save() {
  await formRef.value?.validate().catch(() => Promise.reject())
  saving.value = true
  try {
    if (isEdit.value) {
      await sysUserApi.update({ id: form.id, username: form.username, nickname: form.nickname, status: form.status })
      ElMessage.success('更新成功')
    } else {
      await sysUserApi.create({ ...form })
      ElMessage.success(`创建成功，默认密码已加密存储`)
    }
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function remove(id: number) {
  await sysUserApi.del(id)
  ElMessage.success('删除成功')
  load()
}

// ===== 重置密码 =====
const pwdVisible = ref(false)
const savingPwd = ref(false)
const pwdTarget = ref<SysUser | null>(null)
const pwdFormRef = ref<FormInstance>()
const pwdForm = reactive({ newPassword: '' })
const pwdRules: FormRules = {
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' }
  ]
}

function openResetPwd(row: SysUser | any) {
  pwdTarget.value = row
  pwdForm.newPassword = ''
  pwdVisible.value = true
}

async function savePwd() {
  await pwdFormRef.value?.validate().catch(() => Promise.reject())
  savingPwd.value = true
  try {
    await sysUserApi.resetPassword(pwdTarget.value!.id, pwdForm.newPassword)
    ElMessage.success('密码已重置')
    pwdVisible.value = false
  } finally {
    savingPwd.value = false
  }
}

onMounted(async () => {
  await loadRoles()
  load()
})
</script>

<style scoped lang="scss">
.pager {
  display: flex;
  justify-content: flex-end;
  padding: 16px 0 0;
}
.form-tip {
  font-size: 12px;
  color: var(--ink-300);
  line-height: 1.6;
}
</style>
