<script setup lang="ts">
withDefaults(
  defineProps<{
    tone?: 'win' | 'warn' | 'danger' | 'info' | 'gold' | 'muted'
    dot?: boolean
    pulse?: boolean
    title?: string
  }>(),
  {
    tone: 'muted',
    dot: false,
    pulse: false,
    title: undefined
  }
)
</script>

<template>
  <span class="sb" :class="[`sb-${tone}`, { 'has-dot': dot }]" :title="title">
    <i v-if="dot" class="sb-dot" :class="{ pulse }" aria-hidden="true"></i>
    <slot />
  </span>
</template>

<style scoped>
.sb {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  font-size: 11px;
  font-weight: 600;
  line-height: 1.45;
  white-space: nowrap;
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.045);
  color: var(--text-secondary);
}

.sb-win {
  border-color: var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
}

.sb-warn {
  border-color: var(--border-warn);
  background: var(--accent-warn-soft);
  color: var(--accent-warn);
}

.sb-danger {
  border-color: var(--border-loss);
  background: var(--accent-loss-soft);
  color: var(--accent-loss-hi);
}

.sb-info {
  border-color: var(--border-info);
  background: var(--accent-info-soft);
  color: var(--accent-info);
}

.sb-gold {
  border-color: var(--border-gold);
  background: var(--accent-gold-soft);
  color: var(--accent-gold-hi);
}

.sb-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
  flex: none;
}

.sb-dot.pulse {
  box-shadow: 0 0 0 3px currentColor;
  opacity: 0.9;
  animation: sb-pulse 1.8s ease-in-out infinite;
}

@keyframes sb-pulse {
  0%, 100% { box-shadow: 0 0 0 0 rgba(255, 255, 255, 0.25); }
  50% { box-shadow: 0 0 0 4px rgba(255, 255, 255, 0); }
}
</style>
