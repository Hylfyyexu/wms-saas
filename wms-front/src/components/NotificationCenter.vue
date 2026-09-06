<template>
  <div class="notif-wrap">
    <el-badge :value="store.unread" :hidden="store.unread === 0" :max="99">
      <el-icon class="icon-btn" @click="toggle"><Bell /></el-icon>
    </el-badge>

    <div v-if="store.open" class="notif-backdrop" @click="store.close()"></div>

    <div v-if="store.open" class="notif-panel">
      <div class="notif-head">
        <span class="notif-title">通知中心</span>
        <span v-if="store.unread > 0" class="notif-unread">{{ store.unread }} 条未读</span>
        <el-button v-if="store.unread > 0" link type="primary" class="notif-readall" @click="store.markAll()">
          全部已读
        </el-button>
      </div>

      <div class="notif-list">
        <div v-if="store.list.length === 0" class="notif-empty">暂无通知</div>
        <div
          v-for="item in store.list"
          :key="item.id"
          class="notif-item"
          :class="{ unread: !item.read }"
          @click="onItemClick(item)"
        >
          <div class="notif-item-head">
            <span class="notif-tag" :class="'tag-' + item.type">{{ item.typeLabel }}</span>
            <span class="notif-item-title">{{ item.title }}</span>
          </div>
          <div class="notif-item-content">{{ item.content }}</div>
          <div class="notif-item-time">{{ formatTime(item.createTime) }}</div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useNotificationStore } from '@/stores/notification'
import type { NotificationItem } from '@/api/notification'

const store = useNotificationStore()
const router = useRouter()

// 关联业务类型 -> 前端路由，点击通知可直达对应模块
const refRouteMap: Record<string, string> = {
  WAREHOUSE: '/warehouse',
  GOODS: '/goods',
  INVENTORY: '/inventory',
  ORDER: '/order',
  LOCATION: '/location'
}

const hasUnread = computed(() => store.unread > 0)

function toggle() {
  if (store.open) store.close()
  else store.openPanel()
}

function onItemClick(item: NotificationItem) {
  if (!item.read) store.markRead(item.id)
  const route = item.refType ? refRouteMap[item.refType] : undefined
  if (route) router.push(route)
  store.close()
}

function formatTime(t?: string) {
  if (!t) return ''
  const d = new Date(t)
  if (isNaN(d.getTime())) return t
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}
</script>

<style scoped lang="scss">
.notif-wrap { position: relative; display: flex; align-items: center; }
.icon-btn {
  font-size: 19px;
  color: var(--ink-400);
  cursor: pointer;
  &:hover { color: var(--brand-600); }
}
.notif-backdrop {
  position: fixed;
  inset: 0;
  z-index: 1500;
}
.notif-panel {
  position: absolute;
  top: calc(100% + 14px);
  right: 0;
  width: 360px;
  max-width: 92vw;
  background: var(--bg-card);
  border: 1px solid var(--line);
  border-radius: 12px;
  box-shadow: 0 16px 48px rgba(0, 0, 0, 0.18);
  z-index: 1501;
  overflow: hidden;
}
.notif-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 12px 14px;
  border-bottom: 1px solid var(--line);
}
.notif-title { font-size: 15px; font-weight: 600; color: var(--ink-900); }
.notif-unread { font-size: 12px; color: #e24b4a; }
.notif-readall { margin-left: auto; padding: 0; }
.notif-list { max-height: 380px; overflow-y: auto; padding: 6px; }
.notif-empty { padding: 30px; text-align: center; color: var(--ink-300); font-size: 14px; }
.notif-item {
  padding: 10px 12px;
  border-radius: 8px;
  cursor: pointer;
  &:hover { background: var(--bg); }
  &.unread { background: rgba(226, 75, 74, 0.06); }
}
.notif-item-head { display: flex; align-items: center; gap: 8px; margin-bottom: 4px; }
.notif-tag {
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--bg);
  color: var(--ink-300);
  flex-shrink: 0;
}
.notif-tag.tag-LOW_STOCK { background: #fde9e8; color: #e24b4a; }
.notif-tag.tag-STOCK_IN { background: #e6f4ea; color: #2e7d4f; }
.notif-tag.tag-STOCK_OUT { background: #e7f0fd; color: #185fa5; }
.notif-tag.tag-PICKING { background: #fbf3e0; color: #b8860b; }
.notif-item-title { font-size: 14px; color: var(--ink-900); font-weight: 500; }
.notif-item-content { font-size: 12px; color: var(--ink-300); line-height: 1.5; }
.notif-item-time { font-size: 11px; color: var(--ink-300); margin-top: 4px; }
</style>
