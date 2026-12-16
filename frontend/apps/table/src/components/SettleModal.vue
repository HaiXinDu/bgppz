<script setup lang="ts">
import BrushTitle from './BrushTitle.vue'
import { onUnmounted, ref, watch } from 'vue'
import { WzCoinBadge } from '@wz/ui'
import type { DdzzGameMode } from '../verifyDeal'

export interface SettleRow {
  seat: number
  nickname: string | null
  role: string
  delta: number
  self: boolean
  win: boolean
}

const props = defineProps<{
  open: boolean
  didWin: boolean
  isLandlord: boolean
  landlordWon: boolean
  baseScore: number
  practice: boolean
  coin: number
  multiplier: number
  bombCount: number
  springTag: string
  gameMode?: DdzzGameMode
  hasServerSeed: boolean
  rows: SettleRow[]
}>()

const emit = defineEmits<{
  ready: []
  verify: []
  hide: []
  leave: []
}>()

const points = ref<number[]>([])
let frame = 0
watch(() => props.open, open => {
  cancelAnimationFrame(frame)
  if (!open) return
  const start = performance.now()
  const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches
  function count(now: number) {
    const t = reduced ? 1 : Math.min(1, Math.max(0, now - start) / 730)
    points.value = props.rows.map(row => Math.round(row.delta * (1 - (1 - t) ** 3)))
    if (t < 1) frame = requestAnimationFrame(count)
  }
  count(start)
}, { immediate: true })
onUnmounted(() => cancelAnimationFrame(frame))
const peeking = ref(false)
let holdTimer: number | undefined
let activePointerId: number | null = null

function endPeek() {
  window.clearTimeout(holdTimer)
  holdTimer = undefined
  activePointerId = null
  peeking.value = false
}

function onOverlayPointerDown(event: PointerEvent) {
  // 仅在按住遮罩空白处（排除弹窗内按钮与可交互区域）时触发长按查看牌桌
  if (event.button !== 0 && event.pointerType === 'mouse') return
  const target = event.target as HTMLElement | null
  if (target?.closest('.settle')) return

  endPeek()
  activePointerId = event.pointerId
  holdTimer = window.setTimeout(() => {
    peeking.value = true
  }, 140)
}

function onWindowPointerUp(event: PointerEvent) {
  if (activePointerId !== null && event.pointerId === activePointerId) {
    endPeek()
  }
}

watch(
  () => props.open,
  (isOpen) => {
    if (!isOpen) endPeek()
  }
)

window.addEventListener('pointerup', onWindowPointerUp)
window.addEventListener('pointercancel', onWindowPointerUp)
window.addEventListener('blur', endPeek)

onUnmounted(() => {
  endPeek()
  window.removeEventListener('pointerup', onWindowPointerUp)
  window.removeEventListener('pointercancel', onWindowPointerUp)
  window.removeEventListener('blur', endPeek)
})
</script>

