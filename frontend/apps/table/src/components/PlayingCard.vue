<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{ code: string; selected?: boolean; preview?: boolean; small?: boolean }>()

const SUITS: Record<string, { symbol: string; red: boolean }> = {
  S: { symbol: '♠', red: false },
  H: { symbol: '♥', red: true },
  C: { symbol: '♣', red: false },
  D: { symbol: '♦', red: true }
}

const ROYAL_RANKS = new Set(['A', 'K', 'Q', 'J', '2'])

const parsed = computed(() => {
  if (props.code === 'JB') {
    return { rank: '小', suit: '王', red: false, joker: true, big: false, royal: true }
  }
  if (props.code === 'JR') {
    return { rank: '大', suit: '王', red: true, joker: true, big: true, royal: true }
  }
  const suit = props.code.charAt(0)
  const rank = props.code.slice(1)
  return {
    rank,
    suit: SUITS[suit]?.symbol ?? suit,
    red: SUITS[suit]?.red ?? false,
    joker: false,
    big: false,
    royal: ROYAL_RANKS.has(rank)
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
      royal: parsed.royal,
      ten: parsed.rank === '10'
    }"
    type="button"
    :aria-label="code"
  >
    <span class="corner top">
      <b>{{ parsed.rank }}</b>
      <i>{{ parsed.suit }}</i>
    </span>
    <span class="pip" aria-hidden="true">{{ parsed.joker ? (parsed.big ? '★' : '✦') : parsed.suit }}</span>
    <span class="corner bottom" aria-hidden="true">
      <b>{{ parsed.rank }}</b>
      <i>{{ parsed.suit }}</i>
    </span>
  </button>
</template>

<style scoped>
.card {
  position: relative;
  width: 76px;
  height: 110px;
  border-radius: 10px;
  border: 1px solid rgba(35, 42, 38, 0.22);
  background: linear-gradient(166deg, #ffffff 0%, #f9f7ef 62%, #eae8dc 100%);
  color: #141b22;
  padding: 0;
  cursor: pointer;
  flex: none;
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.96),
    0 3px 0 #c6c8ba,
    0 10px 22px rgba(0, 0, 0, 0.44);
  transform: translateY(var(--lift, 0px)) rotate(var(--rot, 0deg));
  transform-origin: 50% 115%;
  transition:
    transform 150ms cubic-bezier(0.2, 0.8, 0.2, 1),
    box-shadow 150ms ease,
    border-color 150ms ease;
  overflow: hidden;
  user-select: none;
  z-index: var(--z, 1);
  -webkit-tap-highlight-color: transparent;
}

.card.red {
  color: #cf2436;
}

.card::after {
  content: '';
  position: absolute;
  inset: 3.5px;
  border-radius: 7px;
  border: 1px solid rgba(25, 34, 29, 0.06);
  pointer-events: none;
}

.card.royal::after {
  border-color: rgba(212, 163, 74, 0.24);
}

.card:hover {
  --lift: -14px;
  box-shadow:
    0 3px 0 #c6c8ba,
    0 18px 30px rgba(0, 0, 0, 0.5),
    0 0 18px rgba(245, 196, 105, 0.28);
}

.card.selected {
  --lift: -28px;
  border-color: var(--accent-gold-hi);
  box-shadow:
    0 0 0 2.5px rgba(245, 196, 105, 0.92),
    0 20px 34px rgba(0, 0, 0, 0.52),
    0 0 28px rgba(245, 196, 105, 0.45);
}

.card.preview:not(.selected) {
  --lift: -18px;
  border-color: rgba(245, 196, 105, 0.85);
  box-shadow: 0 0 0 1.5px rgba(245, 196, 105, 0.7), 0 14px 26px rgba(0, 0, 0, 0.45);
}

.corner {
  position: absolute;
  left: 6px;
  display: flex;
  flex-direction: column;
  align-items: center;
  line-height: 0.92;
}

.corner.top { top: 6px; }
.corner.bottom {
  right: 6px;
  bottom: 6px;
  left: auto;
  transform: rotate(180deg);
  opacity: 0.85;
}

.corner b { font-size: 18px; font-weight: 800; letter-spacing: -0.03em; }
.corner i { font-size: 13px; font-style: normal; margin-top: 1px; }
.card.ten .corner b { font-size: 15px; letter-spacing: -0.08em; }

.pip {
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -52%);
  font-size: 36px;
  opacity: 0.92;
}

.card.royal:not(.joker) .pip {
  width: 42px;
  height: 42px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1px solid rgba(212, 163, 74, 0.42);
  background: radial-gradient(circle, rgba(245, 196, 105, 0.16), transparent 72%);
  font-size: 28px;
}

.joker {
  background: linear-gradient(155deg, #ffffff 0%, #f1f4f8 58%, #dde3eb 100%);
  border-color: rgba(45, 58, 72, 0.35);
}

.joker .corner b { font-size: 15px; }
.joker .corner i { font-size: 11px; }
.joker .pip {
  top: 38%;
  font-size: 26px;
  color: #4d5f73;
}

.joker::before {
  content: 'JOKER';
  position: absolute;
  left: 50%;
  top: 64%;
  transform: translate(-50%, -50%);
  font-size: 9.5px;
  font-weight: 800;
  letter-spacing: 0.16em;
  color: #516276;
  opacity: 0.72;
}

.joker-big {
  background: linear-gradient(155deg, #ffffff 0%, #fff2ef 55%, #f9dad6 100%);
  border-color: rgba(207, 36, 54, 0.35);
}

.joker-big .pip {
  color: #d98216;
  text-shadow: 0 0 12px rgba(245, 196, 105, 0.55);
}

.joker-big::before {
  color: #cf2436;
  opacity: 0.82;
}

.card.small {
  width: 48px;
  height: 68px;
  border-radius: 7px;
  cursor: default;
  box-shadow: 0 2px 0 #c6c8ba, 0 5px 12px rgba(0, 0, 0, 0.36);
  transform: rotate(var(--rot, 0deg));
  animation: wz-card-deal 240ms var(--ease-snappy);
}

.card.small:hover {
  --lift: 0px;
  box-shadow: 0 2px 0 #c6c8ba, 0 5px 12px rgba(0, 0, 0, 0.36);
}

.card.small .corner { left: 4px; }
.card.small .corner.top { top: 4px; }
.card.small .corner.bottom { right: 4px; bottom: 4px; left: auto; }
.card.small .corner b { font-size: 13px; }
.card.small .corner i { font-size: 9.5px; }
.card.small.ten .corner b { font-size: 11px; }
.card.small .pip { font-size: 19px; }
.card.small.royal:not(.joker) .pip {
  width: 24px;
  height: 24px;
  font-size: 15px;
}
.card.small.joker .corner b { font-size: 11px; }
.card.small.joker .corner i { font-size: 8.5px; }
.card.small.joker .pip { font-size: 16px; }
.card.small.joker::before { font-size: 6.5px; letter-spacing: 0.1em; }

@media (max-width: 640px) {
  .card:not(.small) {
    width: 58px;
    height: 84px;
    border-radius: 8px;
  }

  .card:not(.small) .corner b { font-size: 15px; }
  .card:not(.small) .corner i { font-size: 11px; }
  .card:not(.small) .pip { font-size: 26px; }
  .card:not(.small).royal:not(.joker) .pip {
    width: 32px;
    height: 32px;
    font-size: 20px;
  }
}
</style>
