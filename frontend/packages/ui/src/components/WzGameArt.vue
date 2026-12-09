<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{
  category?: string
  code?: string
}>()

const kind = computed(() => {
  const c = (props.category || props.code || '').toUpperCase()
  if (c.includes('SLOT')) return 'SLOT'
  if (c.includes('LOTTERY')) return 'LOTTERY'
  if (c.includes('ROULETTE')) return 'ROULETTE'
  if (c.includes('MAHJONG')) return 'MAHJONG'
  if (c.includes('BLACKJACK')) return 'BLACKJACK'
  if (c.includes('BACCARAT')) return 'BACCARAT'
  if (c.includes('HOLDEM')) return 'HOLDEM'
  return 'DDZZ'
})
</script>

<template>
  <div class="wz-art" :class="`art-${kind.toLowerCase()}`" aria-hidden="true">
    <div class="art-glow"></div>

    <div v-if="kind === 'SLOT'" class="art-stage slot-stage">
      <div class="reel-col">7</div>
      <div class="reel-col mid">7</div>
      <div class="reel-col">7</div>
    </div>

    <div v-else-if="kind === 'LOTTERY'" class="art-stage lottery-stage">
      <span class="orb red a">07</span>
      <span class="orb red b">19</span>
      <span class="orb blue">08</span>
    </div>

    <div v-else-if="kind === 'ROULETTE'" class="art-stage roulette-stage">
      <svg viewBox="0 0 80 80" class="wheel-mini">
        <circle cx="40" cy="40" r="32" fill="none" stroke="rgba(245,196,105,0.45)" stroke-width="4" />
        <circle cx="40" cy="40" r="22" fill="none" stroke="rgba(46,229,157,0.5)" stroke-width="6" stroke-dasharray="12 10" />
        <circle cx="40" cy="40" r="22" fill="none" stroke="rgba(255,93,108,0.55)" stroke-width="6" stroke-dasharray="10 12" stroke-dashoffset="6" />
        <circle cx="40" cy="40" r="9" fill="#0e141b" stroke="#ffe3a6" stroke-width="2" />
      </svg>
    </div>

    <div v-else-if="kind === 'MAHJONG'" class="art-stage mj-stage">
      <div class="tile back"></div>
      <div class="tile front"><span>發</span></div>
      <div class="tile side"><span>萬</span></div>
    </div>

    <div v-else-if="kind === 'BLACKJACK'" class="art-stage bj-stage">
      <div class="mini-pcard left"><b>A</b><span>♠</span></div>
      <div class="mini-pcard right red"><b>K</b><span>♥</span></div>
      <span class="bj-pill">21</span>
    </div>

    <div v-else-if="kind === 'BACCARAT'" class="art-stage bacc-stage">
      <div class="half player"><span>闲</span><small>9</small></div>
      <div class="vs-line"></div>
      <div class="half banker"><span>庄</span><small>8</small></div>
    </div>

    <div v-else-if="kind === 'HOLDEM'" class="art-stage holdem-stage">
      <div class="chip-stack">
        <span class="chip-disc a"></span>
        <span class="chip-disc b"></span>
        <span class="chip-disc c"></span>
      </div>
      <div class="mini-pcard right"><b>A</b><span>♠</span></div>
    </div>

    <div v-else class="art-stage ddz-stage">
      <div class="mini-pcard left"><b>2</b><span>♠</span></div>
      <div class="mini-pcard right red"><b>王</b><span>★</span></div>
    </div>
  </div>
</template>

<style scoped>
.wz-art {
  position: relative;
  width: 100%;
  height: 112px;
  overflow: hidden;
  border-radius: var(--radius-md);
  background: linear-gradient(155deg, rgba(20, 29, 39, 0.92), rgba(10, 15, 21, 0.98));
  display: grid;
  place-items: center;
}

.art-glow {
  position: absolute;
  inset: -20%;
  opacity: 0.45;
  pointer-events: none;
  background: radial-gradient(circle at 50% 40%, rgba(245, 196, 105, 0.28), transparent 62%);
}

.art-slot .art-glow { background: radial-gradient(circle at 50% 45%, rgba(245, 196, 105, 0.34), transparent 62%); }
.art-lottery .art-glow { background: radial-gradient(circle at 50% 45%, rgba(91, 184, 255, 0.3), transparent 62%); }
.art-roulette .art-glow { background: radial-gradient(circle at 50% 45%, rgba(46, 229, 157, 0.28), transparent 62%); }
.art-mahjong .art-glow { background: radial-gradient(circle at 50% 45%, rgba(46, 229, 157, 0.32), transparent 62%); }
.art-blackjack .art-glow { background: radial-gradient(circle at 50% 45%, rgba(245, 196, 105, 0.28), transparent 62%); }
.art-baccarat .art-glow { background: radial-gradient(circle at 50% 45%, rgba(255, 93, 108, 0.24), transparent 62%); }
.art-holdem .art-glow { background: radial-gradient(circle at 50% 45%, rgba(245, 196, 105, 0.26), transparent 62%); }

