<template>
  <div class="login-page">
    <!-- 左侧品牌区 -->
    <div class="brand-panel">
      <div class="brand-inner">
        <div class="brand-logo">
          <div class="logo-mark">W</div>
          <span>智仓云</span>
        </div>
        <h1 class="brand-title">电商仓储管理<br />一体化平台</h1>
        <p class="brand-desc">
          多租户 SaaS 架构 · 出入库全流程 · AI 智能仓储助手
        </p>
        <div class="brand-points">
          <div class="point" v-for="p in points" :key="p.t">
            <el-icon :size="16"><component :is="p.i" /></el-icon>
            <span>{{ p.t }}</span>
          </div>
        </div>
      </div>
      <div class="brand-foot">智仓云 WMS · SaaS 电商仓储管理平台</div>
    </div>

    <!-- 右侧登录表单 -->
    <div class="form-panel">
      <div class="form-box">
        <h2 class="form-title">欢迎回来</h2>
        <p class="form-sub">登录你的仓储管理工作台</p>

        <el-form ref="formRef" :model="form" :rules="rules" size="large" @submit.prevent>
          <el-form-item prop="username">
            <el-input
              v-model="form.username"
              placeholder="请输入用户名"
              :prefix-icon="User"
              clearable
            />
          </el-form-item>
          <el-form-item prop="password">
            <el-input
              v-model="form.password"
              type="password"
              placeholder="请输入密码"
              :prefix-icon="Lock"
              show-password
              @keyup.enter="onLogin"
            />
          </el-form-item>
          <el-button
            class="login-btn"
            type="primary"
            size="large"
            :loading="loading"
            @click="onLogin"
          >
            {{ loading ? '登录中...' : '登 录' }}
          </el-button>
        </el-form>

        <el-divider><span class="divider-text">演示账号</span></el-divider>
        <div class="demo-accounts">
          <div class="demo-chip" v-for="a in demoAccounts" :key="a.u" @click="fill(a.u)">
            <span class="demo-role">{{ a.role }}</span>
            <span class="demo-user">{{ a.u }}</span>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { User, Lock, Key, Box, ChatDotRound } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const formRef = ref<FormInstance>()
const loading = ref(false)
const form = reactive({ username: '', password: '' })

const rules: FormRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

const points = [
  { t: '多租户数据隔离', i: 'Key' },
  { t: '出入库 + 盘点全流程', i: 'Box' },
  { t: 'AI 智能仓储助手', i: 'ChatDotRound' }
]

const demoAccounts = [
  { role: '平台', u: 'admin' },
  { role: '基础版', u: 'fruit_admin' },
  { role: '高级版', u: 'digital_admin' },
  { role: '操作员', u: 'fruit_op1' }
]

function fill(u: string) {
  form.username = u
  form.password = '123456'
}

async function onLogin() {
  await formRef.value?.validate().catch(() => Promise.reject())
  loading.value = true
  try {
    await userStore.login(form)
    ElMessage.success('登录成功')
    const redirect = (route.query.redirect as string) || '/dashboard'
    router.push(redirect)
  } catch (e: unknown) {
    const msg = (e as { message?: string })?.message || '登录失败'
    ElMessage.error(msg)
  } finally {
    loading.value = false
  }
}
</script>

<style scoped lang="scss">
.login-page {
  display: flex;
  height: 100vh;
  min-height: 560px;
}

/* 左侧品牌 */
.brand-panel {
  flex: 1.2;
  background: linear-gradient(150deg, #0d1b2e 0%, #14324f 55%, #185fa5 130%);
  color: #fff;
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 48px;
  overflow: hidden;
  &::after {
    content: '';
    position: absolute;
    right: -120px;
    top: -80px;
    width: 380px;
    height: 380px;
    border-radius: 50%;
    background: radial-gradient(circle, rgba(55, 138, 221, 0.35), transparent 70%);
  }
}
.brand-inner {
  position: relative;
  z-index: 1;
  max-width: 420px;
}
.brand-logo {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 22px;
  font-weight: 600;
  letter-spacing: 1px;
}
.logo-mark {
  width: 40px;
  height: 40px;
  border-radius: 10px;
  background: #fff;
  color: #185fa5;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 21px;
  font-weight: 700;
}
.brand-title {
  margin-top: 48px;
  font-size: 34px;
  font-weight: 600;
  line-height: 1.35;
  letter-spacing: 0.5px;
}
.brand-desc {
  margin-top: 18px;
  font-size: 15px;
  color: rgba(255, 255, 255, 0.72);
  line-height: 1.7;
}
.brand-points {
  margin-top: 36px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.point {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 14px;
  color: rgba(255, 255, 255, 0.88);
}
.brand-foot {
  position: absolute;
  bottom: 28px;
  left: 48px;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.4);
}

/* 右侧表单 */
.form-panel {
  flex: 1;
  background: var(--bg-card);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px;
}
.form-box {
  width: 100%;
  max-width: 360px;
}
.form-title {
  font-size: 26px;
  font-weight: 600;
  color: var(--ink-900);
}
.form-sub {
  margin: 10px 0 32px;
  color: var(--ink-400);
  font-size: 14px;
}
.login-btn {
  width: 100%;
  margin-top: 8px;
  height: 46px;
  font-size: 15px;
  letter-spacing: 4px;
  border-radius: 8px;
}
.divider-text {
  font-size: 12px;
  color: var(--ink-300);
}
.demo-accounts {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.demo-chip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 12px;
  border: 1px solid var(--line);
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.15s;
  &:hover {
    border-color: var(--brand-400);
    background: var(--brand-50);
  }
}
.demo-role {
  font-size: 11px;
  color: var(--brand-600);
  background: var(--brand-50);
  padding: 1px 7px;
  border-radius: 999px;
}
.demo-user {
  font-size: 13px;
  color: var(--ink-500);
  font-weight: 500;
}
</style>
