<script setup lang="ts">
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
    <div class="bottom-cards">
      <span class="tag">底牌</span>
      <template v-if="bottomCards.length">
        <PlayingCard v-for="code in bottomCards" :key="code" :code="code" small />
      </template>
      <template v-else>
        <span v-for="n in 3" :key="n" class="card-back"></span>
      </template>
      <span v-if="!bottomCards.length && phase === 'BIDDING'" class="tag ghost">叫地主后揭晓</span>
    </div>

    <div class="stakes multiplier tabular">
      <span class="stake-label">底注 <b>{{ baseScore }}</b></span>
      <span class="times">×{{ multiplier }}</span>
      <em v-if="bombCount" class="bomb-chip">炸弹 ×{{ bombCount }}</em>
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
        :title="seedCommit"
        @click="emit('copyCommit')"
      >
        承诺已锁定 · {{ seedCommit.slice(0, 8) }}…
      </button>
      <div class="phase-chip">
        {{ phase === 'BIDDING' ? '叫地主' : phase === 'PLAYING' ? '对局中' : phase === 'SETTLE' ? '已结算' : '等待开局' }}
      </div>
    </div>
  </div>
</template>

<style scoped>
.topline {
  grid-area: top;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.bottom-cards {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 5px 10px;
  border-radius: 14px;
  border: 1px solid rgba(245, 196, 105, 0.14);
  background: rgba(4, 12, 9, 0.44);
  box-shadow: inset 0 4px 10px rgba(0, 0, 0, 0.36);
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
  width: 38px;
  height: 54px;
  border-radius: 7px;
  border: 1px solid rgba(245, 196, 105, 0.48);
  background:
    repeating-linear-gradient(45deg, rgba(245, 196, 105, 0.14) 0 3px, transparent 3px 6px),
    repeating-linear-gradient(-45deg, rgba(245, 196, 105, 0.14) 0 3px, transparent 3px 6px),
    linear-gradient(155deg, #1b4433, #0b2017);
  box-shadow: 0 2px 0 #07140e, 0 4px 10px rgba(0, 0, 0, 0.4);
}

.stakes {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 18px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(245, 196, 105, 0.45);
  background:
    radial-gradient(120px 40px at 50% 0%, rgba(245, 196, 105, 0.16), transparent 75%),
    rgba(6, 16, 12, 0.72);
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
  font-size: 18px;
  font-weight: 900;
  text-shadow: 0 0 14px rgba(245, 196, 105, 0.45);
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
}

.bomb-chip.spring {
  background: rgba(245, 196, 105, 0.16);
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.topline-right {
  display: flex;
  align-items: center;
  gap: 8px;
}

.commit-chip {
  height: 28px;
  padding: 0 10px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(255, 255, 255, 0.14);
  background: rgba(6, 16, 12, 0.5);
  color: var(--text-secondary);
  font-size: 11px;
  cursor: pointer;
}

.commit-chip.verified {
  border-color: var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
  font-weight: 700;
}

.phase-chip {
  padding: 4px 10px;
  border-radius: var(--radius-pill);
  background: rgba(255, 255, 255, 0.08);
  color: var(--text-primary);
  font-size: 11.5px;
  font-weight: 600;
}
</style>
