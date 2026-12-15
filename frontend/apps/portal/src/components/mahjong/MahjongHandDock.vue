<script setup lang="ts">
import type { HandEntry, SeatView } from '../../composables/mahjong/types'
import MahjongMeldGroup from './MahjongMeldGroup.vue'
import MahjongSeatPlaque from './MahjongSeatPlaque.vue'
import MahjongTile from './MahjongTile.vue'

defineProps<{
  seat: SeatView | null
  wind: string
  isDealer: boolean
  active: boolean
  isMyTurn: boolean
  busy: boolean
  selectedIndex: number | null
  activeHighlightTile: string | null
  entries: HandEntry[]
}>()

const emit = defineEmits<{
  'tile-click': [idx: number, code: string]
  'hover-tile': [code: string | null]
}>()
</script>

<template>
  <div class="my-seat-dock">
    <div class="my-plaque-col">
      <MahjongSeatPlaque
        :seat="seat"
        :wind="wind"
        :is-dealer="isDealer"
        :active="active"
      />
    </div>

    <div class="my-hand-rack">
      <MahjongTile
        v-for="entry in entries"
        :key="`${entry.idx}-${entry.code}`"
        :code="entry.code"
        size="hand"
        :interactive="isMyTurn && !busy"
        :selected="selectedIndex === entry.idx"
        :drawn="entry.isDrawn"
        :highlighted="activeHighlightTile === entry.code"
        :disabled="!isMyTurn || busy"
        @click="emit('tile-click', entry.idx, entry.code)"
        @hover="emit('hover-tile', $event)"
      />
    </div>

    <MahjongMeldGroup
      v-if="seat?.melds.length"
      :melds="seat.melds"
      :hovered-tile="activeHighlightTile"
      compact
      @hover-tile="emit('hover-tile', $event)"
    />
  </div>
</template>

<style scoped>
/* 自家前排手牌台（同一水平行） */
.my-seat-dock {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  gap: 14px;
  flex-wrap: nowrap;
  padding-top: 2px;
}

.my-plaque-col {
  flex: none;
  padding-bottom: 6px;
}

.my-hand-rack {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  gap: 4px;
  padding: 18px 6px 2px;
  overflow-x: auto;
}

@media (max-height: 820px) and (min-width: 641px) {
  .my-hand-rack {
    padding: 12px 4px 2px;
    gap: 4px;
  }
}

@media (max-width: 980px) {
  .my-seat-dock {
    flex-wrap: wrap;
  }
}
</style>