.art-stage {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

.slot-stage { gap: 6px; }
.reel-col {
  width: 34px;
  height: 48px;
  display: grid;
  place-items: center;
  border-radius: 7px;
  border: 1px solid rgba(245, 196, 105, 0.35);
  background: linear-gradient(180deg, #1b2530, #0d131a);
  color: var(--accent-gold-hi);
  font-size: 20px;
  font-weight: 800;
  box-shadow: 0 6px 14px rgba(0, 0, 0, 0.4);
}
.reel-col.mid {
  height: 54px;
  border-color: var(--accent-gold);
  box-shadow: 0 0 18px rgba(245, 196, 105, 0.28);
}

.lottery-stage { gap: 0; }
.orb {
  width: 36px;
  height: 36px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  font-size: 12px;
  font-weight: 800;
  color: #fff;
  box-shadow: 0 8px 18px rgba(0, 0, 0, 0.45);
}
.orb.red.a { background: radial-gradient(circle at 30% 30%, #ff7d8a, #be2434); transform: translateX(6px); }
.orb.red.b { background: radial-gradient(circle at 30% 30%, #ff7d8a, #be2434); transform: translateY(-6px); z-index: 2; }
.orb.blue { background: radial-gradient(circle at 30% 30%, #74c7ff, #1f6db8); transform: translateX(-6px); }

.wheel-mini { width: 72px; height: 72px; }

.mj-stage { gap: 4px; }
.tile {
  width: 32px;
  height: 44px;
  display: grid;
  place-items: center;
  border-radius: 6px;
  background: linear-gradient(180deg, #fbfaf2, #e2e4d6);
  box-shadow: 0 4px 0 #a8ac98, 0 8px 16px rgba(0, 0, 0, 0.35);
  font-weight: 800;
}
.tile.back {
  background: linear-gradient(155deg, #18513d, #0f3628);
  box-shadow: 0 4px 0 #092219;
  transform: rotate(-10deg) translateX(6px);
}
.tile.front { color: #166a45; font-size: 18px; z-index: 2; }
.tile.side { color: #b52430; font-size: 15px; transform: rotate(10deg) translateX(-6px); }

.bj-stage, .ddz-stage, .holdem-stage { position: relative; }
.mini-pcard {
  width: 40px;
  height: 56px;
  padding: 4px 5px;
  border-radius: 7px;
  background: linear-gradient(165deg, #ffffff, #eceee4);
  color: #17201c;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  font-size: 12px;
  font-weight: 800;
  box-shadow: 0 8px 18px rgba(0, 0, 0, 0.42);
}
.mini-pcard.red { color: #c42937; }
.mini-pcard.left { transform: rotate(-11deg) translateX(8px); }
.mini-pcard.right { transform: rotate(9deg) translateX(-6px); z-index: 2; }
.mini-pcard span { align-self: center; font-size: 18px; line-height: 1; }
.bj-pill {
  position: absolute;
  right: -18px;
  bottom: -6px;
  z-index: 3;
  padding: 2px 7px;
  border-radius: 999px;
  background: var(--accent-gold);
  color: var(--text-ink);
  font-size: 11px;
  font-weight: 800;
}

.bacc-stage {
  gap: 14px;
  padding: 10px 18px;
  border-radius: 12px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(7, 10, 14, 0.65);
}
.half { display: flex; flex-direction: column; align-items: center; gap: 2px; }
.half span { font-size: 11px; font-weight: 700; }
.half small { font-size: 20px; font-weight: 800; line-height: 1; }
.half.player { color: var(--accent-info); }
.half.banker { color: #ff7f8b; }
.vs-line { width: 1px; height: 28px; background: rgba(255, 255, 255, 0.14); }

.chip-stack { display: flex; flex-direction: column; align-items: center; transform: translateX(8px); }
.chip-disc {
  width: 28px;
  height: 10px;
  border-radius: 50%;
  border: 2px dashed rgba(255, 255, 255, 0.6);
  margin-top: -4px;
}
.chip-disc.a { background: #c42937; }
.chip-disc.b { background: #1e6fb8; }
.chip-disc.c { background: #c48a34; }
</style>
