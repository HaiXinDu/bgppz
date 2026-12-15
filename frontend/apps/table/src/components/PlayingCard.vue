<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{
  code: string
  selected?: boolean
  preview?: boolean
  small?: boolean
  landlord?: boolean
  dealDelay?: number
}>()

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
      court: ['J','Q','K'].includes(parsed.rank),
      ten: parsed.rank === '10',
      'deal-anim': dealDelay !== undefined
    }"
    :style="dealDelay !== undefined ? { '--deal-delay': `${dealDelay}ms` } : undefined"
    type="button"
    :aria-label="code"
    :aria-pressed="small ? undefined : !!selected"
    :tabindex="small ? -1 : 0"
  >
    <span v-if="landlord && !small" class="landlord-ribbon" aria-hidden="true">地主</span>
    <span class="corner top">
      <b>{{ parsed.rank }}</b>
      <i>{{ parsed.suit }}</i>
    </span>
    <span v-if="['J','Q','K'].includes(parsed.rank) && !small" class="court-art" :data-rank="parsed.rank" aria-hidden="true"></span>
    <span v-else class="pip" aria-hidden="true">{{ parsed.joker ? (parsed.big ? '♛' : '✦') : parsed.suit }}</span>
    <span class="corner bottom" aria-hidden="true">
      <b>{{ parsed.rank }}</b>
      <i>{{ parsed.suit }}</i>
    </span>
  </button>
</template>

<style scoped>
.card {
  position: relative;
  width: var(--card-w, 78px);
  height: auto;
  aspect-ratio: 5 / 7;
  font-family: 'Arial', 'Microsoft YaHei', sans-serif;
  border-radius: 10px;
  border: 1px solid rgba(35, 42, 38, 0.24);
  background:
    radial-gradient(120% 80% at 20% 0%, rgba(255, 255, 255, 0.9), transparent 55%),
    linear-gradient(166deg, #ffffff 0%, #faf8f0 60%, #ebe7d8 100%);
  color: #12202c;
  padding: 0;
  cursor: pointer;
  flex: none;
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.98),
    0 3px 0 #c5c4b4,
    0 10px 22px rgba(0, 0, 0, 0.46);
  transform: translateY(var(--lift, 0px)) rotate(var(--angle, var(--rot, 0deg)));
  transform-origin: 50% 115%;
  transition:
    transform 160ms cubic-bezier(0.2, 0.85, 0.25, 1),
    box-shadow 160ms ease,
    border-color 160ms ease;
  overflow: hidden;
  user-select: none;
  z-index: var(--z, 1);
  -webkit-tap-highlight-color: transparent;
}

.card.deal-anim {
  animation: wz-hand-deal 320ms cubic-bezier(0.18, 0.85, 0.28, 1) var(--deal-delay, 0ms) backwards;
}

@keyframes wz-hand-deal {
  0% {
    opacity: 0;
    transform: translateY(-48px) scale(0.84) rotate(calc(var(--angle, var(--rot, 0deg)) - 6deg));
  }
  100% {
    opacity: 1;
    transform: translateY(var(--lift, 0px)) rotate(var(--angle, var(--rot, 0deg)));
  }
}

.card.red {
  color: #c41828;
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
  border-color: rgba(212, 163, 74, 0.34);
}

@media (hover: hover) {
  .card:hover {
    --lift: -10px;
    box-shadow: 0 3px 0 #c5c4b4, 0 20px 32px #0007, 0 0 22px #f5c46957;
  }
}

