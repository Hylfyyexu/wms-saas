<template>
  <div class="layout">
    <!-- 左侧边栏 -->
    <aside class="sidebar" :class="{ collapsed: collapsed }">
      <div class="logo">
        <div class="logo-mark">W</div>
        <div v-if="!collapsed" class="logo-text">
          <div class="logo-title">智仓云</div>
          <div class="logo-sub">SaaS · 电商仓储</div>
        </div>
      </div>

      <nav class="menu">
        <div
          v-for="item in menuItems"
          :key="item.path"
          class="menu-item"
          :class="{ active: isActive(item.path), 'menu-item--hidden': !visibleMenu.includes(item.path) }"
          @click="go(item.path)"
        >
          <el-icon class="menu-icon"><component :is="item.icon" /></el-icon>
          <span v-if="!collapsed" class="menu-label">{{ item.title }}</span>
          <span v-if="item.badge" class="menu-badge">{{ item.badge }}</span>
        </div>
      </nav>

      <div class="sidebar-foot">
        <div class="collapse-btn" @click="collapsed = !collapsed">
          <el-icon><component :is="collapsed ? 'Expand' : 'Fold'" /></el-icon>
        </div>
      </div>
    </aside>

    <!-- 右侧主区 -->
    <div class="main">
      <!-- 顶栏 -->
      <header class="topbar">
        <div class="topbar-left">
          <el-icon class="hamburger" @click="collapsed = !collapsed"><Menu /></el-icon>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item :to="{ path: '/dashboard' }">首页</el-breadcrumb-item>
            <el-breadcrumb-item v-if="currentTitle">{{ currentTitle }}</el-breadcrumb-item>
          </el-breadcrumb>
        </div>
        <div class="topbar-right">
          <el-tooltip content="搜索 (⌘K / Ctrl+K)" placement="bottom">
            <div class="search-box" @click="searchVisible = true">
              <el-icon><Search /></el-icon>
              <span>搜索功能</span>
              <kbd>⌘K</kbd>
            </div>
          </el-tooltip>
          <!-- 通知中心：真实未读红点 + 下拉面板 -->
          <NotificationCenter />
          <el-dropdown @command="onUserCmd">
            <div class="user-chip">
              <div class="avatar">{{ avatarChar }}</div>
              <div class="user-info" v-if="!collapsed">
                <div class="user-name">{{ userStore.user?.nickname || userStore.user?.username }}</div>
                <div class="user-role">{{ roleLabel }}</div>
              </div>
              <el-icon class="arrow"><ArrowDown /></el-icon>
            </div>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <!-- 内容区 -->
      <main class="content">
        <router-view v-slot="{ Component }">
          <transition name="fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </main>
    </div>

    <!-- 全局搜索命令面板（⌘K / Ctrl+K 唤起） -->
    <SearchPalette v-if="searchVisible" @close="searchVisible = false" />
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore, ROLE_LABEL } from '@/stores/user'
import { useNotificationStore } from '@/stores/notification'
import NotificationCenter from '@/components/NotificationCenter.vue'
import SearchPalette from '@/components/SearchPalette.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const notificationStore = useNotificationStore()
const collapsed = ref(false)
// 全局搜索面板可见性
const searchVisible = ref(false)

interface MenuItem {
  path: string
  title: string
  icon: string
  badge?: string
}

const allMenu: MenuItem[] = [
  { path: '/dashboard', title: '工作台', icon: 'DataBoard' },
  { path: '/warehouse', title: '仓库管理', icon: 'OfficeBuilding' },
  { path: '/location', title: '库位管理', icon: 'Grid' },
  { path: '/goods', title: '商品 SKU', icon: 'Goods' },
  { path: '/inventory', title: '库存查询', icon: 'Box' },
  { path: '/stock-in', title: '入库单', icon: 'Download' },
  { path: '/stock-out', title: '出库单', icon: 'Upload' },
  { path: '/stocktaking', title: '库存盘点', icon: 'DocumentChecked' },
  { path: '/order', title: '电商订单', icon: 'ShoppingCart' },
  { path: '/picking', title: '拣货单', icon: 'Suitcase' },
  { path: '/wave-picking', title: '波次拣货', icon: 'Share' },
  { path: '/statistics', title: 'BI 数据分析', icon: 'DataAnalysis' },
  { path: '/agent', title: 'AI 智能助手', icon: 'ChatDotRound' },
  { path: '/tenant', title: '租户管理', icon: 'User' },
  { path: '/user', title: '账号管理', icon: 'Avatar' }
]

// 按角色过滤可见菜单（前端仅做体验优化，真正的权限拦截在后端 @RequireRole）
const visibleMenu = computed(() => {
  const role = userStore.user?.roleCode
  const paths = allMenu.map((m) => m.path)
  if (role === 'PLATFORM') {
    // 平台管理员：租户管理 + 账号管理（平台域）；不进具体租户业务（含 AI 助手）
    return paths.filter((p) => p !== '/agent')
  }
  if (role === 'TENANT_ADMIN') {
    // 租户管理员：账号管理（本租户），不看租户管理
    return paths.filter((p) => p !== '/tenant')
  }
  // OPERATOR：仅业务操作，不看任何管理入口
  return paths.filter((p) => p !== '/tenant' && p !== '/user')
})

