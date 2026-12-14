<script setup lang="ts">
import { WzIcon } from '@wz/ui'
import PlayingCard from './PlayingCard.vue'

defineProps<{
  bottomCards: string[]
  phase: string
  baseScore: number
  multiplier: number
  bombCount: number
  springTag: string
  seedCommit?: string | null
  hasServerSeed: boolean
}>()

const emit = defineEmits<{
  showVerify: []
  copyCommit: []
}>()
</script>

<template>
  <div class="topline">
    <div class="bottom-cards" :class="{ revealed: bottomCards.length > 0 }">
      <span class="tag">底牌</span>
      <template v-if="bottomCards.length">
        <PlayingCard
          v-for="(code, idx) in bottomCards"
          :key="code"
          :code="code"
          small
          class="bottom-flip"
          :style="{ '--flip-delay': `${idx * 95}ms` }"
        />
      </template>
      <template v-else>
        <span v-for="n in 3" :key="n" class="card-back"></span>
      </template>
      <span v-if="!bottomCards.length && phase === 'BIDDING'" class="tag ghost">叫地主后揭晓</span>
    </div>

    <div class="stakes multiplier tabular">
      <span class="stake-label">底注 <b>{{ baseScore }}</b></span>
      <span :key="multiplier" class="times">×{{ multiplier }}</span>
      <em v-if="bombCount" :key="`b-${bombCount}`" class="bomb-chip">炸弹 ×{{ bombCount }}</em>
      <em v-if="springTag" class="bomb-chip spring">{{ springTag }}</em>
    </div>

    <div class="topline-right">
      <button
        v-if="seedCommit && phase === 'SETTLE' && hasServerSeed"
        class="commit-chip verified"
        type="button"
        @click="emit('showVerify')"
      >
        ✓ 一键验牌
      </button>
      <button
        v-else-if="seedCommit"
        class="commit-chip"
        type="button"
        :title="seedCommit" aria-label="复制发牌承诺"
        @click="emit('copyCommit')"
      >
        <WzIcon name="shield" :size="14" /> <span>发牌承诺 · {{ seedCommit.slice(0, 8) }}…</span>
      </button>
      <div class="phase-chip" :class="`phase--${phase.toLowerCase()}`">
        {{ phase === 'BIDDING' ? '叫地主' : phase === 'PLAYING' ? '对局中' : phase === 'SETTLE' ? '已结算' : '等待开局' }}
      </div>
    </div>
  </div>
</template>

<style scoped>
.topline {
  grid-area: top;
  display: grid;
  grid-template-columns: 1fr auto 1fr;
  align-items: start;
  gap: 10px;
  width: 100%;
}

.bottom-cards {
  grid-area: 1 / 2;
  position: relative;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 5px 10px;
  border-radius: 14px;
  border: 1px solid rgba(245, 196, 105, 0.18);
  background: rgba(4, 12, 9, 0.48);
  box-shadow: inset 0 4px 10px rgba(0, 0, 0, 0.36);
  transition: border-color 240ms ease, box-shadow 240ms ease;
}

.bottom-cards.revealed {
  border-color: rgba(245, 196, 105, 0.42);
  box-shadow: inset 0 4px 10px rgba(0, 0, 0, 0.36), 0 0 22px rgba(245, 196, 105, 0.14);
}

.bottom-flip {
  animation: wz-flip-in 420ms var(--ease-snappy) var(--flip-delay, 0ms) both;
}

.tag {
  padding: 3px 8px;
  border-radius: 6px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  background: rgba(6, 16, 12, 0.62);
  color: var(--text-secondary);
  font-size: 11px;
  font-weight: 600;
}

.tag.ghost {
  border-style: dashed;
  color: var(--text-muted);
}

