<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{ code: string; selected?: boolean; preview?: boolean; small?: boolean }>()

const SUITS: Record<string, { symbol: string; red: boolean }> = {
  S: { symbol: '♠', red: false },
  H: { symbol: '♥', red: true },
  C: { symbol: '♣', red: false },
  D: { symbol: '♦', red: true }
}

const parsed = computed(() => {
  if (props.code === 'JB') {
    return { rank: '小', suit: '王', red: false, joker: true, big: false }
  }
  if (props.code === 'JR') {
    return { rank: '大', suit: '王', red: true, joker: true, big: true }
  }
  const suit = props.code.charAt(0)
  const rank = props.code.slice(1)
  return {
    rank,
    suit: SUITS[suit]?.symbol ?? suit,
    red: SUITS[suit]?.red ?? false,
    joker: false,
    big: false
  }
})
</script>

<template>
  <button
    class="card"
    :class="{
      selected,
      preview,
      small,
      red: parsed.red,
      joker: parsed.joker,
      'joker-big': parsed.big,
      ten: parsed.rank === '10'
    }"
    type="button"
    :aria-label="code"
  >
    <span class="corner top">
      <b>{{ parsed.rank }}</b>
      <i>{{ parsed.suit }}</i>
    </span>
    <span class="pip" aria-hidden="true">{{ parsed.joker ? '★' : parsed.suit }}</span>
    <span class="corner bottom" aria-hidden="true">
      <b>{{ parsed.rank }}</b>
      <i>{{ parsed.suit }}</i>
    </span>
  </button>
</template>

<style scoped>
.card {
  position: relative;
  width: 64px;
  height: 90px;
  border-radius: 8px;
  border: 1px solid rgba(120, 100, 64, 0.35);
  background: linear-gradient(155deg, #ffffff 0%, #fffdf7 55%, #f3ecdc 100%);
  color: #191d24;
  padding: 0;
  cursor: pointer;
  flex: none;
  box-shadow:
    0 1px 0 rgba(255, 255, 255, 0.95) inset,
    0 6px 14px rgba(0, 0, 0, 0.32);
  transform: translateY(var(--lift, 0px)) rotate(var(--rot, 0deg));
  transform-origin: 50% 115%;
  transition:
    transform 0.16s cubic-bezier(0.2, 0.8, 0.3, 1),
    box-shadow 0.16s ease,
    border-color 0.16s ease;
  overflow: hidden;
  font-family: 'Segoe UI', 'PingFang SC', system-ui, sans-serif;
  user-select: none;
  z-index: var(--z, 1);
  -webkit-tap-highlight-color: transparent;
}

.card.red {
  color: #c62f2a;
}

.card::after {
  content: '';
  position: absolute;
  inset: 3px;
  border-radius: 5px;
  border: 1px solid rgba(27, 32, 40, 0.06);
  pointer-events: none;
}

.card:hover {
  --lift: -12px;
  box-shadow: 0 16px 26px rgba(0, 0, 0, 0.4), 0 0 14px rgba(230, 181, 102, 0.18);
}

.card.selected {
  --lift: -26px;
  border-color: #e8b969;
  box-shadow:
    0 0 0 2px rgba(232, 185, 105, 0.75),
    0 18px 28px rgba(0, 0, 0, 0.45),
    0 0 24px rgba(232, 185, 105, 0.35);
}

.card.preview:not(.selected) {
  --lift: -16px;
  border-color: rgba(232, 185, 105, 0.85);
  filter: brightness(1.04);
  box-shadow:
    0 0 0 1px rgba(232, 185, 105, 0.6),
    0 14px 24px rgba(0, 0, 0, 0.42);
}

.card:focus-visible {
  outline: 2px solid #e8b969;
  outline-offset: 2px;
}

.corner {
  position: absolute;
  left: 6px;
  display: flex;
  flex-direction: column;
  align-items: center;
  line-height: 0.92;
}

.corner.top {
  top: 5px;
}

.corner.bottom {
  right: 6px;
  bottom: 5px;
  left: auto;
  transform: rotate(180deg);
  opacity: 0.85;
}

.corner b {
  font-size: 16px;
  font-weight: 800;
  letter-spacing: -0.03em;
}

.corner i {
  font-size: 12px;
  font-style: normal;
  margin-top: 1px;
}

.card.ten .corner b {
  font-size: 13px;
  letter-spacing: -0.08em;
}

.pip {
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -52%);
  font-size: 30px;
  opacity: 0.9;
  text-shadow: 0 1px 0 rgba(255, 255, 255, 0.8);
}

.joker .corner b {
  font-size: 14px;
}

.joker .corner i {
  font-size: 10px;
}

.joker .pip {
  display: none;
}

.joker::before {
  content: 'JOKER';
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -50%) rotate(-90deg);
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.22em;
  opacity: 0.42;
}

.joker-big {
  background: linear-gradient(155deg, #ffffff 0%, #fff6f1 55%, #f7e2d7 100%);
}

.joker-big::before {
  color: #c62f2a;
}

.card.small {
  width: 42px;
  height: 60px;
  border-radius: 6px;
  cursor: default;
  box-shadow: 0 4px 10px rgba(0, 0, 0, 0.3);
  transform: rotate(var(--rot, 0deg));
}

.card.small:hover {
  --lift: 0px;
  box-shadow: 0 4px 10px rgba(0, 0, 0, 0.3);
}

.card.small .corner {
  left: 4px;
}
.card.small .corner.top {
  top: 3px;
}
.card.small .corner.bottom {
  right: 4px;
  bottom: 3px;
  left: auto;
}
.card.small .corner b {
  font-size: 12px;
}
.card.small .corner i {
  font-size: 9px;
}
.card.small.ten .corner b {
  font-size: 10px;
}
.card.small .pip {
  font-size: 17px;
}
.card.small.joker .corner b {
  font-size: 11px;
}
.card.small.joker .corner i {
  font-size: 8px;
}
.card.small.joker::before {
  font-size: 7px;
  letter-spacing: 0.12em;
}
</style>
