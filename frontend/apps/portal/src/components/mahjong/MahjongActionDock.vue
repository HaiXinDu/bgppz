<script setup lang="ts">
import { claimLabel, tileFullLabel } from '../../composables/mahjong/types'
import MahjongTile from './MahjongTile.vue'

defineProps<{
  tingTiles: string[]
  isMyTurn: boolean
  canZimo: boolean
  legalKongs: string[]
  selectedTileCode: string | null
  pendingActions: string[]
  activeHighlightTile: string | null
  busy: boolean
}>()

const emit = defineEmits<{
  zimo: []
  kong: [tile: string]
  discard: [tile: string]
  claim: [action: string]
  'hover-tile': [code: string | null]
}>()
</script>

<template>
  <div class="floating-dock">
    <div v-if="tingTiles.length" class="ting-tray">
      <span class="ting-badge">听</span>
      <div class="ting-tiles">
        <MahjongTile
          v-for="t in tingTiles"
          :key="t"
          :code="t"
          size="tiny"
          :highlighted="activeHighlightTile === t"
          @hover="emit('hover-tile', $event)"
        />
      </div>
    </div>

    <div
      v-if="(isMyTurn && (canZimo || legalKongs.length || selectedTileCode)) || pendingActions.length"
      class="seal-actions"
    >
      <template v-if="isMyTurn">
        <button v-if="canZimo" type="button" class="seal-btn seal-win" :disabled="busy" @click="emit('zimo')">
          自摸胡
        </button>
        <button
          v-for="k in legalKongs"
          :key="k"
          type="button"
          class="seal-btn seal-kong"
          :disabled="busy"
          @click="emit('kong', k)"
        >
          杠 {{ tileFullLabel(k) }}
        </button>
        <button
          v-if="selectedTileCode"
          type="button"
          class="seal-btn seal-discard"
          :disabled="busy"
          @click="emit('discard', selectedTileCode)"
        >
          打出 {{ tileFullLabel(selectedTileCode) }}
        </button>
      </template>

      <template v-if="pendingActions.length">
        <button
          v-for="act in pendingActions"
          :key="act"
          type="button"
          class="seal-btn"
          :class="act === 'HU' ? 'seal-win' : act === 'KONG' ? 'seal-kong' : act === 'PONG' ? 'seal-pong' : 'seal-pass'"
          :disabled="busy"
          @click="emit('claim', act)"
        >
          {{ claimLabel(act) }}
        </button>
      </template>
    </div>
  </div>
</template>

<style scoped>
/* 悬浮听牌与印章操作按钮（绝对浮在牌河下方、手牌上方，不占固定行高） */
.floating-dock {
  position: absolute;
  left: 50%;
  bottom: 96px;
  transform: translateX(-50%);
  z-index: 15;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  flex-wrap: wrap;
  max-width: calc(100% - 32px);
  pointer-events: none;
}

.ting-tray,
.seal-actions {
  pointer-events: auto;
}

.ting-tray {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 5px 10px;
  border-radius: 14px;
  border: 1px solid rgba(46, 229, 157, 0.45);
  background: rgba(6, 20, 14, 0.85);
  backdrop-filter: blur(8px);
}

.ting-badge {
  width: 24px;
  height: 24px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: var(--accent-win);
  color: var(--text-ink);
  font-size: 12px;
  font-weight: 900;
}

.ting-tiles {
  display: flex;
  gap: 4px;
}

.seal-actions {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  flex-wrap: wrap;
}

.seal-btn {
  height: 42px;
  padding: 0 22px;
  border-radius: 999px;
  border: 1.5px solid rgba(245, 196, 105, 0.6);
  color: #fff;
  font-size: 15px;
  font-weight: 900;
  letter-spacing: 0.06em;
  cursor: pointer;
  box-shadow: 0 4px 0 rgba(0, 0, 0, 0.55), 0 8px 20px rgba(0, 0, 0, 0.45);
  transition: transform 140ms var(--ease-snappy), filter 140ms ease;
}

.seal-btn:hover:not(:disabled) {
  transform: translateY(-2px) scale(1.04);
  filter: brightness(1.08);
}

.seal-btn:active:not(:disabled) {
  transform: translateY(1px);
}

.seal-win {
  border-color: #ffe291;
  background: linear-gradient(165deg, #e83b4a 0%, #a41928 100%);
  animation: wz-win-burst 1.4s ease infinite;
}

.seal-kong {
  border-color: #ffe291;
  background: linear-gradient(165deg, #1d8a5c 0%, #0e5235 100%);
}

.seal-pong {
  border-color: #ffe291;
  background: linear-gradient(165deg, #2572c4 0%, #14437a 100%);
}

.seal-discard {
  border-color: #fff0b8;
  background: linear-gradient(180deg, #ffe291 0%, var(--accent-gold) 100%);
  color: var(--text-ink);
}

.seal-pass {
  border-color: rgba(255, 255, 255, 0.22);
  background: rgba(12, 18, 24, 0.86);
  color: var(--text-secondary);
}

@media (max-height: 820px) and (min-width: 641px) {
  .floating-dock {
    bottom: 82px;
  }
}

@media (max-width: 640px) {
  .floating-dock {
    position: static;
    transform: none;
    max-width: 100%;
    pointer-events: auto;
  }
}
</style>
