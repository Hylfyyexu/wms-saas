import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '@/stores/user'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'Login',
      component: () => import('@/views/login/LoginView.vue'),
      meta: { title: '登录', public: true }
    },
    {
      path: '/',
      component: () => import('@/layout/MainLayout.vue'),
      redirect: '/dashboard',
      children: [
        {
          path: 'dashboard',
          name: 'Dashboard',
          component: () => import('@/views/dashboard/DashboardView.vue'),
          meta: { title: '工作台', icon: 'DataBoard' }
        },
        {
          path: 'warehouse',
          name: 'Warehouse',
          component: () => import('@/views/warehouse/WarehouseView.vue'),
          meta: { title: '仓库管理', icon: 'OfficeBuilding' }
        },
        {
          path: 'location',
          name: 'Location',
          component: () => import('@/views/warehouse/LocationView.vue'),
          meta: { title: '库位管理', icon: 'Grid' }
        },
        {
          path: 'goods',
          name: 'Goods',
          component: () => import('@/views/warehouse/GoodsView.vue'),
          meta: { title: '商品 SKU', icon: 'Goods' }
        },
        {
          path: 'inventory',
          name: 'Inventory',
          component: () => import('@/views/inventory/InventoryView.vue'),
          meta: { title: '库存查询', icon: 'Box' }
        },
        {
          path: 'stock-in',
          name: 'StockIn',
          component: () => import('@/views/stock/StockInView.vue'),
          meta: { title: '入库单', icon: 'Download' }
        },
        {
          path: 'stock-out',
          name: 'StockOut',
          component: () => import('@/views/stock/StockOutView.vue'),
          meta: { title: '出库单', icon: 'Upload' }
        },
        {
          path: 'stocktaking',
          name: 'Stocktaking',
          component: () => import('@/views/stock/StocktakingView.vue'),
          meta: { title: '库存盘点', icon: 'DocumentChecked' }
        },
        {
          path: 'order',
          name: 'Order',
          component: () => import('@/views/order/OrderView.vue'),
          meta: { title: '电商订单', icon: 'ShoppingCart' }
        },
        {
          path: 'picking',
          name: 'Picking',
          component: () => import('@/views/order/PickingView.vue'),
          meta: { title: '拣货单', icon: 'Suitcase' }
        },
        {
          path: 'wave-picking',
          name: 'WavePicking',
          component: () => import('@/views/order/WavePickingView.vue'),
          meta: { title: '波次拣货', icon: 'Share' }
        },
        {
          path: 'statistics',
          name: 'Statistics',
          component: () => import('@/views/analysis/StatisticsView.vue'),
          meta: { title: 'BI 数据分析', icon: 'DataAnalysis' }
        },
        {
          path: 'agent',
          name: 'Agent',
          component: () => import('@/views/agent/AgentView.vue'),
          meta: { title: 'AI 智能助手', icon: 'ChatDotRound', agent: true }
        },
        {
          path: 'tenant',
          name: 'Tenant',
          component: () => import('@/views/tenant/TenantView.vue'),
          meta: { title: '租户管理', icon: 'User', platform: true }
        },
        {
          path: 'user',
          name: 'User',
          component: () => import('@/views/tenant/UserView.vue'),
          meta: { title: '账号管理', icon: 'Avatar', platform: true }
        }
      ]
    },
    { path: '/:pathMatch(.*)*', redirect: '/dashboard' }
  ]
})

router.beforeEach((to) => {
  const user = useUserStore()
  user.restore()
  // 未登录跳登录页
  if (!to.meta.public && !user.token) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  // 已登录访问登录页跳首页
  if (to.path === '/login' && user.token) {
    return '/dashboard'
  }
  return true
})

export default router
