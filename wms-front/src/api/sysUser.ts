import { get, post, put, del } from '@/utils/request'

export interface SysUser {
  id: number
  username: string
  nickname?: string
  roleId: number
  /** 平台管理员为 null；租户账号为所属租户 id */
  tenantId?: number | null
  status: number
  createTime?: string
}

export interface SysRole {
  id: number
  roleCode: 'PLATFORM' | 'TENANT_ADMIN' | 'OPERATOR'
  roleName: string
  description?: string
}

export interface SysUserSaveReq {
  id?: number
  username: string
  nickname?: string
  /** 仅创建时必填 */
  password?: string
  status?: number
}

export const sysUserApi = {
  page: (params: Record<string, unknown>) => get('/sys-user/page', params),
  roles: () => get<SysRole[]>('/sys-user/roles'),
  create: (data: SysUserSaveReq) => post('/sys-user', data),
  update: (data: SysUserSaveReq) => put('/sys-user', data),
  resetPassword: (id: number, newPassword: string) => put(`/sys-user/${id}/password`, { newPassword }),
  del: (id: number) => del(`/sys-user/${id}`)
}
