<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { WzIcon } from '@wz/ui'
import { NAIWA_STICKERS } from '@wz/ui/naiwa'
import { game } from '../game'
import { soundMuted } from '../sound'
import { CHAT_EMOJIS, CHAT_PHRASES } from '../utils/tableHelpers'

defineProps<{ cooldown: number }>()

const emit = defineEmits<{
  close: []
  say: [text: string]
}>()

const stickers = ref(true)
function closeOutside(event: PointerEvent) {
  if (!(event.target as Element).closest('.chat-panel, .chat-trigger')) emit('close')
}
onMounted(() => document.addEventListener('pointerdown', closeOutside))
onUnmounted(() => document.removeEventListener('pointerdown', closeOutside))
</script>

<template>
  <aside class="chat-panel" aria-label="奶娃表情与快捷语" @dblclick.stop>
    <header>
      <button type="button" :aria-pressed="stickers" @click="stickers = true">奶娃表情</button>
      <button type="button" :aria-pressed="!stickers" @click="stickers = false">快捷语</button>
      <span v-if="stickers" class="status" role="status">{{ cooldown ? cooldown + 's' : '全部免费' }}</span>
      <button type="button" class="close" aria-label="关闭互动面板" @click="emit('close')">
        <WzIcon name="x" :size="16" />
      </button>
    </header>

    <template v-if="stickers">
      <div class="sticker-grid">
        <button v-for="item in NAIWA_STICKERS" :key="item.id" type="button"
          :class="{ wide: item.id === 'naiwa_laugh' }" :aria-label="item.label"
          :disabled="cooldown > 0 || !game.connected || game.seat < 0" @click="emit('say', item.id)">
          <img :src="item.still" alt="" draggable="false" />
          <span>{{ item.label }}<small v-if="item.id === 'naiwa_laugh'">15.4 s</small></span>
        </button>
      </div>
      <footer>
        <label :title="soundMuted ? '游戏已静音' : undefined">
          <input v-model="game.stickerSound" type="checkbox" />
          <WzIcon v-if="soundMuted" name="volume-x" :size="13" />
          表情声音
        </label>
        <label><input v-model="game.hideOtherStickers" type="checkbox" />屏蔽他人表情</label>
      </footer>
    </template>
    <template v-else>
      <div class="phrase-list">
        <button v-for="phrase in CHAT_PHRASES" :key="phrase" type="button" @click="emit('say', phrase)">
          {{ phrase }}
        </button>
      </div>
      <div class="emoji-row">
        <button v-for="emoji in CHAT_EMOJIS" :key="emoji" type="button" @click="emit('say', emoji)">{{ emoji }}</button>
      </div>
    </template>
  </aside>
</template>

<style scoped>
.chat-panel {
  --offset: 72px;
  position: absolute;
  bottom: var(--offset);
  left: 12px;
  z-index: 24;
  width: min(322px, calc(100% - 24px));
  max-height: calc(100% - var(--offset) - 6px);
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 12px;
  border-radius: 18px;
  border: 1px solid var(--border-gold);
  background: linear-gradient(165deg, #11453e, #061f21 85%);
  box-shadow: inset 0 1px #ffe9af40, var(--shadow-lg);
  animation: enter 150ms var(--ease-snappy);
}

header, footer, label, header button {
  display: flex;
  align-items: center;
  gap: 5px;
}

header { margin-bottom: 10px; }
button {
  border: 1px solid var(--border-subtle);
  border-radius: 9px;
  background: #041c2080;
  color: var(--text-secondary);
  font-size: 12px;
  cursor: pointer;
}

button:not(:disabled):not([aria-pressed="true"]):hover, button:not([aria-pressed="true"]):focus-visible {
  border-color: var(--accent-gold);
  color: var(--text-primary);
}

header button {
  padding: 0 10px;
  height: 30px;
  background: none;
  border-color: transparent;
  font-size: 13px;
  font-weight: 700;
}
header [aria-pressed="true"] {
  background: #ffe39f;
  color: #432706;
}
header .close { margin-left: auto; padding: 6px; }
.status, small { font-size: 12px; color: var(--accent-gold-hi); }
.status { margin-left: 4px; color: #a6e7c8; font-weight: 600; }
small { display: block; margin-top: 3px; }
.sticker-grid, .phrase-list, .emoji-row { display: grid; gap: 6px; }
.sticker-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
.sticker-grid button {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  gap: 4px;
  padding: 6px 1px;
  background: radial-gradient(ellipse at center, #f9d48c20, #f9d48c07);
}
.sticker-grid .wide { grid-column: span 2; flex-direction: row; }
.sticker-grid button:disabled { cursor: default; opacity: .52; }
.sticker-grid img {
  width: 68px;
  max-width: 100%;
  height: 64px;
  object-fit: contain;
  filter: drop-shadow(0 3px 3px #04120e55);
  transition: transform 150ms ease;
}
.sticker-grid button:not(:disabled):hover img { transform: translateY(-2px) scale(1.04); }
footer { justify-content: space-between; padding-top: 9px; flex-wrap: wrap; }
label { min-height: 27px; color: var(--text-secondary); font-size: 12px; cursor: pointer; }
input { accent-color: var(--accent-gold); margin: 0; width: 15px; height: 15px; }
.phrase-list button { padding: 7px 10px; text-align: left; }
.emoji-row { grid-template-columns: repeat(6, minmax(0, 1fr)); margin-top: 10px; }
.emoji-row button { height: 32px; font-size: 16px; }
@keyframes enter { from { opacity: 0; transform: translateY(6px); } }
@media (max-width: 720px) { .chat-panel { --offset: 96px; } }
@media (min-width: 620px) and (max-height: 560px) {
  .chat-panel { --offset: 48px; width: min(440px, 84%); padding: 7px; }
  .sticker-grid { grid-template-columns: repeat(5, minmax(0, 1fr)); }
  .sticker-grid .wide { grid-column: auto; flex-direction: column; }
  .sticker-grid img { height: 44px; }
  small { display: none; }
  header { margin-bottom: 4px; }
  footer { padding-top: 4px; }
  .phrase-list { grid-template-columns: 1fr 1fr; }
}
</style>
