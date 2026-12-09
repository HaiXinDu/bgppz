<script setup lang="ts">
import MahjongTile from './MahjongTile.vue'

export interface MeldItem {
  type: string
  tile: string
  fromSeat: number
}

withDefaults(
  defineProps<{
    melds: MeldItem[]
    hoveredTile?: string | null
    compact?: boolean
  }>(),
  {
    hoveredTile: null,
    compact: false
  }
)

const emit = defineEmits<{
  hoverTile: [code: string | null]
}>()

function meldLabel(type: string): string {
  switch (type) {
    case 'PONG': return '碰'
    case 'CONCEALED_KONG': return '暗杠'
    case 'ADD_KONG': return '补杠'
    case 'EXPOSED_KONG': return '明杠'
    default: return type
  }
}

function meldTiles(m: MeldItem): string[] {
  if (m.type === 'CONCEALED_KONG') {
    return ['BACK', m.tile, m.tile, 'BACK']
  }
  if (m.type === 'EXPOSED_KONG' || m.type === 'ADD_KONG') {
    return [m.tile, m.tile, m.tile, m.tile]
  }
  return [m.tile, m.tile, m.tile]
}
</script>

<template>
  <div v-if="melds.length" class="meld-strip" :class="{ compact }">
    <div v-for="(m, idx) in melds" :key="idx" class="meld-cluster">
      <div class="meld-tiles">
        <MahjongTile
          v-for="(t, tIdx) in meldTiles(m)"
          :key="`${idx}-${tIdx}`"
          :code="t"
          size="meld"
          :highlighted="t !== 'BACK' && hoveredTile === t"
          @hover="emit('hoverTile', $event)"
        />
      </div>
      <span class="meld-badge">{{ meldLabel(m.type) }}</span>
    </div>
  </div>
</template>

<style scoped>
.meld-strip {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.meld-cluster {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 3px 5px 4px;
  border-radius: 8px;
  background: rgba(3, 12, 8, 0.42);
  border: 1px solid rgba(245, 196, 105, 0.16);
}

.meld-tiles {
  display: inline-flex;
  gap: 2px;
}

.meld-badge {
  position: absolute;
  bottom: -7px;
  right: 4px;
  padding: 0 5px;
  border-radius: 99px;
  background: #0d1d16;
  border: 1px solid rgba(245, 196, 105, 0.35);
  color: var(--accent-gold-hi);
  font-size: 9.5px;
  font-weight: 700;
  line-height: 1.4;
}
</style>