const menuItems = allMenu
const isActive = (p: string) => route.path === p
const currentTitle = computed(() => {
  const m = allMenu.find((x) => x.path === route.path)
  return m?.title || ''
})
const avatarChar = computed(() => {
  const n = userStore.user?.nickname || userStore.user?.username || 'U'
  return n.charAt(0).toUpperCase()
})
const roleLabel = computed(() =>
  userStore.user ? ROLE_LABEL[userStore.user.roleCode] || userStore.user.roleCode : ''
)

function go(path: string) {
  router.push(path)
}
function onUserCmd(cmd: string) {
  if (cmd === 'logout') {
    userStore.logout()
    router.push('/login')
  }
}

// 全局快捷键：⌘K（mac）/ Ctrl+K（win）唤起搜索面板
function onKeydown(e: KeyboardEvent) {
  if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    searchVisible.value = true
  }
}
let pollTimer: number | undefined
onMounted(() => {
  // 进入系统即拉一次未读红点，并每 30s 轮询保持「实时」
  notificationStore.fetchUnread()
  window.addEventListener('keydown', onKeydown)
  pollTimer = window.setInterval(() => notificationStore.fetchUnread(), 30000)
})
onUnmounted(() => {
  window.removeEventListener('keydown', onKeydown)
  if (pollTimer) clearInterval(pollTimer)
})
</script>

<style scoped lang="scss">
.layout {
  display: flex;
  height: 100vh;
  overflow: hidden;
}

/* ===== 侧边栏 ===== */
.sidebar {
  width: var(--sidebar-width);
  background: #0d1b2e; /* 深海军蓝侧边栏，品牌色系 */
  color: #aebad1;
  display: flex;
  flex-direction: column;
  transition: width 0.22s ease;
  flex-shrink: 0;
  &.collapsed {
    width: 68px;
  }
}
.logo {
  height: var(--topbar-height);
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 0 18px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
}
.logo-mark {
  width: 34px;
  height: 34px;
  border-radius: 9px;
  background: linear-gradient(135deg, #378add, #185fa5);
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-weight: 700;
  font-size: 17px;
  flex-shrink: 0;
}
.logo-text { line-height: 1.2; white-space: nowrap; overflow: hidden; }
.logo-title { color: #fff; font-size: 16px; font-weight: 600; letter-spacing: 0.5px; }
.logo-sub { color: #7f8fb0; font-size: 11px; margin-top: 2px; }

.menu {
  flex: 1;
  overflow-y: auto;
  padding: 12px 10px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.menu-item {
  display: flex;
  align-items: center;
  gap: 12px;
  height: 42px;
  padding: 0 12px;
  border-radius: 8px;
  cursor: pointer;
  color: #aebad1;
  font-size: 14px;
  transition: all 0.15s;
  white-space: nowrap;
  &:hover {
    background: rgba(255, 255, 255, 0.06);
    color: #fff;
  }
  &.active {
    background: linear-gradient(135deg, #185fa5, #12508e);
    color: #fff;
    font-weight: 500;
  }
  &--hidden { display: none; }
}
.menu-icon { font-size: 18px; flex-shrink: 0; }
.menu-label { flex: 1; overflow: hidden; text-overflow: ellipsis; }
.menu-badge {
  background: #e24b4a;
  color: #fff;
  font-size: 11px;
  border-radius: 999px;
  padding: 1px 7px;
  font-weight: 600;
}
.sidebar-foot {
  padding: 10px;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
}
.collapse-btn {
  height: 36px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 8px;
  cursor: pointer;
  color: #7f8fb0;
  &:hover { background: rgba(255, 255, 255, 0.06); color: #fff; }
}

/* ===== 主区 ===== */
.main {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
}
.topbar {
  height: var(--topbar-height);
  background: var(--bg-card);
  border-bottom: 1px solid var(--line);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 24px;
  flex-shrink: 0;
}
.topbar-left {
  display: flex;
  align-items: center;
  gap: 16px;
}
.hamburger {
  font-size: 20px;
  cursor: pointer;
  color: var(--ink-400);
  &:hover { color: var(--brand-600); }
}
.topbar-right {
  display: flex;
  align-items: center;
  gap: 18px;
}
.search-box {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 34px;
  padding: 0 12px;
  border: 1px solid var(--line);
  border-radius: 8px;
  color: var(--ink-300);
  font-size: 13px;
  cursor: pointer;
  transition: all 0.15s;
  &:hover { border-color: var(--brand-200); }
  kbd {
    background: var(--bg);
    border: 1px solid var(--line);
    border-radius: 4px;
    padding: 1px 6px;
    font-size: 11px;
    color: var(--ink-300);
  }
}
.icon-btn {
  font-size: 19px;
  color: var(--ink-400);
  cursor: pointer;
  &:hover { color: var(--brand-600); }
}
.user-chip {
  display: flex;
  align-items: center;
  gap: 10px;
  cursor: pointer;
  padding: 4px 8px;
  border-radius: 8px;
  &:hover { background: var(--bg); }
}
.avatar {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: linear-gradient(135deg, #378add, #185fa5);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
  font-size: 14px;
}
.user-info { line-height: 1.15; text-align: left; }
.user-name { font-size: 13px; color: var(--ink-900); font-weight: 500; }
.user-role { font-size: 11px; color: var(--ink-300); }
.arrow { font-size: 13px; color: var(--ink-300); }

.content {
  flex: 1;
  overflow-y: auto;
  background: var(--bg);
}
</style>
