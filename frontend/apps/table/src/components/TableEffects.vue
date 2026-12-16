<script setup lang="ts">
import BrushTitle from './BrushTitle.vue'
import { onMounted, onUnmounted, ref, watch } from 'vue'
import type { TableEffectEvent, TableEffectKind } from '../composables/useTableAudio'

const props = defineProps<{
  effect: TableEffectEvent | null
}>()

const canvasRef = ref<HTMLCanvasElement | null>(null)

interface Particle {
  x: number
  y: number
  vx: number
  vy: number
  size: number
  color: string
  alpha: number
  decay: number
  gravity: number
  rot: number
  vrot: number
  shape: 'circle' | 'rect' | 'petal' | 'spark'
}

interface AmbientMote {
  x: number
  y: number
  vx: number
  vy: number
  r: number
  phase: number
  speed: number
}

let particles: Particle[] = []
let motes: AmbientMote[] = []
let rafId = 0
let reducedMotion = false
let resizeObserver: ResizeObserver | null = null

function spawnBurst(kind: TableEffectKind) {
  const cv = canvasRef.value
  if (!cv || reducedMotion) return
  const w = cv.clientWidth || 960
  const h = cv.clientHeight || 540
  const cx = w * 0.5
  const cy = h * 0.44

  if (kind === 'rocket' || kind === 'bomb') {
    const count = kind === 'rocket' ? 85 : 58
    const colors =
      kind === 'rocket'
        ? ['#ffe3a3', '#ff7b3a', '#ff3b4e', '#ffd166', '#ffffff']
        : ['#ffe3a3', '#ffb454', '#ff5d6c', '#f5c469']
    for (let i = 0; i < count; i++) {
      const angle = (Math.PI * 2 * i) / count + (Math.random() - 0.5) * 0.35
      const speed = (kind === 'rocket' ? 4.2 : 3.2) + Math.random() * (kind === 'rocket' ? 8.5 : 6.2)
      particles.push({
        x: cx,
        y: cy,
        vx: Math.cos(angle) * speed,
        vy: Math.sin(angle) * speed - 1.2,
        size: 2.5 + Math.random() * 4.5,
        color: colors[i % colors.length],
        alpha: 1,
        decay: 0.015 + Math.random() * 0.014,
        gravity: 0.12,
        rot: Math.random() * Math.PI * 2,
        vrot: (Math.random() - 0.5) * 0.2,
        shape: i % 3 === 0 ? 'spark' : 'circle'
      })
    }
    return
  }

  if (kind === 'plane') {
    const colors = ['#ffe3a3', '#7ef0b4', '#ffffff', '#f5c469']
    for (let i = 0; i < 42; i++) {
      const t = i / 42
      particles.push({
        x: w * (0.1 + t * 0.8),
        y: h * (0.58 - t * 0.34) + (Math.random() - 0.5) * 26,
        vx: -1.6 - Math.random() * 1.8,
        vy: 0.4 + (Math.random() - 0.5) * 1.2,
        size: 2 + Math.random() * 3.5,
        color: colors[i % colors.length],
        alpha: 0.95,
        decay: 0.018 + Math.random() * 0.015,
        gravity: 0.01,
        rot: 0,
        vrot: 0,
        shape: 'spark'
      })
    }
    return
  }

  if (kind === 'straight' || kind === 'pair-straight' || kind === 'landlord') {
    const count = kind === 'landlord' ? 50 : 38
    const colors = ['#ffe3a3', '#f5c469', '#2ee59d', '#ffffff']
    for (let i = 0; i < count; i++) {
      const angle = Math.random() * Math.PI * 2
      const speed = 1.6 + Math.random() * 4.6
      particles.push({
        x: cx + (Math.random() - 0.5) * (kind === 'landlord' ? 120 : 260),
        y: cy + (Math.random() - 0.5) * 40,
        vx: Math.cos(angle) * speed,
        vy: Math.sin(angle) * speed - 0.8,
        size: 2 + Math.random() * 3.5,
        color: colors[i % colors.length],
        alpha: 1,
        decay: 0.018 + Math.random() * 0.012,
        gravity: 0.05,
        rot: Math.random() * Math.PI,
        vrot: (Math.random() - 0.5) * 0.16,
        shape: i % 2 === 0 ? 'spark' : 'circle'
      })
    }
    return
  }

  if (kind === 'spring' || kind === 'victory') {
    const count = 78
    const colors =
      kind === 'spring'
        ? ['#ff9ec4', '#ffd1e3', '#ffe3a3', '#7ef0b4', '#f5c469']
        : ['#ffe3a3', '#f5c469', '#2ee59d', '#ff7b8a', '#7fb0ff']
    for (let i = 0; i < count; i++) {
      particles.push({
        x: Math.random() * w,
        y: -12 - Math.random() * 140,
        vx: (Math.random() - 0.5) * 2.6,
        vy: 1.6 + Math.random() * 2.8,
        size: 4 + Math.random() * 5,
        color: colors[i % colors.length],
        alpha: 0.96,
        decay: 0.0055 + Math.random() * 0.004,
        gravity: 0.025,
        rot: Math.random() * Math.PI * 2,
        vrot: (Math.random() - 0.5) * 0.14,
        shape: kind === 'spring' ? 'petal' : 'rect'
      })
    }
  }
}

