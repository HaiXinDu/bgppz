import { onMounted, onUnmounted, ref } from 'vue'

function createGlowSprite(): HTMLCanvasElement {
  const size = 64
  const sprite = document.createElement('canvas')
  sprite.width = size
  sprite.height = size
  const sctx = sprite.getContext('2d')
  if (sctx) {
    const half = size / 2
    const g = sctx.createRadialGradient(half, half, 0, half, half, half)
    g.addColorStop(0, 'rgba(255,227,163,1)')
    g.addColorStop(1, 'rgba(255,227,163,0)')
    sctx.fillStyle = g
    sctx.fillRect(0, 0, size, size)
  }
  return sprite
}

export function useLobbySparkles() {
  const sparklesRef = ref<HTMLCanvasElement | null>(null)
  let sparkleRaf = 0
  let cleanupListeners: (() => void) | null = null

  function initSparkles() {
    const cv = sparklesRef.value
    if (!cv || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return
    const ctx = cv.getContext('2d')
    if (!ctx) return

    const sprite = createGlowSprite()
    let w = 0
    let h = 0
    const dpr = Math.min(window.devicePixelRatio || 1, 2)
    let pts: { x: number; y: number; r: number; vy: number; vx: number; a: number; s: number }[] = []

    const resize = () => {
      w = cv.width = window.innerWidth * dpr
      h = cv.height = window.innerHeight * dpr
      cv.style.width = `${window.innerWidth}px`
      cv.style.height = `${window.innerHeight}px`
      const n = Math.round((window.innerWidth * window.innerHeight) / 26000)
      pts = Array.from({ length: n }, () => ({
        x: Math.random() * w,
        y: Math.random() * h,
        r: (Math.random() * 1.6 + 0.4) * dpr,
        vy: -(Math.random() * 0.25 + 0.05) * dpr,
        vx: (Math.random() - 0.5) * 0.12 * dpr,
        a: Math.random() * Math.PI * 2,
        s: Math.random() * 0.02 + 0.005
      }))
    }

    let resizeTimer = 0
    const onResize = () => {
      window.clearTimeout(resizeTimer)
      resizeTimer = window.setTimeout(resize, 150)
    }

    const loop = () => {
      if (document.hidden) {
        sparkleRaf = 0
        return
      }
      ctx.clearRect(0, 0, w, h)
      for (const p of pts) {
        p.x += p.vx
        p.y += p.vy
        p.a += p.s
        if (p.y < -10) {
          p.y = h + 10
          p.x = Math.random() * w
        }
        const radius = p.r * 4
        ctx.globalAlpha = 0.25 + Math.sin(p.a) * 0.25
        ctx.drawImage(sprite, p.x - radius, p.y - radius, radius * 2, radius * 2)
      }
      ctx.globalAlpha = 1
      sparkleRaf = window.requestAnimationFrame(loop)
    }

    const onVisibility = () => {
      if (!document.hidden && !sparkleRaf) {
        sparkleRaf = window.requestAnimationFrame(loop)
      }
    }

    resize()
    window.addEventListener('resize', onResize, { passive: true })
    document.addEventListener('visibilitychange', onVisibility)
    cleanupListeners = () => {
      window.clearTimeout(resizeTimer)
      window.removeEventListener('resize', onResize)
      document.removeEventListener('visibilitychange', onVisibility)
    }

    if (!document.hidden) {
      sparkleRaf = window.requestAnimationFrame(loop)
    }
  }
  onMounted(initSparkles)
  onUnmounted(() => {
    if (sparkleRaf) window.cancelAnimationFrame(sparkleRaf)
    cleanupListeners?.()
  })
  return sparklesRef
}
