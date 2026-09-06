<template>
  <div class="sp-overlay" @click.self="$emit('close')">
    <div class="sp-panel">
      <div class="sp-input-row">
        <el-icon class="sp-search-icon"><Search /></el-icon>
        <input
          ref="inputRef"
          v-model="keyword"
          class="sp-input"
          placeholder="搜索仓库、商品、订单、库位…"
          @keydown.down.prevent="move(1)"
          @keydown.up.prevent="move(-1)"
          @keydown.enter.prevent="chooseActive"
          @keydown.esc.prevent="$emit('close')"
        />
        <kbd class="sp-esc">ESC</kbd>
      </div>

      <div v-if="loading" class="sp-hint">搜索中…</div>
      <div v-else-if="flatItems.length === 0" class="sp-hint">
        {{ keyword.trim() ? '没有匹配结果' : '输入关键字开始搜索，或按 ↑ ↓ 切换、回车跳转' }}
      </div>

      <div v-else class="sp-results">
        <div v-for="g in groups" :key="g.category" class="sp-group">
          <div class="sp-group-label">{{ g.label }}</div>
          <div
            v-for="(item, idx) in g.items"
            :key="g.category + '-' + item.id"
            class="sp-item"
            :class="{ active: globalIndex(g.category, idx) === activeIndex }"
            @mouseenter="activeIndex = globalIndex(g.category, idx)"
            @click="choose(g.route, item)"
          >
            <span class="sp-item-title">{{ item.title }}</span>
            <span class="sp-item-sub">{{ item.subtitle }}</span>
            <el-icon class="sp-enter"><Right /></el-icon>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch, nextTick, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { searchApi, SearchGroup, SearchItem } from '@/api/search'

const emit = defineEmits<{ (e: 'close'): void }>()
const router = useRouter()

const keyword = ref('')
const groups = ref<SearchGroup[]>([])
const loading = ref(false)
const activeIndex = ref(0)
const inputRef = ref<HTMLInputElement | null>(null)

const flatItems = computed(() =>
  groups.value.flatMap((g) => g.items.map((it) => ({ ...it, route: g.route })))
)

function globalIndex(category: string, idx: number): number {
  let i = 0
  for (const g of groups.value) {
    if (g.category === category) return i + idx
    i += g.items.length
  }
  return -1
}

// 输入防抖后调用后端搜索
let timer: ReturnType<typeof setTimeout> | null = null
watch(keyword, (val) => {
  if (timer) clearTimeout(timer)
  loading.value = true
  const kw = val.trim()
  timer = setTimeout(async () => {
    try {
      groups.value = kw ? await searchApi.quick(kw) : []
      activeIndex.value = 0
    } catch {
      groups.value = []
    } finally {
      loading.value = false
    }
  }, 200)
})

function move(delta: number) {
  const len = flatItems.value.length
  if (len === 0) return
  activeIndex.value = (activeIndex.value + delta + len) % len
}

function choose(route: string, item: SearchItem) {
  router.push(route)
  emit('close')
}

function chooseActive() {
  const it = flatItems.value[activeIndex.value]
  if (it) choose(it.route, it)
}

onMounted(() => {
  nextTick(() => inputRef.value?.focus())
})
</script>

<style scoped lang="scss">
.sp-overlay {
  position: fixed;
  inset: 0;
  background: rgba(15, 23, 42, 0.45);
  display: flex;
  align-items: flex-start;
  justify-content: center;
  padding-top: 12vh;
  z-index: 2000;
}
.sp-panel {
  width: 600px;
  max-width: 92vw;
  background: var(--bg-card);
  border: 1px solid var(--line);
  border-radius: 14px;
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.25);
  overflow: hidden;
}
.sp-input-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 14px 16px;
  border-bottom: 1px solid var(--line);
}
.sp-search-icon { font-size: 18px; color: var(--ink-300); }
.sp-input {
  flex: 1;
  border: none;
  outline: none;
  font-size: 16px;
  background: transparent;
  color: var(--ink-900);
}
.sp-esc {
  font-size: 11px;
  color: var(--ink-300);
  border: 1px solid var(--line);
  border-radius: 4px;
  padding: 1px 6px;
}
.sp-hint {
  padding: 28px 16px;
  text-align: center;
  color: var(--ink-300);
  font-size: 14px;
}
.sp-results { max-height: 52vh; overflow-y: auto; padding: 6px; }
.sp-group-label {
  padding: 8px 12px 4px;
  font-size: 12px;
  color: var(--ink-300);
  font-weight: 600;
}
.sp-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 8px;
  cursor: pointer;
  &.active { background: rgba(55, 138, 221, 0.12); }
}
.sp-item-title { font-size: 14px; color: var(--ink-900); }
.sp-item-sub { font-size: 12px; color: var(--ink-300); margin-left: 2px; }
.sp-enter { margin-left: auto; color: var(--ink-300); font-size: 14px; }
</style>
