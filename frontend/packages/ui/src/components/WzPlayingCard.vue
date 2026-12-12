<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{
    code: string
    size?: 'sm' | 'md' | 'lg'
    highlight?: boolean
    highlightTone?: 'gold' | 'win'
    badge?: string
  }>(),
  {
    size: 'md',
    highlight: false,
    highlightTone: 'gold',
    badge: ''
  }
)

const SUITS: Record<string, { symbol: string; red: boolean }> = {
  S: { symbol: '♠', red: false },
  H: { symbol: '♥', red: true },
  D: { symbol: '♦', red: true },
  C: { symbol: '♣', red: false }
}

const ROYAL_RANKS = new Set(['A', 'K', 'Q', 'J'])

const parsed = computed(() => {
  if (!props.code || props.code === 'BACK') {
    return { back: true, rank: '', suit: '', red: false, royal: false, ten: false }
  }
  const suitCode = props.code.slice(0, 1)
  const rawRank = props.code.slice(1)
  const rank = rawRank === 'T' ? '10' : rawRank
  const info = SUITS[suitCode] ?? { symbol: suitCode, red: false }
  return {
    back: false,
    rank,
    suit: info.symbol,
    red: info.red,
    royal: ROYAL_RANKS.has(rank),
    ten: rank === '10'
  }
})
</script>

<template>
  <div
    class="wz-pcard"
    :class="[
      `wz-pcard--${size}`,
      {
        'is-back': parsed.back,
        'is-red': parsed.red,
        'is-royal': parsed.royal,
        'is-ten': parsed.ten,
        'is-hi': highlight,
        'is-hi-win': highlight && highlightTone === 'win',
        'is-third': !!badge
      }
    ]"
    :aria-label="parsed.back ? '暗牌' : code"
  >
    <template v-if="parsed.back">
      <div class="wz-pcard-pattern"></div>
      <span class="wz-pcard-emblem">♠</span>
    </template>
    <template v-else>
      <span class="wz-pcard-corner">{{ parsed.rank }}<small>{{ parsed.suit }}</small></span>
      <span class="wz-pcard-center" :class="{ royal: parsed.royal }">
        <i>{{ parsed.suit }}</i>
      </span>
      <span class="wz-pcard-corner bottom">{{ parsed.rank }}<small>{{ parsed.suit }}</small></span>
      <span v-if="badge" class="wz-pcard-badge">{{ badge }}</span>
    </template>
  </div>
</template>

<style scoped>
.wz-pcard {
  position: relative;
  display: inline-flex;
  flex-direction: column;
  justify-content: space-between;
  padding: 5px 6px;
  border-radius: 10px;
  border: 1px solid rgba(35, 42, 38, 0.2);
  background: linear-gradient(168deg, #ffffff 0%, #f9f7ef 62%, #eae8dc 100%);
  color: #141b22;
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.95),
    0 3px 0 #c6c8ba,
    0 12px 24px rgba(0, 0, 0, 0.45);
  user-select: none;
  animation: wz-deal-in 300ms var(--ease-snappy) both;
}

.wz-pcard::before {
  content: '';
  position: absolute;
  inset: 3px;
  border-radius: 7px;
  border: 1px solid rgba(25, 34, 29, 0.06);
  pointer-events: none;
}

.wz-pcard--sm {
  width: 54px;
  height: 78px;
  border-radius: 8px;
  padding: 4px 5px;
}

.wz-pcard--md {
  width: 72px;
  height: 104px;
}

.wz-pcard--lg {
  width: 84px;
  height: 120px;
  padding: 7px 8px;
}

.wz-pcard.is-red {
  color: #cf2436;
}

