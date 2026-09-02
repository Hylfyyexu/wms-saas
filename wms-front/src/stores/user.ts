import { defineStore } from 'pinia'
import { get, post } from '@/utils/request'

export interface LoginParams {
  username: string
  password: string
}

export interface UserInfo {
  token: string
  userId: number
  username: string
  nickname: string
  tenantId: number | null
  roleId: number
  roleCode: 'PLATFORM' | 'TENANT_ADMIN' | 'OPERATOR'
}

/** 页面访问辅助：租户维度 */
export const ROLE_LABEL: Record<string, string> = {
  PLATFORM: '平台管理员',
  TENANT_ADMIN: '租户管理员',
  OPERATOR: '仓库操作员'
}

export const useUserStore = defineStore('user', {
  state: () => ({
    token: localStorage.getItem('wms_token') || '',
    user: null as UserInfo | null
  }),
  getters: {
    isLogin: (s) => !!s.token,
    isPlatform: (s) => s.user?.roleCode === 'PLATFORM',
    isTenantAdmin: (s) => s.user?.roleCode === 'TENANT_ADMIN',
    isOperator: (s) => s.user?.roleCode === 'OPERATOR',
    tenantId: (s) => s.user?.tenantId
  },
  actions: {
    async login(params: LoginParams) {
      const data = await post<UserInfo>('/auth/login', params)
      this.token = data.token
      this.user = data
      localStorage.setItem('wms_token', data.token)
      localStorage.setItem('wms_user', JSON.stringify(data))
      return data
    },
    restore() {
      const cached = localStorage.getItem('wms_user')
      if (cached) {
        try {
          this.user = JSON.parse(cached)
        } catch {
          this.logout()
        }
      }
    },
    logout() {
      this.token = ''
      this.user = null
      localStorage.removeItem('wms_token')
      localStorage.removeItem('wms_user')
    }
  }
})
