<script setup lang="ts">
withDefaults(
  defineProps<{
    variant?: 'primary' | 'emerald' | 'secondary' | 'ghost' | 'danger'
    size?: 'sm' | 'md' | 'lg'
    type?: 'button' | 'submit' | 'reset'
    loading?: boolean
    disabled?: boolean
    block?: boolean
  }>(),
  {
    variant: 'secondary',
    size: 'md',
    type: 'button',
    loading: false,
    disabled: false,
    block: false
  }
)
</script>

<template>
  <button
    class="wz-btn"
    :class="[`wz-btn--${variant}`, `wz-btn--${size}`, { 'wz-btn--block': block, 'is-loading': loading }]"
    :type="type"
    :disabled="disabled || loading"
  >
    <span v-if="loading" class="wz-btn-spinner" aria-hidden="true"></span>
    <slot />
  </button>
</template>

<style scoped>
.wz-btn {
  position: relative;
  overflow: hidden;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04);
  color: var(--text-primary);
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition:
    transform var(--dur-fast) var(--ease-snappy),
    background var(--dur-fast) ease,
    border-color var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease;
}

.wz-btn--sm {
  height: 32px;
  padding: 0 11px;
  font-size: 12px;
}

.wz-btn--md {
  height: 38px;
  padding: 0 15px;
  font-size: 13px;
}

.wz-btn--lg {
  height: 46px;
  padding: 0 20px;
  font-size: 14px;
  border-radius: var(--radius-md);
}

.wz-btn--block {
  width: 100%;
}

.wz-btn:hover:not(:disabled) {
  border-color: var(--border-strong);
  background: rgba(255, 255, 255, 0.08);
}

.wz-btn:active:not(:disabled) {
  transform: translateY(2px) scale(0.985);
}

.wz-btn:disabled {
  opacity: 0.48;
  cursor: not-allowed;
}

.wz-btn--primary {
  border-color: var(--accent-gold-hi);
  background: linear-gradient(180deg, #ffe08a 0%, var(--accent-gold-hi) 46%, var(--accent-gold) 100%);
  color: var(--text-ink);
  font-weight: 800;
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.55),
    0 3px 0 #8a6016,
    0 10px 24px rgba(245, 196, 105, 0.28);
}

.wz-btn--primary::after {
  content: '';
  position: absolute;
  inset: 0 auto 0 0;
  width: 45%;
  background: linear-gradient(90deg, transparent, rgba(255, 255, 255, 0.4), transparent);
  transform: translateX(-140%) skewX(-20deg);
  pointer-events: none;
}

.wz-btn--primary:hover:not(:disabled) {
  border-color: #fff0b8;
  background: linear-gradient(180deg, #ffeaad 0%, #ffd57a 52%, var(--accent-gold-hi) 100%);
}

.wz-btn--primary:active:not(:disabled) {
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.4),
    0 1px 0 #8a6016,
    0 4px 12px rgba(245, 196, 105, 0.2);
}

.wz-btn--primary:hover:not(:disabled)::after {
  animation: wz-sheen 650ms ease;
}

.wz-btn--emerald {
  border-color: rgba(46, 229, 157, 0.5);
  background: linear-gradient(180deg, #21664d 0%, #174937 55%, #11382a 100%);
  color: #dcfaec;
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.2),
    0 3px 0 #0a241b,
    0 8px 18px rgba(0, 0, 0, 0.35);
}

.wz-btn--emerald:hover:not(:disabled) {
  border-color: var(--accent-win);
  background: linear-gradient(180deg, #27785b 0%, #1b5641 55%, #13402f 100%);
}

.wz-btn--emerald:active:not(:disabled) {
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.14),
    0 1px 0 #0a241b;
}

.wz-btn--ghost {
  border-color: transparent;
  background: transparent;
  color: var(--text-secondary);
}

.wz-btn--ghost:hover:not(:disabled) {
  border-color: var(--border-subtle);
  background: rgba(255, 255, 255, 0.05);
  color: var(--text-primary);
}

.wz-btn--danger {
  border-color: var(--border-loss);
  background: var(--accent-loss-soft);
  color: #ff9ba4;
}

.wz-btn--danger:hover:not(:disabled) {
  border-color: var(--accent-loss);
  background: rgba(255, 93, 108, 0.24);
}

.wz-btn-spinner {
  width: 14px;
  height: 14px;
  border: 2px solid currentColor;
  border-right-color: transparent;
  border-radius: 50%;
  animation: wz-spin 650ms linear infinite;
}
</style>