.card.selected {
  --lift: -24px;
  background-color: #fff0ad;
  background-image: linear-gradient(#fff8d3, #ffdf8a);
  border-color: var(--accent-gold-hi);
  box-shadow:
    0 0 0 2.5px rgba(245, 196, 105, 0.96),
    0 22px 36px rgba(0, 0, 0, 0.56),
    0 0 32px rgba(245, 196, 105, 0.52);
}

.card.preview:not(.selected) {
  --lift: -14px;
  border-color: rgba(245, 196, 105, 0.88);
  box-shadow: 0 0 0 1.5px rgba(245, 196, 105, 0.75), 0 16px 28px rgba(0, 0, 0, 0.48);
}

.landlord-ribbon {
  position: absolute;
  top: 6px;
  right: -18px;
  width: 54px;
  padding: 1px 0;
  transform: rotate(42deg);
  background: linear-gradient(90deg, #c8913a, #ffe3a3, #c8913a);
  color: #3d2706;
  font-size: 8.5px;
  font-weight: 900;
  letter-spacing: 0.06em;
  text-align: center;
  box-shadow: 0 2px 6px rgba(0, 0, 0, 0.25);
  pointer-events: none;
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
  top: 6px;
}

.corner.bottom {
  right: 6px;
  bottom: 6px;
  left: auto;
  transform: rotate(180deg);
  opacity: 0.85;
}

.corner b {
  font-size: clamp(20px, 1.9vw, 26px);
  font-weight: 800;
  letter-spacing: -0.03em;
}

.corner i {
  font-size: 19px;
  font-family: 'Segoe UI Symbol', 'Arial', sans-serif;
  font-style: normal;
  margin-top: 1px;
}

.card.ten .corner b {
  font-size: clamp(17px, 1.6vw, 21px);
  letter-spacing: -0.08em;
}

.pip {
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -52%);
  font-family: 'Segoe UI Symbol', 'Arial', sans-serif;
  font-size: 38px;
  opacity: 0.94;
}

.card.royal:not(.joker) .pip {
  width: 44px;
  height: 44px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1px solid rgba(212, 163, 74, 0.48);
  background: radial-gradient(circle, rgba(245, 196, 105, 0.2), transparent 72%);
  font-size: 28px;
}

.joker {
  background: linear-gradient(155deg, #ffffff 0%, #eff4fb 56%, #d9e3f0 100%);
  border-color: rgba(52, 74, 104, 0.38);
}

.joker .corner b {
  font-size: 15px;
}

.joker .corner i {
  font-size: 11px;
}

.joker .pip {
  top: 39%;
  width: 38px;
  height: 38px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1px solid rgba(77, 95, 115, 0.32);
  background: radial-gradient(circle, rgba(91, 138, 196, 0.16), transparent 74%);
  font-size: 23px;
  color: #3a526e;
}

.joker::before {
  content: 'JOKER';
  position: absolute;
  left: 50%;
  top: 68%;
  transform: translate(-50%, -50%);
  font-size: 9px;
  font-weight: 800;
  letter-spacing: 0.18em;
  color: #485e78;
  opacity: 0.78;
}

.joker-big {
  background: linear-gradient(155deg, #ffffff 0%, #fff3eb 52%, #fad7ce 100%);
  border-color: rgba(212, 66, 54, 0.42);
}

.joker-big .pip {
  border-color: rgba(217, 130, 22, 0.48);
  background: radial-gradient(circle, rgba(245, 196, 105, 0.28), transparent 74%);
  color: #d97706;
  text-shadow: 0 0 12px rgba(245, 196, 105, 0.65);
}

.joker-big::before {
  color: #cf2436;
  opacity: 0.88;
}

.card.small {
  width: 50px;
  height: 70px;
  border-radius: 7px;
  cursor: default;
  box-shadow: 0 2px 0 #c5c4b4, 0 6px 14px rgba(0, 0, 0, 0.4);
  transform: rotate(var(--rot, 0deg));
}

.card.small:hover {
  --lift: 0px;
  box-shadow: 0 2px 0 #c5c4b4, 0 6px 14px rgba(0, 0, 0, 0.4);
}

.card.small .corner {
  left: 4px;
}
.card.small .corner.top {
  top: 4px;
}
.card.small .corner.bottom {
  right: 4px;
  bottom: 4px;
  left: auto;
}
.card.small .corner b {
  font-size: 15px;
}
.card.small .corner i {
  font-size: 12px;
}
.card.small.ten .corner b {
  font-size: 11px;
}
.card.small .pip {
  font-size: 19px;
}
.card.small.royal:not(.joker) .pip {
  width: 24px;
  height: 24px;
  font-size: 15px;
}
.card.small.joker .corner b {
  font-size: 11px;
}
.card.small.joker .corner i {
  font-size: 8.5px;
}
.card.small.joker .pip {
  width: 22px;
  height: 22px;
  font-size: 14px;
}
.card.small.joker::before {
  font-size: 6.5px;
  letter-spacing: 0.1em;
}

.card.joker:not(.small) .pip {
  top: 47%;
  width: 55%;
  height: auto;
  aspect-ratio: 1;
  min-height: 0;
  line-height: 0;
  overflow: hidden;
  border-color: #c59440;
  background: #142741 url('../assets/mascot-joker-black.webp') center / cover no-repeat;
  color: transparent;
  text-shadow: none;
}
.card.joker-big:not(.small) .pip {
  background-color: #771921;
  background-image: url('../assets/mascot-joker-red.webp');
}
.card.joker:not(.small)::before { top: 76%; }
.card:not(.small):not(:last-child):not(.joker) .pip { opacity: .17; }
.card.joker:not(.small):not(:last-child) .pip {
  width: 39%;
  left: 26%;
  top: 52%;
}
.card.joker:not(.small):not(:last-child)::before {
  left: 26%;
  font-size: 8px;
  letter-spacing: .03em;
}
.card:focus-visible { outline-offset: -3px; outline-color: #b57a1b; }
@container (max-width: 660px) {
  .card:not(.small) { border-radius: 6px; --angle: 0deg; }
  .card.selected { --lift: -15px; }
  .card.preview:not(.selected) { --lift: -9px; }
  .corner.top { top: 4px; left: 3px; }
  .corner.bottom { bottom: 4px; right: 3px; }
  .corner b { font-size: 17px; }
  .corner i { font-size: 14px; }
  .card.ten .corner b { font-size: 14px; }
  .joker .corner b, .joker .corner i { font-size: 12px; }
  .card .pip { font-size: 22px; }
  .card.royal:not(.joker) .pip { width: 25px; height: 25px; font-size: 18px; }
  .card.joker:not(.small) .pip { width: 43%; }
  .card.joker:not(.small)::before { content: none; }
  .card.joker:not(.small):not(:last-child) .pip { top: 61%; }
  .landlord-ribbon { top: 4px; font-size: 7px; }
}
@media (max-width: 860px), (max-height: 560px) {
  .bottom-flip.small .corner.bottom, .bottom-flip.small .pip { visibility: hidden; }
  .card.bottom-flip.small .corner.top { inset: 0; justify-content: center; }
  .bottom-flip.small .corner.top b { font-size: 16px; }
  .bottom-flip.small .corner.top i { font-size: 13px; }
  .bottom-flip.joker.small::before { display: none; }
  .card.small { width: 40px; height: 56px; border-radius: 5px; }
  .card.small .corner.top { top: 3px; left: 3px; }
  .card.small .corner.bottom { bottom: 3px; right: 3px; }
  .card.small .corner b { font-size: 13px; }
  .card.small .corner i { font-size: 9px; }
  .card.small .pip { font-size: 15px; }
  .card.small.royal:not(.joker) .pip { width: 19px; height: 19px; font-size: 13px; }
}
.card:not(.small) { border-color:#bb995d; }
.card:not(.small)::after {
  border-color:#b0914240;
  background:repeating-radial-gradient(ellipse at 50% 110%,transparent 0 5px,#ca984012 5px 6px);
}
.card.selected { border-color:#efac28; }
.court-art {
  position:absolute; width:41%; left:4%; top:51%; aspect-ratio:1;
  background:url('../assets/mascot-cast.webp') var(--face,0%) 0 / 400% 400% no-repeat;
  border:1px solid #c49340; border-radius:42% 42% 9% 9%;
}
.court-art[data-rank="Q"] { --face:33.3333%; }
.court-art[data-rank="K"] { --face:100%; }
.card:last-child .court-art { width:58%; left:21%; top:32%; }
.card.preview { outline:2px solid #ffdb79; outline-offset:-2px; }

@container (max-width:660px) {
  .court-art { top:47%; width:35%; }
  .card:last-child .court-art { width:46%; left:27%; top:36%; }
}
</style>
