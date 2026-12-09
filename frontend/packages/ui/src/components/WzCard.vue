<script setup lang="ts">
withDefaults(
  defineProps<{
    variant?: 'default' | 'elevated' | 'felt' | 'subtle'
    padded?: boolean
  }>(),
  {
    variant: 'default',
    padded: true
  }
)
</script>

<template>
  <section class="wz-card" :class="[`wz-card--${variant}`, { 'wz-card--padded': padded }]">
    <header v-if="$slots.header" class="wz-card-head">
      <slot name="header" />
    </header>
    <slot />
  </section>
</template>

<style scoped>
.wz-card {
  position: relative;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.04);
  transition: border-color var(--dur-fast) ease;
}

.wz-card--padded {
  padding: 20px 22px;
}

.wz-card--elevated {
  border-color: var(--border-default);
  background: linear-gradient(170deg, var(--bg-elevated), var(--bg-surface));
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.06), var(--shadow-md);
}

.wz-card--felt {
  border-color: rgba(46, 229, 157, 0.16);
  background:
    radial-gradient(640px 280px at 50% 0%, rgba(46, 229, 157, 0.1), transparent 68%),
    linear-gradient(155deg, var(--felt-mid), var(--felt-deep));
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.08), var(--shadow-lg);
}

.wz-card--subtle {
  border-color: rgba(255, 255, 255, 0.04);
  background: rgba(14, 20, 27, 0.62);
}

.wz-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}
</style>
