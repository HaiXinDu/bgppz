import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { authState, isLoggedIn, updateCoinBalance } from '../../lib/auth'
import { ensureGameAuth, syncGameBalance } from '../../lib/gameAuth'
import { ApiError, http } from '../../lib/http'
import {
  WINDS,
  type HandEntry,
  type MahjongConfigView,
  type MahjongTableView,
  type SeatView,
  type WaitingTableSummary
} from './types'
import { useMahjongChannel } from './useMahjongChannel'

export type MahjongBotLevel = 'EASY' | 'NORMAL' | 'HARD'

/**
 * 欢乐麻将页面核心状态与交互逻辑：
 * 选房/建房/入座、牌局视角映射、摸牌手牌排序、出牌/自摸/杠/碰杠胡响应与结算弹窗控制。
 */
export function useMahjongGame() {
  const router = useRouter()
  const config = ref<MahjongConfigView | null>(null)
  const waitingTables = ref<WaitingTableSummary[]>([])
  const table = ref<MahjongTableView | null>(null)
  const baseScore = ref(5)
  const botLevel = ref<MahjongBotLevel>('HARD')
  const roomCodeInput = ref('')
  const selectedIndex = ref<number | null>(null)
  const hoveredTile = ref<string | null>(null)
  const settleCollapsed = ref(false)
  const busy = ref(false)
  const error = ref('')

  const loggedIn = computed(() => isLoggedIn() && !!authState.user)
  const isEnabled = computed(() => config.value?.enabled ?? true)

  const channel = useMahjongChannel({
    loggedIn,
    table,
    waitingTables,
    onTableUpdate: applyTableView
  })

  function applyTableView(next: MahjongTableView | null) {
    const prevPhase = table.value?.phase
    const prevRound = table.value?.roundNo
    table.value = next
    if (next) {
      channel.syncServerTime(next.serverTimeMs)
      if (next.myCoin !== null && next.myCoin !== undefined) {
        updateCoinBalance(next.myCoin)
      }
      selectedIndex.value = null
      if (next.phase !== 'SETTLED' || prevPhase !== 'SETTLED' || prevRound !== next.roundNo) {
        settleCollapsed.value = false
      }
    }
  }

  function relativeSeat(offset: number): SeatView | null {
    if (!table.value || table.value.mySeat < 0) return null
    const idx = (table.value.mySeat + offset) % 4
    return table.value.seats[idx] ?? null
  }

  const mySeatView = computed(() => relativeSeat(0))
  const rightSeat = computed(() => relativeSeat(1))
  const topSeat = computed(() => relativeSeat(2))
  const leftSeat = computed(() => relativeSeat(3))

  function windForSeat(seatIndex: number | undefined): string {
    if (seatIndex === undefined || !table.value) return '东'
    const offset = (seatIndex - table.value.dealerSeat + 4) % 4
    return WINDS[offset] ?? '东'
  }

  function isLatestDiscard(seatIndex: number | undefined, idx: number, total: number): boolean {
    if (seatIndex === undefined || !table.value) return false
    return table.value.phase !== 'WAITING' && table.value.lastDiscardSeat === seatIndex && idx === total - 1
  }

  const isMyTurn = computed(() => {
    return !!table.value && table.value.phase === 'PLAYING' && table.value.currentSeat === table.value.mySeat
  })

  /**
   * 将新摸入的那张牌单独抽出置于最右侧，避免在有序手牌中间撕开间距。
   */
  const myHandEntries = computed<HandEntry[]>(() => {
    const hand = mySeatView.value?.hand ?? []
    const drawn = isMyTurn.value ? table.value?.lastDrawnTile : null
    const drawnIdx = drawn ? hand.lastIndexOf(drawn) : -1
    const entries = hand.map((code, idx) => ({ code, idx, isDrawn: idx === drawnIdx }))
    if (drawnIdx >= 0 && drawnIdx < entries.length - 1) {
      const [picked] = entries.splice(drawnIdx, 1)
      entries.push(picked)
    }
    return entries
  })

  const selectedTileCode = computed(() => {
    if (selectedIndex.value === null) return null
    return mySeatView.value?.hand[selectedIndex.value] ?? null
  })

  const activeHighlightTile = computed(() => {
    if (hoveredTile.value) return hoveredTile.value
    return selectedTileCode.value
  })

  async function loadLobby() {
    try {
      const [cfg, waiting] = await Promise.all([
        http<MahjongConfigView>('/api/mahjong/config'),
        http<WaitingTableSummary[]>('/api/mahjong/tables').catch(() => [])
      ])
      config.value = cfg
      waitingTables.value = waiting
      if (cfg.basePresets.length && !cfg.basePresets.includes(baseScore.value)) {
        baseScore.value = cfg.basePresets[Math.min(1, cfg.basePresets.length - 1)]
      }
    } catch (e) {
      error.value = e instanceof ApiError ? e.message : '加载麻将信息失败'
    }

    if (loggedIn.value) {
      await syncGameBalance()
      try {
        const active = await http<MahjongTableView | null>('/api/mahjong/tables/active')
        if (active) {
          applyTableView(active)
        }
      } catch {
        // ignore if not in table
      }
    }
  }

  async function enterTable(call: () => Promise<MahjongTableView>) {
    if (!ensureGameAuth(router)) return
    if (!isEnabled.value) return
    error.value = ''
    busy.value = true
    try {
      applyTableView(await call())
    } catch (e) {
      error.value = e instanceof ApiError ? e.message : '进入麻将桌失败'
    } finally {
      busy.value = false
    }
  }

  async function runTableAction(call: () => Promise<MahjongTableView>, fallbackMessage: string) {
    if (!table.value || busy.value) return
    busy.value = true
    error.value = ''
    try {
      applyTableView(await call())
    } catch (e) {
      error.value = e instanceof ApiError ? e.message : fallbackMessage
    } finally {
      busy.value = false
    }
  }

  function startPractice() {
    return enterTable(() =>
      http<MahjongTableView>('/api/mahjong/practice', { body: { baseScore: baseScore.value, level: botLevel.value } })
    )
  }

  function quickJoin() {
    return enterTable(() => http<MahjongTableView>('/api/mahjong/quick-join', { body: { baseScore: baseScore.value } }))
  }

  function createFriendRoom() {
    return enterTable(() => http<MahjongTableView>('/api/mahjong/friend-room', { body: { baseScore: baseScore.value } }))
  }

  function joinByCode(codeOverride?: string) {
    const code = (codeOverride ?? roomCodeInput.value).trim()
    if (!/^\d{6}$/.test(code)) {
      error.value = '请输入 6 位数字房号'
      return
    }
    return enterTable(() => http<MahjongTableView>('/api/mahjong/join-by-code', { body: { roomCode: code } }))
  }

  function fillBotsAndStart() {
    return runTableAction(
      () => http<MahjongTableView>(`/api/mahjong/tables/${table.value!.tableId}/fill-bots`, { body: {} }),
      '操作失败'
    )
  }

  function readyNextRound() {
    return runTableAction(
      () => http<MahjongTableView>(`/api/mahjong/tables/${table.value!.tableId}/ready`, { body: {} }),
      '准备失败'
    )
  }

  async function leaveTable() {
    if (!table.value || busy.value) return
    busy.value = true
    error.value = ''
    try {
      await http(`/api/mahjong/tables/${table.value.tableId}/leave`, { body: {} })
      table.value = null
      await loadLobby()
    } catch (e) {
      error.value = e instanceof ApiError ? e.message : '离开牌桌失败，请稍后重试'
    } finally {
      busy.value = false
    }
  }

  function onTileClick(idx: number, code: string) {
    if (!isMyTurn.value || busy.value) return
    if (selectedIndex.value === idx) {
      void doDiscard(code)
    } else {
      selectedIndex.value = idx
    }
  }

  function doDiscard(code: string) {
    return runTableAction(
      () => http<MahjongTableView>(`/api/mahjong/tables/${table.value!.tableId}/discard`, { body: { tile: code } }),
      '出牌失败'
    )
  }

  function doZimo() {
    return runTableAction(
      () => http<MahjongTableView>(`/api/mahjong/tables/${table.value!.tableId}/zimo`, { body: {} }),
      '操作失败'
    )
  }

  function doKong(tile: string) {
    return runTableAction(
      () => http<MahjongTableView>(`/api/mahjong/tables/${table.value!.tableId}/kong`, { body: { tile } }),
      '杠牌失败'
    )
  }

  function doClaim(action: string) {
    return runTableAction(
      () => http<MahjongTableView>(`/api/mahjong/tables/${table.value!.tableId}/claim`, { body: { action } }),
      '响应操作失败'
    )
  }

  onMounted(async () => {
    await loadLobby()
    channel.start()
  })

  return {
    config,
    waitingTables,
    table,
    baseScore,
    botLevel,
    roomCodeInput,
    selectedIndex,
    selectedTileCode,
    hoveredTile,
    settleCollapsed,
    busy,
    error,
    isEnabled,
    wsConnected: channel.connected,
    turnRemainSec: channel.turnRemainSec,
    mySeatView,
    rightSeat,
    topSeat,
    leftSeat,
    isMyTurn,
    myHandEntries,
    activeHighlightTile,
    windForSeat,
    isLatestDiscard,
    startPractice,
    quickJoin,
    createFriendRoom,
    joinByCode,
    fillBotsAndStart,
    readyNextRound,
    leaveTable,
    onTileClick,
    doDiscard,
    doZimo,
    doKong,
    doClaim
  }
}
