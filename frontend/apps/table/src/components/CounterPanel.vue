<script setup lang="ts">
import { WzIcon } from '@wz/ui'

defineProps<{
  open: boolean
  rows: { key: string; label: string; left: number }[]
}>()

const emit = defineEmits<{
  close: []
}>()
</script>

<template>
  <transition name="pop">
    <aside v-if="open" class="counter-panel">
      <header>
        <b>记牌器</b>
        <button type="button" aria-label="关闭记牌器" @click="emit('close')">
          <WzIcon name="x" :size="14" />
        </button>
      </header>
      <div class="counter-grid tabular">
        <div v-for="row in rows" :key="row.key" class="cnt" :class="{ zero: row.left === 0 }">
          <span>{{ row.label }}</span>
          <b>{{ row.left }}</b>
        </div>
      </div>
      <p class="counter-note">按我的手牌与全部出牌流水计算剩余张数</p>
    </aside>
  </transition>
</template>

<style scoped>
.counter-panel {
  position: absolute;
  bottom: 72px;
  left: 16px;
  z-index: 24;
  width: min(320px, calc(100% - 32px));
  padding: 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-default);
  background: rgba(15, 22, 29, 0.96);
  box-shadow: var(--shadow-lg);
  backdrop-filter: blur(12px);
}

header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

header b {
  font-size: 13.5px;
  color: var(--accent-gold-hi);
}

header button {
  width: 26px;
  height: 26px;
  display: grid;
  place-items: center;
  border-radius: 6px;
  border: 1px solid var(--border-subtle);
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
}

.counter-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 6px;
}

.cnt {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 6px 4px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.cnt span {
  font-size: 11px;
  color: var(--text-muted);
}

.cnt b {
  font-size: 14px;
  color: var(--text-primary);
}

.cnt.zero {
  opacity: 0.38;
}

.counter-note {
  margin: 10px 0 0;
  color: var(--text-muted);
  font-size: 11px;
}

.pop-enter-active,
.pop-leave-active {
  transition: opacity 150ms ease, transform 150ms var(--ease-snappy);
}

.pop-enter-from,
.pop-leave-to {
  opacity: 0;
  transform: translateY(8px);
}
</style>