.wz-pcard.is-back {
  border-color: rgba(245, 196, 105, 0.48);
  background: radial-gradient(circle at 50% 42%, #1d4a38 0%, #0d261c 75%, #081812 100%);
  color: var(--accent-gold-hi);
  display: grid;
  place-items: center;
  box-shadow:
    inset 0 1px 0 rgba(245, 196, 105, 0.25),
    0 3px 0 #07140f,
    0 12px 22px rgba(0, 0, 0, 0.48);
}

.wz-pcard.is-back::before {
  display: none;
}

.wz-pcard-pattern {
  position: absolute;
  inset: 5px;
  border-radius: 6px;
  border: 1px solid rgba(245, 196, 105, 0.34);
  background:
    repeating-linear-gradient(45deg, rgba(245, 196, 105, 0.11) 0 3px, transparent 3px 7px),
    repeating-linear-gradient(-45deg, rgba(245, 196, 105, 0.11) 0 3px, transparent 3px 7px);
}

.wz-pcard-emblem {
  position: relative;
  width: 28px;
  height: 36px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1px solid rgba(245, 196, 105, 0.45);
  background: rgba(8, 22, 16, 0.85);
  font-size: 16px;
  text-shadow: 0 0 10px rgba(245, 196, 105, 0.45);
}

.wz-pcard-corner {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  align-self: flex-start;
  font-size: 15px;
  font-weight: 800;
  line-height: 0.94;
  letter-spacing: -0.04em;
}

.wz-pcard.is-ten .wz-pcard-corner {
  font-size: 13.5px;
  letter-spacing: -0.08em;
}

.wz-pcard--sm .wz-pcard-corner {
  font-size: 12px;
}

.wz-pcard--sm.is-ten .wz-pcard-corner {
  font-size: 10.5px;
}

.wz-pcard-corner small {
  font-size: 11px;
  margin-top: 1px;
}

.wz-pcard--sm .wz-pcard-corner small {
  font-size: 9px;
}

.wz-pcard-corner.bottom {
  align-self: flex-end;
  transform: rotate(180deg);
}

.wz-pcard-center {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  pointer-events: none;
}

.wz-pcard-center i {
  font-style: normal;
  font-size: 28px;
  line-height: 1;
  opacity: 0.92;
}

.wz-pcard-center.royal i {
  width: 36px;
  height: 36px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1px solid rgba(212, 163, 74, 0.45);
  background: radial-gradient(circle, rgba(245, 196, 105, 0.16), transparent 72%);
  font-size: 22px;
}

.wz-pcard--sm .wz-pcard-center i {
  font-size: 20px;
}

.wz-pcard--sm .wz-pcard-center.royal i {
  width: 26px;
  height: 26px;
  font-size: 16px;
}

.wz-pcard--lg .wz-pcard-center i {
  font-size: 32px;
}

.wz-pcard.is-royal::before {
  border-color: rgba(212, 163, 74, 0.24);
}

.wz-pcard.is-hi {
  border-color: var(--accent-gold);
  box-shadow:
    0 3px 0 #c79a44,
    0 0 0 2px rgba(245, 196, 105, 0.72),
    0 14px 28px rgba(245, 196, 105, 0.34);
  transform: translateY(-6px);
  transition: transform var(--dur-base) var(--ease-snappy), box-shadow var(--dur-base) ease;
}

.wz-pcard.is-hi-win {
  border-color: var(--accent-win);
  box-shadow:
    0 3px 0 #269c6d,
    0 0 0 2px rgba(46, 229, 157, 0.65),
    0 14px 28px rgba(46, 229, 157, 0.28);
}

.wz-pcard.is-third {
  border-color: rgba(245, 196, 105, 0.75);
}

.wz-pcard-badge {
  position: absolute;
  top: -7px;
  right: -6px;
  z-index: 2;
  padding: 1px 6px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--accent-gold);
  background: var(--bg-canvas);
  color: var(--accent-gold-hi);
  font-size: 10px;
  font-weight: 800;
  box-shadow: 0 3px 8px rgba(0, 0, 0, 0.5);
  animation: wz-reveal-pop 320ms var(--ease-snappy) both;
}

@media (max-width: 600px) {
  .wz-pcard--md {
    width: 60px;
    height: 86px;
  }

  .wz-pcard--lg {
    width: 68px;
    height: 98px;
  }

  .wz-pcard--sm {
    width: 48px;
    height: 68px;
  }
}
</style>
