<script setup lang="ts">
import { WzCoinBadge, WzIcon, WzLangSwitch } from '@wz/ui'
import { ref } from 'vue'
import { scene, scenes, voices, speak } from '../ambience'
import wabiLogo from '../assets/wabi.png'

import type { DdzzGameMode } from '../verifyDeal'
import type { TableView } from '../game'

const practiceLabels = { EASY: '简单练习', NORMAL: '普通练习', HARD: '困难练习' }

const settings = ref<HTMLDialogElement>()
const localVoice = ref(false)
function openSettings() {
  localVoice.value = window.speechSynthesis?.getVoices().some(v => v.localService && /^zh[-_]CN/i.test(v.lang)) ?? false
  settings.value?.showModal()
}
defineProps<{
  roomCode: string
  connected: boolean
  coin: number
  practice: boolean
  botLevel?: TableView['botLevel']
  gameMode?: DdzzGameMode
  phase: string
  resultHidden: boolean
  hasServerSeed: boolean
  soundMuted: boolean
}>()

const emit = defineEmits<{
  copyInvite: []
  showResult: []
  showVerify: []
  toggleSound: []
  leave: []
}>()
</script>

<template>
  <header class="hud">
    <div class="hud-left">
      <button type="button" class="brand" aria-label="切换场景和角色语音" @click="openSettings">
        <img :src="wabiLogo" alt="" class="brand-logo" />
        <div class="brand-text">
          <b>拾光牌桌</b>
          <small>{{ scenes[scene] }}</small>
        </div>
        <WzIcon name="chevron-down" :size="13" />
      </button>

      <span class="room-chip">
        <span class="room-label">房号</span>
        <b class="code tabular">{{ roomCode }}</b>
      </span>

      <span class="mode-chip" :class="gameMode === 'NO_SHUFFLE' ? 'no-shuffle' : 'classic'">
        {{ gameMode === 'NO_SHUFFLE' ? '不洗牌模式' : '经典模式' }}
      </span>

      <button v-if="roomCode" class="hud-btn" type="button" @click="emit('copyInvite')">
        <WzIcon name="copy" :size="13" />
        <span>邀请</span>
      </button>
    </div>

    <div class="hud-right">
      <span class="conn" :class="{ live: connected }">
        <i aria-hidden="true"></i>
        {{ connected ? '已连接' : '重连中' }}
      </span>

      <WzCoinBadge :value="coin" compact />
      <span v-if="practice" class="field-chip practice">{{ botLevel ? practiceLabels[botLevel] : '练习桌' }}<span>不消耗蛙币</span></span>

      <button
        v-if="phase === 'SETTLE' && resultHidden"
        class="hud-btn accent"
        type="button"
        @click="emit('showResult')"
      >
        查看结算
      </button>
      <button
        v-if="phase === 'SETTLE' && hasServerSeed"
        class="hud-btn accent"
        type="button"
        @click="emit('showVerify')"
      >
        一键验牌
      </button>
      <WzLangSwitch />
      <button class="hud-btn sound" type="button" :aria-label="soundMuted ? '静音' : '音效'" @click="emit('toggleSound')">
        <WzIcon :name="soundMuted ? 'volume-x' : 'volume'" :size="14" />
        <span>{{ soundMuted ? '静音' : '音效' }}</span>
      </button>
      <button class="hud-btn danger" type="button" aria-label="离开" @click="emit('leave')">
        <WzIcon name="logout" :size="14" />
        <span>离开</span>
      </button>
    </div>
    <dialog ref="settings" aria-label="牌桌设置">
      <form method="dialog"><button class="hud-btn">关闭</button></form>
      <h2>牌桌场景</h2>
      <div class="choices">
        <button v-for="(name, i) in scenes" :key="name" type="button" :aria-pressed="scene === i" @click="scene = i">
          <span :style="{ backgroundPosition: (i % 2 ? '0%' : '100%') + ' ' + (i > 2 ? '100%' : '0%') }"></span>
          {{ name }}
        </button>
      </div>
      <label><input type="checkbox" v-model="voices" /> 角色语音</label>
      <button type="button" class="hud-btn" :disabled="!voices || soundMuted || !localVoice" @click="speak(3, '这局我来当地主')">试听</button>
      <p v-if="!localVoice">设备当前没有可用的本地普通话语音。</p>
      <p v-else-if="soundMuted">当前已静音。</p>
      <p>点击理牌按张数分组，双击桌面空白处取消选牌。</p>
    </dialog>
  </header>
</template>

<style scoped>
.hud {
  position: relative;
  z-index: 60;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 8px 16px;
  border-radius: 13px;
  border: 1px solid rgba(232, 194, 122, 0.2);
  background: linear-gradient(120deg, #103835, #071e20 70%, #112d2d);
  backdrop-filter: blur(16px);
  box-shadow: inset 0 1px 0 rgba(255, 227, 163, 0.1), 0 10px 26px rgba(0, 0, 0, 0.4);
}

.hud::after {
  content: '';
  position: absolute;
  left: 16%;
  right: 16%;
  bottom: -1px;
  height: 1px;
  background: linear-gradient(90deg, transparent, rgba(232, 194, 122, 0.55), transparent);
  pointer-events: none;
}

.hud-left,
.hud-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.brand {
  background: none; border: 0; padding: 0; cursor: pointer; color: #ffe1a3;
  display: flex;
  align-items: center;
  gap: 10px;
}

.brand-logo {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  object-fit: cover;
  filter: drop-shadow(0 2px 8px rgba(232, 194, 122, 0.45));
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.15;
}

.brand-text b {
  font-family: var(--display);
  font-size: 19px;
  font-weight: 800;
  letter-spacing: 1px;
  background: linear-gradient(180deg, #ffe3a3, #e8c27a);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.brand-text small {
  color: #b5cdc4;
  font-size: 9.5px;
  letter-spacing: 1.2px;
}

.room-chip,
.mode-chip,
.field-chip,
.conn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 28px;
  padding: 0 10px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(232, 194, 122, 0.16);
  background: rgba(6, 16, 12, 0.65);
  color: var(--text-secondary);
  font-size: 12px;
  white-space: nowrap;
}

.room-label {
  color: var(--text-muted);
}

.code {
  color: var(--accent-gold-hi);
  letter-spacing: 0.08em;
}

.conn i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--accent-warn);
}

