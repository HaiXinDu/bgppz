<script setup lang="ts">
import { onMounted, onUnmounted } from 'vue'
import WzIcon from './WzIcon.vue'

const props = withDefaults(
  defineProps<{
    open: boolean
    title?: string
    maxWidth?: string
    closable?: boolean
  }>(),
  {
    title: '',
    maxWidth: '520px',
    closable: true
  }
)

const emit = defineEmits<{
  close: []
}>()

function onKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape' && props.open && props.closable) {
    emit('close')
  }
}

onMounted(() => window.addEventListener('keydown', onKeydown))
onUnmounted(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <Teleport to="body">
    <Transition name="wz-modal">
      <div
        v-if="open"
        class="wz-modal-mask"
        @click.self="closable ? emit('close') : undefined"
      >
        <div
          class="wz-modal"
          :style="{ maxWidth }"
          role="dialog"
          aria-modal="true"
        >
          <header v-if="title || closable" class="wz-modal-head">
            <h2 v-if="title">{{ title }}</h2>
            <button
              v-if="closable"
              type="button"
              class="wz-modal-close"
              aria-label="关闭"
              @click="emit('close')"
            >
              <WzIcon name="x" :size="16" />
            </button>
          </header>
          <div class="wz-modal-body">
            <slot />
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.wz-modal-mask {
  position: fixed;
  inset: 0;
  z-index: var(--z-modal);
  display: grid;
  place-items: center;
  padding: 20px;
  background: rgba(5, 8, 12, 0.74);
  backdrop-filter: blur(6px);
}

.wz-modal {
  width: 100%;
  max-height: 90vh;
  overflow-y: auto;
  border-radius: var(--radius-xl);
  border: 1px solid var(--border-default);
  background: linear-gradient(165deg, var(--bg-elevated), var(--bg-surface));
  box-shadow: var(--shadow-lg);
}

.wz-modal-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 18px 22px 12px;
  border-bottom: 1px solid var(--border-subtle);
}

.wz-modal-head h2 {
  margin: 0;
  font-size: 17px;
  font-weight: 700;
}

.wz-modal-close {
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  margin-left: auto;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04);
  color: var(--text-secondary);
  cursor: pointer;
}

.wz-modal-close:hover {
  color: var(--text-primary);
}

.wz-modal-body {
  padding: 18px 22px 22px;
}

.wz-modal-enter-active,
.wz-modal-leave-active {
  transition: opacity 180ms ease;
}

.wz-modal-enter-active .wz-modal,
.wz-modal-leave-active .wz-modal {
  transition: transform 200ms var(--ease-snappy);
}

.wz-modal-enter-from,
.wz-modal-leave-to {
  opacity: 0;
}

.wz-modal-enter-from .wz-modal,
.wz-modal-leave-to .wz-modal {
  transform: scale(0.95);
}
</style>