function initCanvas() {
  const cv = canvasRef.value
  if (!cv) return
  const ctx = cv.getContext('2d')
  if (!ctx) return

  reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  if (reducedMotion) return

  let w = 0
  let h = 0
  const dpr = Math.min(window.devicePixelRatio || 1, 2)

  const syncSize = () => {
    const rect = cv.parentElement?.getBoundingClientRect()
    w = Math.max(1, Math.round(rect?.width ?? 960))
    h = Math.max(1, Math.round(rect?.height ?? 540))
    cv.width = Math.round(w * dpr)
    cv.height = Math.round(h * dpr)
    cv.style.width = `${w}px`
    cv.style.height = `${h}px`
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0)

    const moteCount = Math.min(28, Math.max(12, Math.round((w * h) / 28000)))
    motes = Array.from({ length: moteCount }, () => ({
      x: Math.random() * w,
      y: Math.random() * h,
      vx: (Math.random() - 0.5) * 0.16,
      vy: -(0.08 + Math.random() * 0.2),
      r: 0.7 + Math.random() * 1.4,
      phase: Math.random() * Math.PI * 2,
      speed: 0.008 + Math.random() * 0.016
    }))
  }

  syncSize()
  if (cv.parentElement && typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(syncSize)
    resizeObserver.observe(cv.parentElement)
  }

  const moteSprite = document.createElement('canvas')
  moteSprite.width = 48
  moteSprite.height = 48
  const msCtx = moteSprite.getContext('2d')
  if (msCtx) {
    const g = msCtx.createRadialGradient(24, 24, 0, 24, 24, 24)
    g.addColorStop(0, 'rgba(255, 227, 163, 1)')
    g.addColorStop(1, 'rgba(255, 227, 163, 0)')
    msCtx.fillStyle = g
    msCtx.fillRect(0, 0, 48, 48)
  }

  const loop = () => {
    if (document.hidden) {
      rafId = window.setTimeout(() => {
        rafId = window.requestAnimationFrame(loop)
      }, 250) as unknown as number
      return
    }
    ctx.clearRect(0, 0, w, h)

    // 柔和漂浮金色光尘（预渲染离屏精灵，避免每帧创建渐变）
    for (const m of motes) {
      m.x += m.vx
      m.y += m.vy
      m.phase += m.speed
      if (m.y < -8) {
        m.y = h + 8
        m.x = Math.random() * w
      }
      if (m.x < -8) m.x = w + 8
      if (m.x > w + 8) m.x = -8
      const radius = m.r * 3.8
      ctx.globalAlpha = 0.12 + (Math.sin(m.phase) * 0.5 + 0.5) * 0.22
      ctx.drawImage(moteSprite, m.x - radius, m.y - radius, radius * 2, radius * 2)
    }
    ctx.globalAlpha = 1

    // 牌型爆发粒子
    for (let i = particles.length - 1; i >= 0; i--) {
      const p = particles[i]
      p.x += p.vx
      p.y += p.vy
      p.vy += p.gravity
      p.vx *= 0.985
      p.rot += p.vrot
      p.alpha -= p.decay
      if (p.alpha <= 0 || p.y > h + 40) {
        particles.splice(i, 1)
        continue
      }
      ctx.save()
      ctx.globalAlpha = Math.max(0, p.alpha)
      ctx.translate(p.x, p.y)
      ctx.rotate(p.rot)
      ctx.fillStyle = p.color
      if (p.shape === 'rect') {
        ctx.fillRect(-p.size * 0.6, -p.size * 0.35, p.size * 1.2, p.size * 0.7)
      } else if (p.shape === 'petal') {
        ctx.beginPath()
        ctx.ellipse(0, 0, p.size * 0.75, p.size * 0.38, 0, 0, Math.PI * 2)
        ctx.fill()
      } else if (p.shape === 'spark') {
        ctx.beginPath()
        ctx.moveTo(0, -p.size * 1.3)
        ctx.lineTo(p.size * 0.35, 0)
        ctx.lineTo(0, p.size * 1.3)
        ctx.lineTo(-p.size * 0.35, 0)
        ctx.closePath()
        ctx.fill()
      } else {
        ctx.beginPath()
        ctx.arc(0, 0, p.size * 0.55, 0, Math.PI * 2)
        ctx.fill()
      }
      ctx.restore()
    }

    rafId = window.requestAnimationFrame(loop)
  }

  rafId = window.requestAnimationFrame(loop)
}

