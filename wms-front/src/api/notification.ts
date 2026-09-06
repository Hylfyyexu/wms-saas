import { get, post } from '@/utils/request'
import type { PageResult } from '@/api/common'

export interface NotificationItem {
  id: number
  type: string
  typeLabel: string
  title: string
  content: string
  refType: string | null
  refId: number | null
  read: boolean
  createTime: string
}

export const notificationApi = {
  /** 我的通知分页 */
  list: (params: { pageNum: number; pageSize: number }) =>
    get<PageResult<NotificationItem>>('/notification', params),
  /** 未读数量 */
  unreadCount: () => get<number>('/notification/unread-count'),
  /** 标记单条已读 */
  read: (id: number) => post<void>(`/notification/${id}/read`),
  /** 全部已读 */
  readAll: () => post<void>('/notification/read-all')
}
