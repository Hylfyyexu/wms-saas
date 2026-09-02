<template>
  <div class="page">
    <div class="page-header">
      <div>
        <div class="page-title">{{ title }}</div>
        <div class="page-desc">{{ desc }}</div>
      </div>
    </div>
    <div class="card" style="padding: 48px; text-align: center; color: var(--ink-300)">
      <el-icon :size="44"><component :is="icon" /></el-icon>
      <div style="margin-top: 16px; font-size: 15px; color: var(--ink-500)">
        「{{ title }}」模块开发中
      </div>
      <div style="margin-top: 8px; font-size: 13px">{{ desc }}</div>
    </div>
  </div>
</template>

<script setup lang="ts">
defineProps<{ title: string; desc: string; icon: string }>()
</script>
