<script setup lang="ts">
withDefaults(
  defineProps<{
    message: string
    kind?: 'info' | 'success' | 'error'
  }>(),
  {
    kind: 'info'
  }
)
</script>

<template>
  <Transition name="wz-toast-fade">
    <div v-if="message" class="wz-toast" :class="`wz-toast--${kind}`" role="status" aria-live="polite">
      {{ message }}
    </div>
  </Transition>
</template>

<style scoped>
.wz-toast {
  position: fixed;
  top: 20px;
  left: 50%;
  transform: translateX(-50%);
  z-index: var(--z-toast);
  max-width: min(92vw, 460px);
  padding: 10px 18px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-strong);
  background: rgba(17, 24, 32, 0.96);
  box-shadow: var(--shadow-lg);
  color: var(--text-primary);
  font-size: 13px;
  font-weight: 500;
  text-align: center;
  backdrop-filter: blur(12px);
}

.wz-toast--success {
  border-color: var(--border-win);
  color: var(--accent-win);
}

.wz-toast--error {
  border-color: var(--border-loss);
  color: #ff9ba4;
}

.wz-toast-fade-enter-active,
.wz-toast-fade-leave-active {
  transition: opacity 180ms ease, transform 180ms ease;
}

.wz-toast-fade-enter-from,
.wz-toast-fade-leave-to {
  opacity: 0;
  transform: translate(-50%, -8px);
}
</style>