.conn.live {
  border-color: var(--border-win);
  color: var(--accent-win);
}

.conn.live i {
  background: var(--accent-win);
  box-shadow: 0 0 8px rgba(46, 229, 157, 0.65);
}

.field-chip.practice {
  border-color: rgba(91, 184, 255, 0.35);
  color: #9dd4ff;
}

.mode-chip.classic {
  border-color: rgba(255, 255, 255, 0.14);
  background: rgba(6, 16, 12, 0.55);
  color: var(--text-secondary);
}

.mode-chip.no-shuffle {
  border-color: rgba(245, 196, 105, 0.55);
  background: linear-gradient(135deg, rgba(214, 72, 62, 0.28), rgba(245, 196, 105, 0.2));
  color: #ffe3a3;
  font-weight: 700;
}

.hud-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 28px;
  padding: 0 10px;
  border-radius: var(--radius-sm);
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(255, 255, 255, 0.04);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: border-color var(--dur-fast) ease, color var(--dur-fast) ease, background var(--dur-fast) ease;
}

.hud-btn:hover {
  border-color: rgba(232, 194, 122, 0.42);
  color: var(--accent-gold-hi);
}

.hud-btn.accent {
  border-color: var(--border-gold);
  background: rgba(245, 196, 105, 0.14);
  color: var(--accent-gold-hi);
}

.hud-btn.danger:hover {
  border-color: var(--border-loss);
  color: #ff9ba4;
  background: var(--accent-loss-soft);
}
@media (max-width: 1080px) {
  .hud { padding: 6px 10px; gap: 5px; }
  .hud-left, .hud-right { gap: 5px; }
  .brand-logo { width: 28px; height: 28px; }
  .practice span, .sound span { display: none; }
}
@media (max-width: 860px) {
  .hud { border-radius: 10px; }
  .hud-left, .hud-right { flex: 1 0 auto; max-width: 100%; justify-content: space-between; }
  .brand-text { flex-direction: row; align-items: center; gap: 6px; }
  .brand-text b { font-size: 16px; }
  .brand-text small { font-size: 11px; letter-spacing: 0; }
  .brand { gap: 5px; }
  .room-chip, .mode-chip, .conn, .field-chip, .hud-btn { font-size: 11px; padding: 0 6px; gap: 3px; }
  .hud-btn { min-width: 30px; justify-content: center; }
}
@media (max-width: 540px) {
  .hud-left, .hud-right { flex-basis: 100%; }
  .hud { padding: 4px 6px; gap: 4px; }
}
@media (max-width: 540px) {
  .hud:lang(en) .brand-text, .hud:lang(en) .room-label, .hud:lang(en) .danger span { display: none; }
  .hud:lang(en) .hud-right { gap: 3px; }
  .hud:lang(en) .hud-right :deep(.wz-lang-btn) { padding-inline: 4px; }
  .hud:lang(en) .hud-right :deep(.wz-lang-caret) { display: none; }
  .hud:lang(en) .conn, .hud:lang(en) .field-chip, .hud:lang(en) .wz-coin-badge { padding-inline: 4px; }
}
@media (max-width: 365px) {
  .brand-text { display: none; }
}
@media (max-width: 365px), (min-width: 620px) and (max-width: 740px) and (max-height: 560px) {
  .hud-right { gap: 3px; }
  .hud-right :deep(.wz-lang-btn) { width: 30px; height: 28px; justify-content: center; padding: 0; }
  .hud-right :deep(.wz-lang-btn span), .hud-right :deep(.wz-lang-caret), .danger span { display: none; }
  .hud-right .conn, .hud-right .field-chip, .hud-right .wz-coin-badge { padding-inline: 4px; }
}
dialog { color: #ffdfa0; width: min(500px,94vw); border-radius: 20px; border: 1px solid #efd49488; background: linear-gradient(145deg,#123f3d,#071d1e); }
dialog::backdrop { background:#021213c9; }
dialog form { float:right; }
dialog h2 { margin:0; font:700 22px var(--display); }
dialog p { font-size:12px; color:#bed4ce; }
.choices { display:grid; grid-template-columns:repeat(2,1fr); gap:8px; margin:16px 0; }
.choices button { cursor:pointer; background:#021518; padding:0 0 4px; border:1px solid #ffffff26; border-radius:10px; overflow:hidden; font-size:13px; }
.choices button[aria-pressed=true] { border-color:gold; background:#684119; }
.choices span { display:block; aspect-ratio:2; background:url('../assets/seasons.webp') 0 0 / 200% 200%; }
.choices button:first-child span { background:url('../assets/lantern-lake.webp') center / cover; }
</style>
