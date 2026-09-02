import { get, post, put, del } from '@/utils/request'

export interface Tenant {
  id: number
  tenantName: string
  contact?: string
  phone?: string
  packageId?: number
  expireTime?: string
  status: number
  createTime?: string
}

export interface TenantPackage {
  id: number
  packageName: string
  code: string
  permissionJson?: string
  status: number
}

export interface TenantSaveReq {
  id?: number
  tenantName: string
  contact?: string
  phone?: string
  packageId: number
  expireTime?: string
  /** 仅创建时生效：初始租户管理员用户名 */
  adminUsername?: string
  /** 仅创建时生效：初始租户管理员密码 */
  adminPassword?: string
}

export const tenantApi = {
  page: (params: Record<string, unknown>) => get('/tenant/page', params),
  get: (id: number) => get(`/tenant/${id}`),
  create: (data: TenantSaveReq) => post('/tenant', data),
  update: (data: TenantSaveReq) => put('/tenant', data),
  changeStatus: (id: number, status: number) => put(`/tenant/${id}/status`, { status }),
  del: (id: number) => del(`/tenant/${id}`),
  /** 启用中的套餐下拉 */
  packages: () => get<TenantPackage[]>('/tenant/packages')
}
