<script setup lang="ts">
import { WzIcon } from '@wz/ui'
import { CHAT_EMOJIS, CHAT_PHRASES } from '../utils/tableHelpers'

defineProps<{
  open: boolean
}>()

const emit = defineEmits<{
  close: []
  say: [text: string]
}>()
</script>

<template>
  <transition name="pop">
    <aside v-if="open" class="chat-panel">
      <header>
        <b>快捷语</b>
        <button type="button" aria-label="关闭快捷语" @click="emit('close')">
          <WzIcon name="x" :size="14" />
        </button>
      </header>
      <div class="phrase-list">
        <button v-for="phrase in CHAT_PHRASES" :key="phrase" type="button" @click="emit('say', phrase)">
          {{ phrase }}
        </button>
      </div>
      <div class="emoji-row">
        <button v-for="emoji in CHAT_EMOJIS" :key="emoji" type="button" @click="emit('say', emoji)">{{ emoji }}</button>
      </div>
    </aside>
  </transition>
</template>

<style scoped>
.chat-panel {
  position: absolute;
  bottom: 72px;
  left: 16px;
  z-index: 24;
  width: min(300px, calc(100% - 32px));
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

.phrase-list {
  display: flex;
  flex-direction: column;
  gap: 5px;
  margin-bottom: 10px;
}

.phrase-list button {
  padding: 7px 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  color: var(--text-secondary);
  font-size: 12px;
  text-align: left;
  cursor: pointer;
}

.phrase-list button:hover {
  border-color: var(--border-gold);
  color: var(--text-primary);
}

.emoji-row {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 6px;
}

.emoji-row button {
  height: 32px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  font-size: 15px;
  cursor: pointer;
}

.emoji-row button:hover {
  border-color: var(--border-gold);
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