<template>
  <transition name="modal-fade">
    <div
      v-if="open"
      class="tbl-overlay settle-overlay"
      :class="{ 'is-peeking': peeking }"
      @pointerdown="onOverlayPointerDown"
      @contextmenu.prevent
    >
      <transition name="peek-tip">
        <div v-if="peeking" class="peek-banner" role="status">松开恢复结算弹窗</div>
      </transition>

      <div class="settle-wrap" :class="{ 'is-peeking': peeking }">
        <div class="tbl-modal settle" :class="{ win: didWin }">
          <div v-if="didWin" class="victory-rays" aria-hidden="true"></div>
          <div class="settle-crest" :class="{ win: didWin }">
            <span class="portrait" :class="didWin ? 'cheer' : 'worried'" :data-actor="isLandlord ? 3 : rows.find(r => r.self)?.seat"></span>
          </div>
          <div v-if="springTag" class="spring-art" :class="{ reverse: springTag.includes('反') }">
            <BrushTitle :kind="springTag.includes('反') ? 'reverse' : 'spring'" :label="springTag" />
            <i v-for="n in 20" :key="n" :style="{ left: n * 5 + '%', animationDelay: (n % 7) * .12 + 's' }"></i>
          </div>
          <p class="eyebrow">{{ didWin ? 'VICTORY · 本局获胜' : 'DEFEAT · 本局落败' }}</p>
          <h2 v-if="didWin && !springTag"><BrushTitle kind="victory" label="你赢了" /></h2>
          <h2 v-else>{{ didWin ? '你赢了' : '你输了' }}</h2>
          <p class="tbl-modal-sub">
            {{ isLandlord ? '地主' : '农民' }}身份 · {{ landlordWon ? '地主获胜' : '农民获胜' }}
          </p>

          <div class="settle-chips tabular">
            <span :class="gameMode === 'NO_SHUFFLE' ? 'mode-no-shuffle' : 'mode-classic'">
              {{ gameMode === 'NO_SHUFFLE' ? '不洗牌模式' : '经典模式' }}
            </span>
            <span>底注 {{ baseScore }}</span>
            <span v-if="practice" class="practice">练习</span>
            <WzCoinBadge v-else :value="coin" compact />
            <span class="mult">倍数 ×{{ multiplier }}</span>
            <span v-if="bombCount" class="bomb">炸弹 {{ bombCount }}</span>
            <span v-if="springTag" class="spring">{{ springTag }}</span>
          </div>

          <p v-if="practice" class="practice-unit">分（不计蛙币）</p>
          <ul class="settle-list">
            <li
              v-for="(row, idx) in rows"
              :key="row.seat"
              :class="{ self: row.self, win: row.win }"
              :style="{ animationDelay: `${idx * 70}ms` }"
            >
              <span class="who">
                <span class="seat-icon portrait" :data-actor="row.role === '地主' ? 3 : row.seat" aria-hidden="true"></span>
                <span class="settle-name">{{ row.nickname }}</span>
                <em>{{ row.role }}{{ row.self ? ' · 我' : '' }}</em>
              </span>
              <span class="pts tabular" :class="{ minus: row.delta < 0 }">
                {{ row.delta > 0 ? '+' : '' }}{{ points[idx] ?? row.delta }}
              </span>
            </li>
          </ul>

          <div class="settle-actions">
            <button class="tbl-btn primary wide" type="button" @click="emit('ready')">再来一局</button>
            <div class="settle-sub-actions">
              <button v-if="hasServerSeed" class="tbl-btn ghost wide" type="button" @click="emit('verify')">一键验牌</button>
              <button class="tbl-btn ghost wide" type="button" @click="emit('hide')">查看牌桌</button>
              <button class="tbl-btn ghost wide" type="button" @click="emit('leave')">返回大厅</button>
            </div>
          </div>
        </div>

        <p class="peek-hint">长按空白处可隐藏结算，松开恢复</p>
      </div>
    </div>
  </transition>
</template>

<style scoped>
.settle-overlay {
  user-select: none;
  -webkit-user-select: none;
  touch-action: pan-y;
  padding-bottom: var(--wz-compliance-h, calc(88px + env(safe-area-inset-bottom, 0px)));
  transition: background 180ms ease, backdrop-filter 180ms ease;
}

.settle-overlay.is-peeking {
  background: rgba(3, 6, 9, 0.04);
  backdrop-filter: blur(0px);
  -webkit-backdrop-filter: blur(0px);
}

.settle-wrap {
  width: min(460px, 100%);
  min-width: 0;
  max-height: calc(100dvh - 28px - var(--wz-compliance-h, calc(88px + env(safe-area-inset-bottom, 0px))));
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  transition: opacity 180ms ease, transform 180ms var(--ease-snappy);
}

.settle-wrap.is-peeking {
  opacity: 0;
  transform: scale(0.95);
  pointer-events: none;
}

