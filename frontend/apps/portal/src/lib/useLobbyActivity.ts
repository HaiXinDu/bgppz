import { computed, onMounted, onUnmounted, ref } from 'vue'
import { authState, isLoggedIn } from './auth'
import { http } from './http'
import { games } from './gameCatalog'

interface RouletteState {
  serverTimeMs: number
  bettingSeconds: number
  round?: { betCloseAtMs: number; nextRoundAtMs: number }
  recentHistory: { winningNumber?: number }[]
}
interface Issue {
  issueNo: string
  closeAtMs: number
  drawAtMs: number
  totalBet: number
  redBalls?: number[]
  blueBall?: number
}
interface LotteryConfig { serverTimeMs: number; currentIssue?: Issue }
interface Payout { gameCode: string; amount: number }
type Bead = 'B' | 'P' | 'T'

const RED_NUMS = new Set([1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36])
export const rouletteColorOf = (n: number) => n === 0 ? 'g' : RED_NUMS.has(n) ? 'r' : 'k'
const pad = (n: number) => String(n).padStart(2, '0')

export function useLobbyActivity() {
  const counts = ref<Record<string, number>>({})
  const payouts = ref<Payout[]>([])
  const roulette = ref<RouletteState>()
  const lottery = ref<LotteryConfig>()
  const latest = ref<Issue>()
  const beadCells = ref<Bead[]>([])
  const now = ref(Date.now())
  let rouletteOffset = 0
  let lotteryOffset = 0
  let loading = false

  function online(code: string) {
    const count = counts.value[code]
    return count > 0 ? count.toLocaleString('zh-CN') : undefined
  }
  const tickerItems = computed(() => payouts.value.map(item => ({
    ...item, gameName: games.value.find(g => g.code === item.gameCode)?.name ?? item.gameCode
  })))

  const rouletteHistory = computed(() => (roulette.value?.recentHistory ?? [])
    .map(r => r.winningNumber).filter((n): n is number => n != null).slice(0, 10))
  const rouletteBetting = computed(() => (roulette.value?.round?.betCloseAtMs ?? 0) > now.value + rouletteOffset)
  const rouletteLeft = computed(() => {
    const round = roulette.value?.round
    if (!round) return 0
    const end = rouletteBetting.value ? round.betCloseAtMs : round.nextRoundAtMs
    return Math.max(0, Math.ceil((end - now.value - rouletteOffset) / 1000))
  })
  const rouletteDashOffset = computed(() => rouletteBetting.value
    ? 326.7 * (1 - Math.min(1, rouletteLeft.value / (roulette.value?.bettingSeconds || 1))) : 0)

  const issue = computed(() => lottery.value?.currentIssue)
  const lotteryIssue = computed(() => issue.value?.issueNo ?? '—')
  const lotteryBet = computed(() => issue.value?.totalBet?.toLocaleString('zh-CN') ?? '—')
  const lotteryCd = computed(() => {
    if (!issue.value) return '--:--'
    const seconds = Math.ceil((issue.value.closeAtMs - now.value - lotteryOffset) / 1000)
    return seconds <= 0 ? '已封盘' : pad(Math.floor(seconds / 60)) + ':' + pad(seconds % 60)
  })
  const lotteryLastReds = computed(() => latest.value?.redBalls ?? [])
  const lotteryLastBlue = computed(() => latest.value?.blueBall)
  const beadStats = computed(() => ({
    B: beadCells.value.filter(x => x === 'B').length,
    P: beadCells.value.filter(x => x === 'P').length,
    T: beadCells.value.filter(x => x === 'T').length,
    total: beadCells.value.length
  }))

  async function refresh() {
    if (document.hidden || loading) return
    loading = true
    const user = authState.user?.userId
    try {
      await Promise.allSettled([
        http<Record<string, number>>('/api/lobby/online')
          .then(rows => { counts.value = rows }).catch(() => { counts.value = {} }),
        http<Payout[]>('/api/lobby/payouts')
          .then(rows => { payouts.value = rows }).catch(() => { payouts.value = [] }),
        http<RouletteState>('/api/roulette/state').then(state => {
          rouletteOffset = state.serverTimeMs - Date.now()
          roulette.value = state
        }).catch(() => { roulette.value = undefined }),
        http<LotteryConfig>('/api/lottery/config').then(cfg => {
          lotteryOffset = cfg.serverTimeMs - Date.now()
          lottery.value = cfg
        }).catch(() => { lottery.value = undefined }),
        http<Issue[]>('/api/lottery/issues?limit=1')
          .then(rows => { latest.value = rows[0] }).catch(() => { latest.value = undefined }),
        user && isLoggedIn() ? http<{ winner: string }[]>('/api/baccarat/history?limit=72')
          .then(rows => {
            if (authState.user?.userId === user) {
              beadCells.value = rows.slice().reverse().map(row =>
                row.winner === 'BANKER' ? 'B' : row.winner === 'PLAYER' ? 'P' : 'T')
            }
          }).catch(() => { beadCells.value = [] }) : (beadCells.value = [])
      ])
    } finally {
      loading = false
    }
  }

  let clock: number
  let poll: number
  onMounted(() => {
    void refresh()
    clock = window.setInterval(() => {
      if (!document.hidden) now.value = Date.now()
    }, 1000)
    poll = window.setInterval(refresh, 15_000)
    document.addEventListener('visibilitychange', refresh)
  })
  onUnmounted(() => {
    window.clearInterval(clock)
    window.clearInterval(poll)
    document.removeEventListener('visibilitychange', refresh)
  })
  return { online, tickerItems, rouletteHistory, rouletteBetting, rouletteLeft, rouletteDashOffset,
    lotteryIssue, lotteryBet, lotteryCd, lotteryLastReds, lotteryLastBlue, beadCells, beadStats }
}
