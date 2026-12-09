<script setup lang="ts">
import { onMounted, onUnmounted } from 'vue'
import WzIcon from './WzIcon.vue'

const props = withDefaults(
  defineProps<{
    open: boolean
    title?: string
    subtitle?: string
    width?: string
  }>(),
  {
    title: '',
    subtitle: '',
    width: '440px'
  }
)

const emit = defineEmits<{
  close: []
}>()

function onKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape' && props.open) {
    emit('close')
  }
}

onMounted(() => window.addEventListener('keydown', onKeydown))
onUnmounted(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <Teleport to="body">
    <Transition name="wz-drawer">
      <div v-if="open" class="wz-drawer-mask" @click.self="emit('close')">
        <aside class="wz-drawer" :style="{ width: `min(100vw, ${width})` }" role="dialog" aria-modal="true">
          <header class="wz-drawer-head">
            <div>
              <h2 v-if="title">{{ title }}</h2>
              <p v-if="subtitle">{{ subtitle }}</p>
            </div>
            <button type="button" class="wz-drawer-close" aria-label="关闭" @click="emit('close')">
              <WzIcon name="x" :size="16" />
            </button>
          </header>
          <div class="wz-drawer-body">
            <slot />
          </div>
        </aside>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.wz-drawer-mask {
  position: fixed;
  inset: 0;
  z-index: var(--z-drawer);
  display: flex;
  justify-content: flex-end;
  background: rgba(5, 8, 12, 0.68);
  backdrop-filter: blur(4px);
}

.wz-drawer {
  height: 100%;
  display: flex;
  flex-direction: column;
  border-left: 1px solid var(--border-default);
  background: var(--bg-surface);
  box-shadow: var(--shadow-lg);
}

.wz-drawer-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding: 20px 22px 16px;
  border-bottom: 1px solid var(--border-subtle);
}

.wz-drawer-head h2 {
  margin: 0;
  font-size: 17px;
  font-weight: 700;
  color: var(--text-primary);
}

.wz-drawer-head p {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--text-secondary);
}

.wz-drawer-close {
  width: 32px;
  height: 32px;
  display: grid;
  place-items: center;
  flex: none;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04);
  color: var(--text-secondary);
  cursor: pointer;
}

.wz-drawer-close:hover {
  color: var(--text-primary);
  border-color: var(--border-strong);
}

.wz-drawer-body {
  flex: 1;
  overflow-y: auto;
  padding: 18px 22px 26px;
}

.wz-drawer-enter-active,
.wz-drawer-leave-active {
  transition: opacity 200ms ease;
}

.wz-drawer-enter-active .wz-drawer,
.wz-drawer-leave-active .wz-drawer {
  transition: transform 220ms var(--ease-snappy);
}

.wz-drawer-enter-from,
.wz-drawer-leave-to {
  opacity: 0;
}

.wz-drawer-enter-from .wz-drawer,
.wz-drawer-leave-to .wz-drawer {
  transform: translateX(100%);
}
</style>
