<script setup lang="ts">
withDefaults(
  defineProps<{
    tone?: 'gold' | 'win' | 'loss' | 'info' | 'neutral'
    dot?: boolean
    pulse?: boolean
  }>(),
  {
    tone: 'neutral',
    dot: false,
    pulse: false
  }
)
</script>

<template>
  <span class="wz-badge" :class="`wz-badge--${tone}`">
    <i v-if="dot" class="wz-badge-dot" :class="{ 'is-pulse': pulse }" aria-hidden="true"></i>
    <slot />
  </span>
</template>

<style scoped>
.wz-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 9px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04);
  color: var(--text-secondary);
  font-size: 11px;
  font-weight: 600;
  line-height: 1.3;
  white-space: nowrap;
}

.wz-badge--gold {
  border-color: var(--border-gold);
  background: rgba(245, 196, 105, 0.12);
  color: var(--accent-gold-hi);
}

.wz-badge--win {
  border-color: var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
}

.wz-badge--loss {
  border-color: var(--border-loss);
  background: var(--accent-loss-soft);
  color: #ff98a2;
}

.wz-badge--info {
  border-color: rgba(91, 184, 255, 0.36);
  background: var(--accent-info-soft);
  color: #9dd4ff;
}

.wz-badge-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.wz-badge-dot.is-pulse {
  animation: wz-pulse-dot 1.8s ease-in-out infinite;
}
</style>