watch(
  () => props.effect?.id,
  (id) => {
    if (id && props.effect) {
      spawnBurst(props.effect.kind)
    }
  }
)

onMounted(initCanvas)
onUnmounted(() => {
  if (rafId) window.cancelAnimationFrame(rafId)
  resizeObserver?.disconnect()
})
</script>

<template>
  <div class="fx-layer">
    <canvas aria-hidden="true" ref="canvasRef" class="fx-canvas"></canvas>

    <transition name="fx-pop" mode="out-in">
      <div v-if="effect && effect.kind !== 'victory'" :key="effect.id" class="fx-stage" :class="`fx--${effect.kind}`">
        <!-- 炸弹/王炸冲击波 -->
        <span v-if="effect.kind === 'bomb' || effect.kind === 'rocket'" class="fx-ring"></span>
        <span v-if="effect.kind === 'rocket'" class="fx-ring fx-ring--outer"></span>

        <!-- 飞机掠过光影 -->
        <div v-if="effect.kind === 'plane'" class="fx-jet">
          <svg viewBox="0 0 100 80" class="jet-svg" aria-hidden="true">
            <path d="M8 4 90 36 8 73 29 40Z" fill="#d04223" stroke="#ffda83" stroke-width="2"/>
            <path d="M8 4 54 38 8 73 90 36Z" fill="#ffda83"/>
            <path d="M29 40 90 36M40 18 41 58" stroke="#81311c"/>
            <path d="M30 40Q18 61 0 46M30 40Q11 24 0 32" fill="none" stroke="#ff995e" stroke-width="3"/>
          </svg>
          <span class="jet-trail"></span>
        </div>

        <!-- 顺子/连对扫光带 -->
        <span v-if="effect.kind === 'straight' || effect.kind === 'pair-straight'" class="fx-ribbon"></span>

        <span v-if="effect.kind === 'pair-straight'" class="fx-ribbon second"></span>
        <div v-if="effect.kind === 'rocket'" class="kings" aria-hidden="true">
          <i>小王</i><i>大王</i>
        </div>
        <!-- 中心牌型徽章 -->
        <div class="fx-banner" role="status" aria-live="polite">
          <span class="fx-icon" aria-hidden="true">拾光</span>
          <div class="fx-text">
            <BrushTitle :kind="effect.title.includes('反春') ? 'reverse' : effect.kind" :label="effect.title" />
            <small v-if="effect.kind === 'plane' && effect.title !== '飞机'">{{ effect.title }}</small>
            <small v-if="effect.subtitle">{{ effect.subtitle }}</small>
          </div>
        </div>
      </div>
    </transition>
  </div>
