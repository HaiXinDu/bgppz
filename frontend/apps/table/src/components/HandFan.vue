<script setup lang="ts">
import { computed, toRef } from 'vue'
import PlayingCard from './PlayingCard.vue'
import { useCardSelection } from '../composables/useCardSelection'
import { canBeatPlay, cardFanStyle, evaluateSelection } from '../utils/tableHelpers'

const props = defineProps<{
  hand: string[]
  selected: string[]
  phase: string
  isLandlord?: boolean
  dealWave?: number
  canActNow?: boolean
  canPlaySelected?: boolean
  hasLastPlay?: boolean
  lastPlay: string[]
}>()

const handRef = toRef(props, 'hand')
const { preview, proposed, isDragPreview, onCardPointerDown, onCardClick, clearSelection } = useCardSelection(handRef)

const detected = computed(() => evaluateSelection(proposed.value))
const valid = computed(() => preview.value.length ? canBeatPlay(proposed.value, props.lastPlay) : props.canPlaySelected)

const emptyText = computed(() => {
  if (props.phase === 'WAITING') return '准备后开始对局'
  if (props.phase === 'BIDDING') return '发牌完成，等待叫地主'
  if (props.phase === 'SETTLE') return '本局你的牌已出完'
  return '等待发牌…'
})
</script>

<template>
  <div class="hand-area" :class="{ blocked: preview.length && !valid }" @click.self="clearSelection" @contextmenu.prevent="clearSelection">
    <transition name="combo-pop">
      <div
        v-if="proposed.length > 0 && phase === 'PLAYING'"
        class="combo-preview"
        :class="[
          detected ? `is-${detected.special}` : 'is-invalid',
          { 'is-ready': !!valid, 'is-blocked': !!detected && !valid && !!hasLastPlay }
        ]"
        aria-live="polite"
      >
        <span class="combo-count tabular">{{ canActNow ? '已选' : '预选' }} {{ proposed.length }} 张</span>
        <b v-if="detected" class="combo-name">
          {{ detected.label }}
        </b>
        <span v-else class="combo-invalid">暂未成牌型</span>
        <span v-if="detected && valid" class="combo-status ready">
          {{ canActNow ? '可出牌' : '轮到你可出' }}
        </span>
        <span v-else-if="detected && !valid && hasLastPlay" class="combo-status blocked">
          {{ canActNow ? '压不过上家' : '暂压不过当前牌' }}
        </span>
      </div>
    </transition>

    <div
      v-if="hand.length"
      :key="dealWave ?? 0"
      class="hand"
      :class="{ 'long-hand': hand.length > 11 }"
      :style="{ '--count': hand.length, '--half': Math.ceil(hand.length / 2) }"
    >
      <PlayingCard
        v-for="(code, index) in hand"
        :key="code"
        :data-card-index="index"
        :code="code"
        :selected="selected.includes(code)"
        :preview="isDragPreview(index)"
        :landlord="isLandlord && index === hand.length - 1"
        :deal-delay="dealWave ? index * 24 : undefined"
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
  position: relative;
  grid-area: hand;
  min-width: 0;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  padding: 58px 12px 10px;
  container-type: inline-size;
}

.combo-preview {
  position: absolute;
  top: 0;
  left: 50%;
  transform: translateX(-50%);
  z-index: 25;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 4px 12px;
  border-radius: 999px;
  border: 1px solid rgba(245, 196, 105, 0.45);
  background: rgba(9, 18, 15, 0.88);
  backdrop-filter: blur(8px);
  font-size: 12px;
  white-space: nowrap;
  pointer-events: none;
  box-shadow: 0 6px 18px rgba(0, 0, 0, 0.4);
}

.combo-count {
  color: var(--text-secondary);
  font-weight: 600;
}

.combo-name {
  color: var(--accent-gold-hi);
  font-weight: 800;
}

.combo-invalid {
  color: var(--text-muted);
  font-size: 11.5px;
}

.combo-status {
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 10.5px;
  font-weight: 700;
}

.combo-status.ready {
  background: rgba(46, 229, 157, 0.16);
  border: 1px solid rgba(46, 229, 157, 0.45);
  color: #8bf3c3;
}

.combo-status.blocked {
  background: rgba(255, 180, 84, 0.14);
  border: 1px solid rgba(255, 180, 84, 0.4);
  color: #ffd18c;
}

.combo-preview.is-bomb,
.combo-preview.is-rocket {
  border-color: rgba(255, 102, 92, 0.85);
  background: linear-gradient(90deg, rgba(110, 20, 26, 0.92), rgba(40, 12, 16, 0.92));
  box-shadow: 0 0 22px rgba(255, 93, 108, 0.42), 0 6px 18px rgba(0, 0, 0, 0.45);
}

.combo-preview.is-bomb .combo-name,
.combo-preview.is-rocket .combo-name {
  color: #ffd88a;
}

.combo-preview.is-plane,
.combo-preview.is-straight {
  border-color: rgba(46, 229, 157, 0.55);
  box-shadow: 0 0 18px rgba(46, 229, 157, 0.24), 0 6px 18px rgba(0, 0, 0, 0.4);
}

/* 除末张牌保留全宽，其余牌平分空间，避免固定负边距遮掉牌角。 */
.hand {
  --columns: var(--count);
  --card-w: clamp(72px, 6.7vw, 96px);
  --step: clamp(32px, 3.35vw, 50px);
  width: min(100%, calc((var(--columns) - 1) * var(--step) + var(--card-w)));
  display: grid;
  grid-template-columns: repeat(max(1, var(--columns) - 1), minmax(0, 1fr)) var(--card-w);
  touch-action: none;
}

.hand:has(> :only-child) { grid-template-columns: var(--card-w); }

@media (min-width: 861px) and (max-height: 760px) {
  .hand { --card-w: 76px; }
}
@media (max-width: 860px) {
  .hand-area { padding: 43px 4px 5px; }
  .combo-preview { gap: 5px; padding: 3px 8px; font-size: 11px; }
}
@container (max-width: 660px) {
  .hand { --card-w: 62px; --step: 36px; }
}
@container (max-width: 540px) {
  .hand { --card-w: clamp(48px, 16cqw, 62px); --step: 38px; }
  .long-hand {
    --columns: var(--half);
    grid-template-rows: calc(var(--card-w) * 1.06) auto;
  }
}

.hand-empty {
  width: 100%;
  padding: 18px 14px;
  border-radius: var(--radius-md);
  border: 1px dashed rgba(245, 196, 105, 0.18);
  background: rgba(5, 14, 10, 0.25);
  text-align: center;
  color: var(--text-secondary);
  font-size: 13px;
}

.hand-empty p {
  margin: 0;
}

.combo-pop-enter-active,
.combo-pop-leave-active {
  transition: opacity 150ms ease, transform 160ms var(--ease-snappy);
}
.combo-pop-enter-from,
.combo-pop-leave-to {
  opacity: 0;
  transform: translate(-50%, 6px) scale(0.92);
}
@media (max-width: 540px) and (max-height: 760px) {
  .hand-area { padding: 36px 4px 3px; }
  .hand { --card-w: 48px; }
  .combo-preview { padding-block: 1px; }
}
.hand-area.blocked :deep(.card.preview) { outline-color:#e95a40; }
</style>
