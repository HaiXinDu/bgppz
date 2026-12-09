<script setup lang="ts">
import PlayingCard from './PlayingCard.vue'

export interface RevealRow {
  seat: number
  nickname: string | null
  role: string
  cards: string[]
}

defineProps<{
  phase: string
  revealRows: RevealRow[]
  lastPlay: string[]
  lastPlayOwner: string
  playTypeLabel: string
  stageHint: string
  waitingForPlay: boolean
  remaining: number
  currentActorName: string
}>()
</script>

<template>
  <div class="center-stage">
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
      <div class="play-zone" :class="{ empty: !lastPlay.length }">
        <span
          v-if="lastPlay.length"
          class="play-owner"
          :class="{ bomb: playTypeLabel === '炸弹' || playTypeLabel === '王炸' }"
        >
          {{ lastPlayOwner }} · {{ playTypeLabel }}
        </span>
        <div v-if="lastPlay.length" class="played-cards last-play">
          <PlayingCard v-for="code in lastPlay" :key="code" :code="code" small />
        </div>
        <p v-else class="stage-hint">{{ stageHint }}</p>
      </div>

      <div v-if="waitingForPlay" class="turn-tip tabular">轮到你出牌 · {{ remaining }}s</div>
      <div v-else-if="phase === 'PLAYING'" class="wait-tip tabular">
        {{ currentActorName }} 出牌中<span v-if="remaining"> · {{ remaining }}s</span>
      </div>
    </template>
  </div>
</template>

<style scoped>
.center-stage {
  grid-area: center;
  min-height: 155px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 12px;
}

.play-zone {
  width: 100%;
  min-height: 126px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;
  padding: 18px 16px;
  border-radius: 999px;
  border: 0;
  background: radial-gradient(360px 110px at 50% 52%, rgba(245, 196, 105, 0.11), rgba(46, 229, 157, 0.05) 50%, transparent 78%);
}

.play-zone.empty {
  border: 1px dashed rgba(245, 196, 105, 0.16);
  border-radius: 22px;
  background: rgba(4, 12, 9, 0.25);
}

.play-owner {
  padding: 3px 12px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(245, 196, 105, 0.3);
  background: rgba(6, 16, 12, 0.72);
  color: var(--accent-gold-hi);
  font-size: 12px;
  font-weight: 700;
}

.play-owner.bomb {
  border-color: rgba(255, 93, 108, 0.65);
  background: rgba(112, 22, 34, 0.75);
  color: #ffccd1;
  box-shadow: 0 0 18px rgba(255, 93, 108, 0.35);
}

.played-cards {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 4px;
}

.stage-hint {
  margin: 0;
  color: var(--text-secondary);
  font-size: 13.5px;
  font-weight: 600;
}

.turn-tip {
  padding: 4px 12px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-gold);
  background: rgba(245, 196, 105, 0.14);
  color: var(--accent-gold-hi);
  font-size: 12px;
  font-weight: 700;
}

.wait-tip {
  color: var(--text-muted);
  font-size: 12px;
}

.reveal-panel {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px 14px;
  border-radius: var(--radius-md);
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(6, 16, 12, 0.58);
}

.reveal-title {
  margin: 0;
  color: var(--text-muted);
  font-size: 11.5px;
  font-weight: 600;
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
</style>
