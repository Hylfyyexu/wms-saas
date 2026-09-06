import { defineStore } from 'pinia'
import { notificationApi, NotificationItem } from '@/api/notification'

/**
 * 通知中心 store
 *
 * <p>负责：未读数、通知列表、标记已读 / 全部已读。
 * 未读数以服务端为准（unread-count 接口），避免分页截断导致计数不准。
 * 列表/未读数由 MainLayout 在挂载时拉取，并以 30s 轮询保持「实时」。
 */
export const useNotificationStore = defineStore('notification', {
  state: () => ({
    list: [] as NotificationItem[],
    unread: 0,
    open: false
  }),
  actions: {
    /** 拉未读数（失败不抛，避免影响页面） */
    async fetchUnread() {
      try {
        this.unread = await notificationApi.unreadCount()
      } catch {
        /* 忽略 */
      }
    },
    /** 拉列表 + 同步未读数 */
    async fetchList() {
      const data = await notificationApi.list({ pageNum: 1, pageSize: 20 })
      this.list = data.records
      await this.fetchUnread()
    },
    /** 打开面板并加载列表 */
    async openPanel() {
      this.open = true
      await this.fetchList()
    },
    close() {
      this.open = false
    },
    /** 标记单条已读并本地更新红点 */
    async markRead(id: number) {
      await notificationApi.read(id)
      const item = this.list.find((r) => r.id === id)
      if (item) item.read = true
      if (this.unread > 0) this.unread -= 1
    },
    /** 全部已读 */
    async markAll() {
      await notificationApi.readAll()
      this.list.forEach((r) => (r.read = true))
      this.unread = 0
    }
  }
})