</template>

<style scoped>
.fx-layer {
  position: absolute;
  inset: 0;
  z-index: 28;
  pointer-events: none;
  overflow: hidden;
  border-radius: inherit;
}

.fx-canvas {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}

.fx-stage {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  padding-bottom: 6%;
}

.fx-banner {
  position: relative;
  z-index: 3;
  display: inline-flex;
  align-items: center;
  gap: 12px;
  padding: 12px 30px;
  border-radius: 999px;
  border: 1.5px solid rgba(255, 227, 163, 0.85);
  background: radial-gradient(circle at 50% 0%, rgba(44, 30, 12, 0.96), rgba(9, 15, 13, 0.94));
  box-shadow:
    0 0 46px rgba(245, 196, 105, 0.42),
    0 18px 42px rgba(0, 0, 0, 0.65),
    inset 0 1px 0 rgba(255, 255, 255, 0.35);
  animation: fx-banner-slam 420ms cubic-bezier(0.18, 0.89, 0.32, 1.28) both;
}

.fx-icon {
  writing-mode:vertical-rl;
  padding:4px 2px;
  border-radius:3px;
  border:1px solid #ffdc9d;
  background:#ab2415;
  color:#ffe5af;
  line-height:1;
  font:800 14px var(--display);
  transform:rotate(6deg);
}

.fx-text {
  display: flex;
  flex-direction: column;
  text-align: left;
}

.fx-text { align-items:center; --brush-width:116px; }

.fx-text small {
  margin-top: 2px;
  font-size: 12px;
  font-weight: 700;
  color: rgba(255, 232, 186, 0.85);
  letter-spacing: 0.05em;
}

/* 炸弹与王炸红金炽热皮肤 */
.fx--bomb .fx-banner,
.fx--rocket .fx-banner {
  border-color: rgba(255, 120, 92, 0.95);
  background: radial-gradient(circle at 50% 0%, rgba(118, 22, 24, 0.96), rgba(22, 8, 10, 0.95));
  box-shadow:
    0 0 56px rgba(255, 86, 72, 0.58),
    0 0 110px rgba(245, 196, 105, 0.35),
    0 18px 46px rgba(0, 0, 0, 0.72);
}

.fx--rocket .fx-text { --brush-width:140px; }

.fx--spring .fx-banner {
  border-color: rgba(255, 178, 212, 0.88);
  background: radial-gradient(circle at 50% 0%, rgba(72, 24, 48, 0.95), rgba(14, 18, 18, 0.94));
  box-shadow: 0 0 48px rgba(255, 158, 196, 0.45), 0 18px 42px rgba(0, 0, 0, 0.65);
}

/* 冲击波圆环 */
.fx-ring {
  position: absolute;
  width: 120px;
  height: 120px;
  border-radius: 50%;
  border: 4px solid rgba(255, 214, 122, 0.92);
  box-shadow: 0 0 36px rgba(255, 100, 72, 0.7), inset 0 0 24px rgba(255, 227, 163, 0.5);
  animation: fx-shockwave 720ms cubic-bezier(0.12, 0.8, 0.25, 1) forwards;
}

.fx-ring--outer {
  border-width: 3px;
  border-color: rgba(255, 92, 92, 0.85);
  animation-delay: 110ms;
  animation-duration: 860ms;
}

/* 顺子 / 连对金色流光带 */
.fx-ribbon {
  position: absolute;
  width: 130%;
  height: 76px;
  background: linear-gradient(
    90deg,
    transparent 0%,
    rgba(245, 196, 105, 0.08) 20%,
    rgba(255, 232, 168, 0.42) 50%,
    rgba(46, 229, 157, 0.16) 72%,
    transparent 100%
  );
  transform: rotate(-7deg) translateX(-100%);
  filter: blur(4px);
  animation: fx-ribbon-sweep 880ms cubic-bezier(0.2, 0.8, 0.2, 1) forwards;
}

