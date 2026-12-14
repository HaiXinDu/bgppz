<script setup lang="ts">
import { computed } from 'vue'
import PlayingCard from './PlayingCard.vue'

export interface RevealRow {
  seat: number
  nickname: string | null
  role: string
  cards: string[]
}

const props = defineProps<{
  phase: string
  revealRows: RevealRow[]
  lastPlay: string[]
  lastPlayOwner: string
  lastPlayFrom: 'left' | 'right' | 'mine' | ''
  lastPlayKey: string
  playTypeLabel: string
  stageHint: string
  waitingForPlay: boolean
  remaining: number
  currentActorName: string
}>()

const isBombPlay = computed(() => props.playTypeLabel === '炸弹' || props.playTypeLabel === '王炸')
const isSpecialPlay = computed(() =>
  ['顺子', '连对', '飞机', '飞机带单', '飞机带对'].includes(props.playTypeLabel)
)
</script>

<template>
  <div class="center-stage" :class="{ deadline: remaining > 0 && remaining <= 5 }">
    <div v-if="phase === 'SETTLE' && revealRows.length" class="reveal-panel">
      <p class="reveal-title">对手剩余手牌</p>
      <div v-for="row in revealRows" :key="row.seat" class="reveal-row">
        <span class="reveal-who">
          <b>{{ row.nickname }}</b>
          <em>{{ row.role }}</em>
        </span>
        <div class="reveal-cards">
          <PlayingCard v-for="code in row.cards" :key="code" :code="code" small />
          <span v-if="!row.cards.length" class="reveal-empty">已出完</span>
        </div>
      </div>
    </div>

    <template v-else>
      <div
        class="play-zone"
        :class="{
          empty: !lastPlay.length,
          'is-bomb': lastPlay.length && isBombPlay,
          'is-special': lastPlay.length && isSpecialPlay
        }"
      >
        <span
          v-if="lastPlay.length"
          class="play-owner"
          :class="{ bomb: isBombPlay, special: isSpecialPlay }"
        >
          {{ lastPlayOwner }} · {{ playTypeLabel }}
        </span>
        <div
          v-if="lastPlay.length"
          :key="lastPlayKey"
          :style="{ '--count': lastPlay.length }"
          class="played-cards last-play"
          :class="[lastPlayFrom ? `from-${lastPlayFrom}` : '', { dense: lastPlay.length >= 8 }]"
        >
          <PlayingCard
            v-for="(code, idx) in lastPlay"
            :key="code"
            :code="code"
            small
            :style="{ '--i': idx }"
          />
        </div>
        <p v-else class="stage-hint">{{ stageHint }}</p>
      </div>

      <div v-if="waitingForPlay" class="turn-tip tabular" :class="{ urgent: remaining > 0 && remaining <= 5 }">
        <b class="clock">{{ remaining }}</b> 轮到你出牌
      </div>
      <div v-else-if="phase === 'PLAYING'" class="wait-tip tabular">
        {{ currentActorName }} 出牌中<span v-if="remaining"> · {{ remaining }}s</span>
      </div>
    </template>
  </div>
</template>

<style scoped>
.center-stage {
  grid-area: center;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 0;
}

.play-zone {
  position: relative;
  width: 100%;
  min-height: 110px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;
  padding: 8px;
  border-radius: 999px;
  border: 0;
  background: radial-gradient(ellipse closest-side, rgba(245, 196, 105, 0.13), rgba(46, 229, 157, 0.06) 52%, transparent 80%);
  transition: background 240ms ease;
}

.play-zone.is-bomb {
  background: radial-gradient(ellipse closest-side, rgba(255, 93, 108, 0.24), rgba(245, 196, 105, 0.14) 50%, transparent 80%);
}

.play-zone.is-special {
  background: radial-gradient(ellipse closest-side, rgba(46, 229, 157, 0.18), rgba(245, 196, 105, 0.12) 52%, transparent 80%);
}

.play-zone.empty {
  background: radial-gradient(ellipse, #062e2fc4, transparent 70%);
}

.play-owner {
  padding: 3px 13px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(245, 196, 105, 0.34);
  background: rgba(6, 16, 12, 0.78);
  color: var(--accent-gold-hi);
  font-size: 12px;
  font-weight: 700;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.3);
}

.play-owner.special {
  border-color: rgba(46, 229, 157, 0.52);
  color: #a4f8d1;
  box-shadow: 0 0 16px rgba(46, 229, 157, 0.24);
}

.play-owner.bomb {
  border-color: rgba(255, 93, 108, 0.75);
  background: linear-gradient(90deg, rgba(124, 22, 34, 0.88), rgba(80, 14, 22, 0.88));
  color: #ffd6da;
  box-shadow: 0 0 22px rgba(255, 93, 108, 0.45);
}

.played-cards {
  --shown-width: 60px;
  display: grid;
  max-width: 100%;
  width: calc(var(--count) * (var(--shown-width) + 6px) - 6px);
  grid-template-columns: repeat(max(1, var(--count) - 1), minmax(0, 1fr)) var(--shown-width);
}
.played-cards:has(> :only-child) { grid-template-columns: var(--shown-width); }
.played-cards :deep(.card.small) { width: var(--shown-width); height: auto; }
.played-cards.dense { --shown-width: 50px; }

