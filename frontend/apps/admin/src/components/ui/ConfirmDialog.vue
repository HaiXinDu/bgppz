<script setup lang="ts">
import { onMounted, onUnmounted } from 'vue'
import { WzIcon } from '@wz/ui'
import { useUiStore } from '../../stores/ui'

const ui = useUiStore()

function onKeydown(e: KeyboardEvent) {
  if (!ui.confirmState.open) return
  if (e.key === 'Escape') {
    e.preventDefault()
    ui.resolveConfirm(false)
  }
}

onMounted(() => window.addEventListener('keydown', onKeydown))
onUnmounted(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <Teleport to="body">
    <Transition name="cd-fade">
      <div
        v-if="ui.confirmState.open"
        class="cd-mask"
        @click.self="ui.resolveConfirm(false)"
      >
        <div
          class="cd-dialog"
          :class="`tone-${ui.confirmState.tone}`"
          role="alertdialog"
          aria-modal="true"
          :aria-label="ui.confirmState.title"
        >
          <div class="cd-head">
            <span class="cd-icon" :class="`tone-${ui.confirmState.tone}`">
              <WzIcon
                :name="ui.confirmState.tone === 'danger' ? 'shield' : ui.confirmState.tone === 'warn' ? 'bell' : 'check'"
                :size="18"
              />
            </span>
            <div class="cd-titles">
              <h3>{{ ui.confirmState.title }}</h3>
              <p>{{ ui.confirmState.message }}</p>
            </div>
          </div>

          <p v-if="ui.confirmState.detail" class="cd-detail">{{ ui.confirmState.detail }}</p>

          <div class="cd-actions">
            <button type="button" class="btn ghost" @click="ui.resolveConfirm(false)">
              {{ ui.confirmState.cancelText }}
            </button>
            <button
              type="button"
              class="btn"
              :class="ui.confirmState.tone === 'danger' ? 'danger' : 'primary'"
              @click="ui.resolveConfirm(true)"
            >
              {{ ui.confirmState.confirmText }}
            </button>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.cd-mask {
  position: fixed;
  inset: 0;
  z-index: calc(var(--z-modal) + 10);
  display: grid;
  place-items: center;
  padding: 20px;
  background: rgba(5, 7, 11, 0.78);
  backdrop-filter: blur(6px);
}

.cd-dialog {
  width: min(440px, 100%);
  padding: 22px;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-default);
  background: linear-gradient(180deg, var(--bg-elevated) 0%, var(--bg-surface) 100%);
  box-shadow: var(--shadow-lg);
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.cd-dialog.tone-danger {
  border-color: var(--border-loss);
}

.cd-dialog.tone-warn {
  border-color: var(--border-warn);
}

.cd-head {
  display: flex;
  align-items: flex-start;
  gap: 13px;
}

.cd-icon {
  width: 38px;
  height: 38px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 10px;
  border: 1px solid var(--border-gold);
  background: var(--accent-gold-soft);
  color: var(--accent-gold-hi);
}

.cd-icon.tone-danger {
  border-color: var(--border-loss);
  background: var(--accent-loss-soft);
  color: var(--accent-loss-hi);
}

.cd-icon.tone-warn {
  border-color: var(--border-warn);
  background: var(--accent-warn-soft);
  color: var(--accent-warn);
}

.cd-titles h3 {
  margin: 0;
  font-size: 15.5px;
  font-weight: 700;
  color: var(--text-primary);
}

.cd-titles p {
  margin: 6px 0 0;
  font-size: 13px;
  line-height: 1.55;
  color: var(--text-secondary);
}

.cd-detail {
  margin: 0;
  padding: 9px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  color: var(--text-secondary);
  font-size: 12px;
  line-height: 1.5;
}

.cd-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 4px;
}

.cd-fade-enter-active,
.cd-fade-leave-active {
  transition: opacity 160ms ease;
}

.cd-fade-enter-active .cd-dialog,
.cd-fade-leave-active .cd-dialog {
  transition: transform 180ms var(--ease-snappy);
}

.cd-fade-enter-from,
.cd-fade-leave-to {
  opacity: 0;
}

.cd-fade-enter-from .cd-dialog,
.cd-fade-leave-to .cd-dialog {
  transform: scale(0.95) translateY(6px);
}
</style>