/* 飞机掠过 */
.fx-jet {
  position: absolute;
  left: -140px;
  top: 56%;
  display: flex;
  align-items: center;
  transform: rotate(-16deg);
  animation: fx-jet-fly 1050ms cubic-bezier(0.25, 0.65, 0.35, 1) forwards;
}

.jet-svg {
  width: 84px;
  height: 42px;
  filter: drop-shadow(0 0 18px rgba(255, 227, 163, 0.85));
}

.jet-trail {
  position: absolute;
  right: 72px;
  width: 240px;
  height: 10px;
  border-radius: 999px;
  background: linear-gradient(90deg, transparent, rgba(255, 227, 163, 0.72), rgba(255, 255, 255, 0.92));
  filter: blur(3px);
}

@keyframes fx-banner-slam {
  0% {
    opacity: 0;
    transform: scale(1.65) translateY(-10px);
    filter: blur(6px);
  }
  65% {
    opacity: 1;
    transform: scale(0.95) translateY(0);
    filter: blur(0);
  }
  100% {
    opacity: 1;
    transform: scale(1) translateY(0);
  }
}

@keyframes fx-shockwave {
  0% {
    opacity: 0.95;
    transform: scale(0.35);
  }
  100% {
    opacity: 0;
    transform: scale(5.4);
  }
}

@keyframes fx-ribbon-sweep {
  0% {
    opacity: 0;
    transform: rotate(-7deg) translateX(-75%);
  }
  30% {
    opacity: 1;
  }
  100% {
    opacity: 0;
    transform: rotate(-7deg) translateX(75%);
  }
}

@keyframes fx-jet-fly {
  0% {
    opacity: 0;
    transform: translate(-10vw, 90px) rotate(-14deg) scale(0.85);
  }
  15% {
    opacity: 1;
  }
  85% {
    opacity: 1;
  }
  100% {
    opacity: 0;
    transform: translate(115vw, -220px) rotate(-14deg) scale(1.15);
  }
}

.fx-pop-enter-active {
  transition: opacity 140ms ease;
}
.fx-pop-leave-active {
  transition: opacity 280ms ease, transform 280ms ease;
}
.fx-pop-enter-from {
  opacity: 0;
}
.fx-pop-leave-to {
  opacity: 0;
  transform: scale(0.92);
}

@media (max-width: 640px) {
  .fx-banner {
    padding: 9px 20px;
    gap: 8px;
  }
  .fx-icon {
    font-size: 12px;
  }
  .fx-stage .fx-text { --brush-width:84px; }
}
.fx-ribbon.second { animation-delay:.2s; top:52%; }
.fx--rocket { animation:sky .98s both; }
@keyframes sky { 35% { background:radial-gradient(ellipse,#ffdf8977,#c52b1477,transparent); } }
.kings { position:absolute; display:flex; gap:12px; animation:fuse .92s both; }
.kings i {
  writing-mode:vertical-rl; padding:12px 20px; font:900 27px var(--display);
  color:#203947; border:3px double #b47d35; border-radius:8px;
  background:#fffaea; box-shadow:0 0 30px #ffc048; transform:rotate(-16deg);
}
.kings i + i { color:#c62619; transform:rotate(16deg); }
@keyframes fuse {
  from {gap:65vw; opacity:0}
  45% {gap:0; opacity:1; transform:scale(1.35)}
  to {opacity:0;transform:scale(.3)}
}
.fx--rocket .fx-banner, .fx--rocket .fx-text > :first-child { animation-delay:.55s; }
.fx-stage .fx-banner { border:none; border-radius:0; clip-path:polygon(1% 18%,18% 9%,9% 7%,90% 4%,84% 9%,100% 6%,96% 26%,100% 38%,94% 84%,100% 94%,22% 97%,6% 92%,0 97%,5% 68%); }
</style>
