import { onUnmounted, ref } from 'vue'

/**
 * 同步服务端时间偏移并按指定频率刷新当前估计时间戳，
 * 避免玩家本地系统时钟偏差影响封盘或回合倒计时。
 */
export function useServerClock(intervalMs = 500) {
  const clockOffsetMs = ref(0)
  const nowMs = ref(Date.now())
  let timer: number | undefined

  function syncServerTime(serverTimeMs?: number | null) {
    if (typeof serverTimeMs === 'number' && Number.isFinite(serverTimeMs)) {
      const localNow = Date.now()
      clockOffsetMs.value = serverTimeMs - localNow
      nowMs.value = serverTimeMs
    }
  }

  function start(onTick?: (now: number) => void) {
    if (timer) return
    timer = window.setInterval(() => {
      nowMs.value = Date.now() + clockOffsetMs.value
      onTick?.(nowMs.value)
    }, intervalMs)
  }

  function stop() {
    if (timer) {
      window.clearInterval(timer)
      timer = undefined
    }
  }

  function remainSeconds(targetMs?: number | null): number {
    if (!targetMs) return 0
    return Math.max(0, Math.ceil((targetMs - nowMs.value) / 1000))
  }

  onUnmounted(stop)

  return {
    clockOffsetMs,
    nowMs,
    syncServerTime,
    start,
    stop,
    remainSeconds
  }
}
