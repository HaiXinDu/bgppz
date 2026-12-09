<script setup lang="ts">
import WzIcon, { type IconName } from './WzIcon.vue'

withDefaults(
  defineProps<{
    icon?: IconName
    title?: string
    description?: string
  }>(),
  {
    icon: 'sparkle',
    title: '暂无数据',
    description: ''
  }
)
</script>

<template>
  <div class="wz-empty">
    <div class="wz-empty-icon" aria-hidden="true">
      <WzIcon :name="icon" :size="20" />
    </div>
    <p class="wz-empty-title">{{ title }}</p>
    <p v-if="description" class="wz-empty-desc">{{ description }}</p>
    <div v-if="$slots.action" class="wz-empty-action">
      <slot name="action" />
    </div>
  </div>
</template>

<style scoped>
.wz-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 28px 18px;
  border-radius: var(--radius-md);
  border: 1px dashed var(--border-default);
  background: rgba(12, 18, 24, 0.45);
  text-align: center;
}

.wz-empty-icon {
  width: 38px;
  height: 38px;
  display: grid;
  place-items: center;
  margin-bottom: 4px;
  border-radius: 50%;
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.03);
  color: var(--text-muted);
}

.wz-empty-title {
  margin: 0;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 600;
}

.wz-empty-desc {
  margin: 0;
  color: var(--text-muted);
  font-size: 12px;
  line-height: 1.5;
}

.wz-empty-action {
  margin-top: 8px;
}
</style>