.peek-hint {
  margin: 0;
  padding: 5px 14px;
  border-radius: 999px;
  background: rgba(9, 18, 15, 0.62);
  border: 1px solid rgba(232, 194, 122, 0.18);
  color: rgba(238, 242, 238, 0.68);
  font-size: 12px;
  letter-spacing: 0.04em;
  pointer-events: none;
}

.peek-banner {
  position: fixed;
  top: 22px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 10;
  padding: 6px 16px;
  border-radius: 999px;
  border: 1px solid rgba(245, 196, 105, 0.55);
  background: rgba(9, 18, 15, 0.86);
  color: var(--accent-gold-hi);
  font-size: 12.5px;
  font-weight: 700;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.45);
  pointer-events: none;
}

.settle {
  position: relative;
  overflow: auto;
  border-color: #e8c27a88;
  background:
    linear-gradient(180deg, #03202755, #0a302f 163px, #071d1e),
    url('../assets/lantern-lake.webp') center top / 100% auto no-repeat,
    #0a302f;
}
.settle .eyebrow, .settle h2, .settle .tbl-modal-sub { text-shadow: 0 2px 5px #001717; }
.settle.win h2 { text-shadow: none; filter: drop-shadow(0 2px 4px #071913); }

.victory-rays {
  position: absolute;
  top: -120px;
  left: 50%;
  width: 360px;
  height: 360px;
  margin-left: -180px;
  border-radius: 50%;
  background: conic-gradient(
    from 0deg,
    transparent 0deg,
    rgba(255, 227, 163, 0.13) 18deg,
    transparent 36deg,
    rgba(255, 227, 163, 0.13) 54deg,
    transparent 72deg,
    rgba(46, 229, 157, 0.11) 90deg,
    transparent 108deg,
    rgba(255, 227, 163, 0.13) 144deg,
    transparent 180deg,
    rgba(255, 227, 163, 0.13) 216deg,
    transparent 252deg,
    rgba(46, 229, 157, 0.11) 288deg,
    transparent 324deg,
    transparent 360deg
  );
  mask-image: radial-gradient(circle, #000 18%, transparent 70%);
  -webkit-mask-image: radial-gradient(circle, #000 18%, transparent 70%);
  animation: wz-spin 18s linear infinite;
  pointer-events: none;
}

.settle-crest {
  position: relative;
  z-index: 1;
  width: 62px;
  height: 62px;
  margin: 0 auto 12px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1.5px solid rgba(255, 93, 108, 0.42);
  background: rgba(255, 93, 108, 0.14);
  color: #ff9ba4;
}

.settle-crest.win {
  border-color: rgba(255, 227, 163, 0.8);
  background: radial-gradient(circle, rgba(245, 196, 105, 0.34), rgba(245, 196, 105, 0.08));
  color: var(--accent-gold-hi);
  animation: wz-win-burst 1.6s ease infinite;
}

.settle.win {
  border-color: rgba(245, 196, 105, 0.55);
  box-shadow: 0 0 56px rgba(245, 196, 105, 0.22), 0 0 32px rgba(46, 229, 157, 0.16), var(--shadow-lg);
}

.settle.win h2 {
  background: linear-gradient(180deg, #fff6db, #ffe3a3 55%, #d99b38);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.settle:not(.win) h2 {
  color: #ff9ba4;
}

.settle-chips {
  position: relative;
  z-index: 1;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 8px;
  margin-bottom: 16px;
}

.settle-chips > span {
  padding: 4px 10px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(6, 16, 12, 0.65);
  color: var(--text-secondary);
  font-size: 12px;
}

.settle-chips > span.mult {
  border-color: rgba(245, 196, 105, 0.38);
  color: var(--accent-gold-hi);
  font-weight: 700;
}

.settle-chips > span.bomb {
  border-color: rgba(255, 93, 108, 0.45);
  color: #ff9ba4;
  font-weight: 700;
}

.settle-chips > span.spring {
  border-color: rgba(255, 178, 212, 0.55);
  color: #ffd1e3;
  font-weight: 700;
}

.settle-chips > span.mode-classic {
  border-color: rgba(255, 255, 255, 0.14);
  color: var(--text-secondary);
}

.settle-chips > span.mode-no-shuffle {
  border-color: rgba(245, 196, 105, 0.55);
  background: linear-gradient(135deg, rgba(214, 72, 62, 0.28), rgba(245, 196, 105, 0.2));
  color: #ffe3a3;
  font-weight: 700;
}

.practice-unit { margin: 6px 0; color: var(--text-secondary); font-size: 13px; }
.settle-list {
  position: relative;
  z-index: 1;
  margin: 0 0 18px;
  padding: 0;
  list-style: none;
  border-radius: var(--radius-md);
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(5, 13, 10, 0.62);
  overflow: hidden;
  text-align: left;
}

.settle-list li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 14px;
  border-bottom: 1px dashed rgba(255, 255, 255, 0.07);
  font-size: 13.5px;
  animation: wz-row-in 320ms var(--ease-snappy) both;
}

.settle-list li:last-child {
  border-bottom: 0;
}

.settle-list li.self {
  background: rgba(245, 196, 105, 0.1);
}

.who {
  min-width: 0;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-weight: 600;
}

.seat-icon {
  flex: none;
  width: 28px;
  height: 28px;
  border: 1px solid #ffdfa98c;
  border-radius: 50%;
  animation: none;
}
.seat-icon[data-actor="3"] { border-color: #efbd69; }
.settle-name { overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }

.who em {
  white-space: nowrap;
  font-style: normal;
  color: var(--text-muted);
  font-size: 11.5px;
  font-weight: 500;
}

.pts {
  margin-left: 6px;
  white-space: nowrap;
  color: #5fe0a0;
  font-size: 15px;
  font-weight: 900;
}

.pts.minus {
  color: #ff7b86;
}

.settle-actions {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.settle-sub-actions {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(100px, 1fr));
  gap: 8px;
}

.modal-fade-enter-active,
.modal-fade-leave-active {
  transition: opacity 200ms ease;
}
.modal-fade-enter-from,
.modal-fade-leave-to {
  opacity: 0;
}

.peek-tip-enter-active,
.peek-tip-leave-active {
  transition: opacity 150ms ease, transform 150ms ease;
}
.peek-tip-enter-from,
.peek-tip-leave-to {
  opacity: 0;
  transform: translate(-50%, -6px);
}
@media (max-width: 480px), (max-height: 750px) {
  .settle-list li { padding: 7px; }
  .settle-sub-actions { grid-template-columns: repeat(auto-fit, minmax(74px, 1fr)); }
  .settle-sub-actions .tbl-btn { padding-inline: 4px; font-size: 12px; }
  .settle-crest { height: 56px; width: 56px; margin-bottom: 4px; }
  .settle h2 { font-size: 24px; }
  .settle .tbl-modal-sub { margin-bottom: 8px; }
}
.settle { --brush-width: 90px; }
.settle-crest { overflow:hidden; }
.settle-crest .portrait { animation-delay:0s; }
.settle { animation:unroll .48s ease-out; }
@keyframes unroll { from { clip-path:inset(45% 0 round 20px) } to { clip-path:inset(0 round 20px) } }
.spring-art { font:900 26px KaiTi,var(--display); color:#ffc2c9; }
.spring-art i { position:absolute; top:0; width:10px; height:15px; background:#ffaeb8; border-radius:80% 0; animation:blossom 2.4s both; pointer-events:none; }
.spring-art.reverse { color:#ffde91; background:radial-gradient(ellipse,#060c11,transparent 66%); }
.reverse i { top:auto; bottom:0; background:#081118; animation-name:ink; }
@keyframes blossom { from { opacity:0 } 30% { opacity:1 } to { transform:translate(-35px,410px) rotate(540deg); opacity:0 } }
@keyframes ink { from {opacity:0} 40% {opacity:.8} to {transform:translateY(-460px) scale(3); opacity:0} }
</style>