.card-back {
  width: 50px;
  height: 70px;
  display: grid;
  place-items: center;
  border-radius: 7px;
  border: 1px solid rgba(245, 196, 105, 0.5);
  background:
    repeating-linear-gradient(45deg, rgba(245, 196, 105, 0.14) 0 3px, transparent 3px 6px),
    repeating-linear-gradient(-45deg, rgba(245, 196, 105, 0.14) 0 3px, transparent 3px 6px),
    linear-gradient(155deg, #8c2319, #430f0d);
  box-shadow: 0 2px 0 #07140e, 0 4px 10px rgba(0, 0, 0, 0.4);
}

.stakes {
  grid-area: 1 / 1;
  justify-self: start;
  flex-wrap: wrap;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 18px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(245, 196, 105, 0.48);
  background:
    radial-gradient(120px 40px at 50% 0%, rgba(245, 196, 105, 0.18), transparent 75%),
    rgba(6, 16, 12, 0.76);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.08), 0 6px 20px rgba(0, 0, 0, 0.35);
  font-size: 12.5px;
}

.stake-label {
  color: var(--text-secondary);
}

.stake-label b {
  color: var(--text-primary);
}

.times {
  color: var(--accent-gold-hi);
  font-size: 19px;
  font-weight: 900;
  text-shadow: 0 0 16px rgba(245, 196, 105, 0.55);
  animation: times-pop 340ms cubic-bezier(0.18, 0.89, 0.32, 1.35);
}

@keyframes times-pop {
  0% {
    transform: scale(1.45);
    filter: brightness(1.3);
  }
  100% {
    transform: scale(1);
    filter: brightness(1);
  }
}

.bomb-chip {
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  background: var(--accent-loss-soft);
  border: 1px solid var(--border-loss);
  color: #ff9ba4;
  font-style: normal;
  font-size: 11px;
  font-weight: 700;
  animation: times-pop 340ms var(--ease-snappy);
}

.bomb-chip.spring {
  background: rgba(245, 196, 105, 0.16);
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.topline-right {
  grid-area: 1 / 3;
  justify-self: end;
  display: flex;
  align-items: center;
  gap: 8px;
}

.commit-chip {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  height: 30px;
  padding: 0 10px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(255, 255, 255, 0.14);
  background: rgba(6, 16, 12, 0.52);
  color: var(--text-secondary);
  font-size: 11px;
  cursor: pointer;
  transition: border-color 150ms ease, color 150ms ease;
}

.commit-chip:hover {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.commit-chip.verified {
  border-color: var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
  font-weight: 700;
}

.phase-chip {
  padding: 4px 11px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: #0a2426de;
  color: var(--text-primary);
  font-size: 11.5px;
  font-weight: 700;
}

.phase-chip.phase--playing {
  border-color: rgba(46, 229, 157, 0.38);
  background: #0c3d32ed;
  color: #8bf3c3;
}

.phase-chip.phase--bidding {
  border-color: rgba(245, 196, 105, 0.42);
  background: #482716de;
  color: var(--accent-gold-hi);
}
.card-back::after {
  content: '光';
  font: 800 16px var(--display);
  border-radius: 50%;
  background: #771d15;
  border: 1px solid;
  color: #f9d48b;
  padding: 3px;
}
@media (max-width: 1120px) {
  .commit-chip span, .tag.ghost { display: none; }
  .commit-chip { padding: 0 8px; }
  .stakes { padding: 4px 9px; gap: 6px; }
}
@media (max-width: 860px), (max-height: 560px) {
  .topline { gap: 4px; align-items: center; }
  .topline-right { flex-direction: column-reverse; gap: 2px; }
  .phase-chip { font-size: 10px; padding: 2px 5px; }
  .commit-chip { height: 24px; font-size: 10px; padding: 0 6px; }
  .bottom-cards { gap: 3px; padding: 3px 5px; border-radius: 9px; }
  .tag { font-size: 10px; padding: 0; background: none; border: 0; writing-mode: vertical-rl; }
  .bottom-cards :deep(.card.small), .card-back { width: 35px; height: 49px; }
  .stakes { padding: 3px 7px; gap: 2px 5px; font-size: 11px; border-radius: 10px; }
  .times { font-size: 15px; }
  .bomb-chip { font-size: 10px; padding: 0 3px; }
}
@media (max-width: 450px) {
  .stakes { flex-direction: column; }
}
@media (max-width: 540px) and (max-height: 740px) {
  .bottom-cards :deep(.card.small), .card-back { width: 31px; height: 43px; }
  .stakes, .phase-chip { padding: 1px 4px; }
}
</style>