/* 方向性出牌飞入动画 */
.played-cards :deep(.card.small) {
  animation: throw-from-mine 260ms cubic-bezier(0.18, 0.88, 0.28, 1.08) calc(var(--i, 0) * 26ms) backwards;
}

.played-cards.from-left :deep(.card.small) {
  animation-name: throw-from-left;
}

.played-cards.from-right :deep(.card.small) {
  animation-name: throw-from-right;
}

@keyframes throw-from-mine {
  0% {
    opacity: 0;
    transform: translateY(44px) scale(1.16);
  }
  100% {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}

@keyframes throw-from-left {
  0% {
    opacity: 0;
    transform: translate(-64px, -16px) rotate(-10deg) scale(0.84);
  }
  100% {
    opacity: 1;
    transform: translate(0, 0) rotate(0deg) scale(1);
  }
}

@keyframes throw-from-right {
  0% {
    opacity: 0;
    transform: translate(64px, -16px) rotate(10deg) scale(0.84);
  }
  100% {
    opacity: 1;
    transform: translate(0, 0) rotate(0deg) scale(1);
  }
}

.stage-hint {
  margin: 0;
  font-family: var(--display);
  font-size: clamp(18px, 2vw, 28px);
  color: #fff1c5;
  letter-spacing: .1em;
  text-shadow: 0 2px 6px #001c18;
  font-weight: 800;
}

.turn-tip {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 5px 14px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(245, 196, 105, 0.65);
  background: #082725db;
  color: var(--accent-gold-hi);
  font-size: 12.5px;
  font-weight: 700;
  box-shadow: 0 0 20px rgba(245, 196, 105, 0.2);
  animation: wz-turn-glow 1.8s ease-in-out infinite;
}

.turn-tip.urgent {
  border-color: rgba(255, 93, 108, 0.78);
  background: rgba(255, 93, 108, 0.18);
  color: #ffc2c8;
  animation: wz-urgent-pulse 1s ease-in-out infinite;
}

.turn-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: currentColor;
  animation: wz-pulse-dot 1.2s infinite;
}

.wait-tip {
  padding: 4px 12px;
  border-radius: 20px;
  background: #092426cd;
  color: var(--text-primary);
  font-size: 12px;
}

.reveal-panel {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px 14px;
  border-radius: var(--radius-md);
  border: 1px solid rgba(245, 196, 105, 0.22);
  background: rgba(6, 16, 12, 0.66);
  backdrop-filter: blur(8px);
}

.reveal-title {
  margin: 0;
  color: var(--accent-gold);
  font-size: 11.5px;
  font-weight: 700;
}

.reveal-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.reveal-who {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
}

.reveal-who em {
  font-style: normal;
  padding: 1px 6px;
  border-radius: 4px;
  background: rgba(245, 196, 105, 0.14);
  color: var(--accent-gold-hi);
  font-size: 10.5px;
}

.reveal-cards {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.reveal-empty {
  color: var(--accent-win);
  font-size: 12px;
  font-weight: 600;
}
@media (max-width: 860px) {
  .center-stage { gap: 5px; }
  .play-zone { min-height: 0; gap: 5px; padding: 0; }
  .turn-tip, .wait-tip, .play-owner { padding: 2px 10px; font-size: 12px; }
  .played-cards { --shown-width: 42px; }
  .played-cards.dense { --shown-width: 36px; }
  .reveal-cards { gap: 3px; }
}
@media (max-width: 540px) {
  .played-cards.dense:has(> :nth-child(13)) {
    grid-template-columns: repeat(9, minmax(0, 1fr)) var(--shown-width);
    grid-template-rows: 36px auto;
  }
}
@media (max-width: 540px) and (max-height: 740px) {
  .center-stage, .play-zone { gap: 3px; }
  .played-cards { --shown-width: 36px; }
  .turn-tip, .wait-tip, .play-owner { font-size: 11px; padding-block: 1px; }
}
.clock {
  display:grid; place-items:center; width:30px; height:30px; border:2px solid #ffeab1; border-radius:50%;
  background:radial-gradient(circle at 40% 28%,#fff8da,#e7b057 70%,#976333);
  color:#492508; text-shadow:0 1px #fff8; box-shadow:0 2px #855421,0 4px 12px #0006;
}
.deadline .clock { background:linear-gradient(#fe6946,#b81715); color:white; text-shadow:none; }
.deadline .wait-tip { color:#ffb3a7; }
.play-zone.is-special .played-cards :deep(.card::before) {
  content:''; position:absolute; inset:0; background:linear-gradient(115deg,transparent 25%,#ffda68bb,transparent 75%);
  animation:sweep .45s calc(90ms * var(--i)) both;
  pointer-events:none;
}
@keyframes sweep { from { transform:translateX(-130%) } to {transform:translateX(130%)} }
@media(max-width:860px),(max-height:560px) { .clock { width:19px; height:19px; font-size:11px; } }
</style>
