<script setup lang="ts">
import { computed, toRef } from 'vue'
import PlayingCard from './PlayingCard.vue'
import { useCardSelection } from '../composables/useCardSelection'
import { cardFanStyle } from '../utils/tableHelpers'

const props = defineProps<{
  hand: string[]
  selected: string[]
  phase: string
  waitingText: string
}>()

const handRef = toRef(props, 'hand')
const { isDragPreview, onCardPointerDown, onCardClick, clearSelection } = useCardSelection(handRef)

const emptyText = computed(() => {
  if (props.phase === 'WAITING') return props.waitingText
  if (props.phase === 'BIDDING') return '发牌完成，等待叫地主'
  if (props.phase === 'SETTLE') return '本局你的牌已出完'
  return '等待发牌…'
})
</script>

<template>
  <div class="hand-area" @click.self="clearSelection" @contextmenu.prevent="clearSelection">
    <div v-if="hand.length" class="hand">
      <PlayingCard
        v-for="(code, index) in hand"
        :key="code"
        :data-card-index="index"
        :code="code"
        :selected="selected.includes(code)"
        :preview="isDragPreview(index)"
        :style="cardFanStyle(index, hand.length)"
        @pointerdown="onCardPointerDown(index, $event)"
        @click="onCardClick(code)"
      />
    </div>
    <div v-else class="hand-empty">
      <p>{{ emptyText }}</p>
    </div>
  </div>
</template>

<style scoped>
.hand-area {
  grid-area: hand;
  min-height: 152px;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  padding: 36px 14px 8px;
  overflow-x: auto;
}

.hand {
  display: inline-flex;
  align-items: flex-end;
  justify-content: center;
  padding-left: 26px;
}

.hand :deep(.card) {
  margin-left: calc(var(--overlap, 34px) * -1);
}

.hand :deep(.card:first-child) {
  margin-left: 0;
}

.hand-empty {
  width: 100%;
  padding: 28px 16px;
  border-radius: var(--radius-md);
  border: 1px dashed rgba(255, 255, 255, 0.14);
  text-align: center;
  color: var(--text-secondary);
  font-size: 13px;
}

.hand-empty p {
  margin: 0;
}
</style>
