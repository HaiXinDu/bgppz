import { onMounted, onUnmounted, ref } from 'vue'

export function useLobbySparkles() {
  const sparklesRef = ref<HTMLCanvasElement | null>(null)
  let sparkleRaf = 0
  let removeResizeListener: (() => void) | null = null

  function initSparkles() {
    const cv = sparklesRef.value
    if (!cv || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return
    const ctx = cv.getContext('2d')
    if (!ctx) return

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

    resize()
    window.addEventListener('resize', resize)
    removeResizeListener = () => window.removeEventListener('resize', resize)

    const loop = () => {
      ctx.clearRect(0, 0, w, h)
      for (const p of pts) {
        p.x += p.vx
        p.y += p.vy
        p.a += p.s
        if (p.y < -10) {
          p.y = h + 10
          p.x = Math.random() * w
        }
        const alpha = 0.25 + Math.sin(p.a) * 0.25
        const g = ctx.createRadialGradient(p.x, p.y, 0, p.x, p.y, p.r * 4)
        g.addColorStop(0, `rgba(255,227,163,${alpha})`)
        g.addColorStop(1, 'rgba(255,227,163,0)')
        ctx.fillStyle = g
        ctx.beginPath()
        ctx.arc(p.x, p.y, p.r * 4, 0, Math.PI * 2)
        ctx.fill()
      }
      sparkleRaf = window.requestAnimationFrame(loop)
    }
    sparkleRaf = window.requestAnimationFrame(loop)
  }
  onMounted(initSparkles)
  onUnmounted(() => {
    if (sparkleRaf) window.cancelAnimationFrame(sparkleRaf)
    removeResizeListener?.()
  })
  return sparklesRef
}
