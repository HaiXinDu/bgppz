<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  WzBadge,
  WzButton,
  WzChipSelector,
  WzEmpty,
  WzFairVerifier,
  WzIcon,
  useServerClock
} from '@wz/ui'
import GameShell from '../components/GameShell.vue'
import MahjongMeldGroup from '../components/mahjong/MahjongMeldGroup.vue'
import MahjongSeatPlaque from '../components/mahjong/MahjongSeatPlaque.vue'
import MahjongTile from '../components/mahjong/MahjongTile.vue'
import { authState, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ensureGameAuth, syncGameBalance } from '../lib/gameAuth'
import { ApiError, http } from '../lib/http'
import { useStompChannel } from '../lib/stomp'

interface FanGuideItem {
  name: string
  fan: string
  rule: string
}

interface MahjongConfigView {
  gameCode: string
  name: string
  enabled: boolean
  minBet: number
  maxBet: number
  maxPayout: number
  basePresets: number[]
  fanGuide: FanGuideItem[]
}

interface WaitingTableSummary {
  tableId: string
  roomCode: string
  baseScore: number
  seated: number
  humans: number
}

interface MeldView {
  type: string
  tile: string
  fromSeat: number
}

interface SeatView {
  seat: number
  occupied: boolean
  nickname: string | null
  robot: boolean
  ready: boolean
  score: number
  handSize: number
  hand: string[]
  melds: MeldView[]
  discards: string[]
  delta: number
}

interface MahjongTableView {
  tableId: string
  roomCode: string
  status: 'WAITING' | 'PLAYING' | 'SETTLED' | string
  baseScore: number
  practice: boolean
  roundNo: number
  mySeat: number
  dealerSeat: number
  matchId: string | null
  phase: 'WAITING' | 'PLAYING' | 'CLAIMING' | 'SETTLED' | string
  currentSeat: number
  wallRemaining: number
  lastDrawnTile: string | null
  lastDiscardSeat: number | null
  lastDiscardTile: string | null
  canZimo: boolean
  legalKongs: string[]
  pendingActions: string[]
  tingTiles: string[]
  winnerSeat: number | null
  loserSeat: number | null
  winType: string | null
  fanNames: string[]
  multiplier: number
  turnDeadlineMs: number
  serverTimeMs: number
  seedCommit: string | null
  serverSeed: string | null
  myCoin: number | null
  seats: SeatView[]
}

const CN_NUMS = ['一', '二', '三', '四', '五', '六', '七', '八', '九']
const SUIT_LABEL: Record<string, string> = { W: '万', T: '条', B: '筒' }
const WINDS = ['东', '南', '西', '北']

const router = useRouter()
const config = ref<MahjongConfigView | null>(null)
const waitingTables = ref<WaitingTableSummary[]>([])
const table = ref<MahjongTableView | null>(null)
const baseScore = ref(5)
const roomCodeInput = ref('')
const selectedIndex = ref<number | null>(null)
const hoveredTile = ref<string | null>(null)
const settleCollapsed = ref(false)
const busy = ref(false)
const error = ref('')

const clock = useServerClock(500)
let pollTimer: number | undefined

const loggedIn = computed(() => isLoggedIn() && !!authState.user)
const turnRemainSec = computed(() => clock.remainSeconds(table.value?.turnDeadlineMs))
const isEnabled = computed(() => config.value?.enabled ?? true)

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
const myHandEntries = computed(() => {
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

const activeHighlightTile = computed(() => {
  if (hoveredTile.value) return hoveredTile.value
  if (selectedIndex.value !== null && mySeatView.value?.hand[selectedIndex.value]) {
    return mySeatView.value.hand[selectedIndex.value]
  }
  return null
})

function tileFullLabel(code: string): string {
  const n = Number(code.slice(1))
  const rankText = CN_NUMS[n - 1] ?? code.slice(1)
  return rankText + (SUIT_LABEL[code[0]] ?? code[0])
}

function applyTableView(next: MahjongTableView | null) {
  const prevPhase = table.value?.phase
  const prevRound = table.value?.roundNo
  table.value = next
  if (next) {
    clock.syncServerTime(next.serverTimeMs)
    if (next.myCoin !== null && next.myCoin !== undefined) {
      updateCoinBalance(next.myCoin)
    }
    selectedIndex.value = null
    if (next.phase !== 'SETTLED' || prevPhase !== 'SETTLED' || prevRound !== next.roundNo) {
      settleCollapsed.value = false
    }
  }
}

const stomp = useStompChannel<MahjongTableView>('/user/queue/mahjong', applyTableView)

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
  if (!ensureGameAuth(router, '/games/mahjong')) return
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

function startPractice() {
  return enterTable(() => http<MahjongTableView>('/api/mahjong/practice', { body: { baseScore: baseScore.value } }))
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

async function fillBotsAndStart() {
  if (!table.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    applyTableView(await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}/fill-bots`, { body: {} }))
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '操作失败'
  } finally {
    busy.value = false
  }
}

async function readyNextRound() {
  if (!table.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    applyTableView(await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}/ready`, { body: {} }))
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '准备失败'
  } finally {
    busy.value = false
  }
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

async function doDiscard(code: string) {
  if (!table.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    applyTableView(
      await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}/discard`, {
        body: { tile: code }
      })
    )
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '出牌失败'
  } finally {
    busy.value = false
  }
}

async function doZimo() {
  if (!table.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    applyTableView(await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}/zimo`, { body: {} }))
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '操作失败'
  } finally {
    busy.value = false
  }
}

async function doKong(tile: string) {
  if (!table.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    applyTableView(
      await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}/kong`, { body: { tile } })
    )
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '杠牌失败'
  } finally {
    busy.value = false
  }
}

async function doClaim(action: string) {
  if (!table.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    applyTableView(
      await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}/claim`, {
        body: { action }
      })
    )
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '响应操作失败'
  } finally {
    busy.value = false
  }
}

function claimLabel(action: string): string {
  switch (action) {
    case 'HU': return '胡'
    case 'KONG': return '明杠'
    case 'PONG': return '碰'
    case 'PASS': return '过'
    default: return action
  }
}

async function pollStep() {
  if (document.hidden) return
  if (table.value && !stomp.connected.value) {
    try {
      applyTableView(await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}`))
    } catch {
      // ignore polling error
    }
  } else if (!table.value) {
    try {
      waitingTables.value = await http<WaitingTableSummary[]>('/api/mahjong/tables')
    } catch {
      // ignore
    }
  }
}

watch(loggedIn, (val) => {
  if (val) stomp.connect()
  else stomp.disconnect()
})

onMounted(async () => {
  await loadLobby()
  if (loggedIn.value) stomp.connect()
  clock.start()
  pollTimer = window.setInterval(pollStep, 1500)
})

onUnmounted(() => {
  clock.stop()
  if (pollTimer) window.clearInterval(pollTimer)
})
</script>

<template>
  <GameShell
    title="欢乐麻将 · 推倒胡"
    subtitle="108 张万条筒纯牌型 · 碰杠胡与自摸 · 支持四人房、人机秒开与全盘验牌"
    icon="mahjong"
    :enabled="isEnabled"
    :error="error"
    :ws-connected="stomp.connected.value"
    :compact="!!table"
    :max-width="table ? '1180px' : '1020px'"
    rules-title="番型表与规则"
  >
    <!-- 大厅选房模式 -->
    <div v-if="!table" class="mj-lobby-stack">
      <div class="mj-hero-card">
        <div class="lobby-head">
          <div>
            <span class="kicker">TUI DAO HU · 4 PLAYERS</span>
            <h2>四人推倒胡选房</h2>
          </div>
          <WzBadge tone="gold" class="tabular">单局封顶 {{ config?.maxPayout ?? 50000 }} 蛙币</WzBadge>
        </div>

        <WzChipSelector
          v-model="baseScore"
          :options="config?.basePresets ?? [1, 2, 5, 10, 20, 50]"
          label="底分"
          unit="币"
          :disabled="busy || !isEnabled"
        />

        <div class="entry-grid">
          <WzButton variant="primary" size="lg" :disabled="busy || !isEnabled" @click="startPractice">
            <WzIcon name="bot" :size="16" />
            <span>人机练习 · 秒开</span>
          </WzButton>
          <WzButton variant="emerald" size="lg" :disabled="busy || !isEnabled" @click="quickJoin">
            <WzIcon name="play" :size="16" />
            <span>快速匹配 · 真人场</span>
          </WzButton>
        </div>

        <div class="friend-row">
          <input
            v-model="roomCodeInput"
            maxlength="6"
            inputmode="numeric"
            placeholder="输入 6 位麻将房号"
            class="room-input tabular"
            :disabled="busy || !isEnabled"
            @keyup.enter="joinByCode()"
          />
          <WzButton variant="secondary" :disabled="busy || !isEnabled" @click="joinByCode()">加入房间</WzButton>
          <WzButton variant="ghost" :disabled="busy || !isEnabled" @click="createFriendRoom">创建好友房</WzButton>
        </div>
      </div>

      <div class="waiting-card">
        <div class="wait-head">
          <h3>正在等人的麻将桌</h3>
          <span class="side-count tabular">{{ waitingTables.length }} 桌</span>
        </div>
        <div v-if="waitingTables.length" class="wait-list">
          <div v-for="w in waitingTables" :key="w.tableId" class="wait-row">
            <div>
              <strong class="tabular">房号 {{ w.roomCode }}</strong>
              <small class="tabular">底分 {{ w.baseScore }} 蛙币 · {{ w.humans }}/4 人</small>
            </div>
            <WzButton size="sm" variant="emerald" :disabled="busy || !isEnabled" @click="joinByCode(w.roomCode)">
              加入
            </WzButton>
          </div>
        </div>
        <WzEmpty v-else icon="mahjong" title="暂无等待中的真人麻将桌" description="可先用「人机练习」秒开体验，或创建好友房邀请牌友。" />
      </div>
    </div>

    <!-- 2.5D 四人麻将牌桌模式 -->
    <div v-else class="mj-wood-rail">
      <div class="mj-felt-table">
        <!-- 顶部浮动信息与离开按钮 -->
        <div class="corner-hud">
          <div class="room-pill tabular">
            <span class="rp-code">房号 {{ table.roomCode }}</span>
            <span>{{ table.practice ? '人机练习' : `底分 ${table.baseScore} 币` }}</span>
          </div>
          <div class="hud-right-tools">
            <button
              v-if="table.phase === 'SETTLED' && settleCollapsed"
              type="button"
              class="corner-btn gold"
              @click="settleCollapsed = false"
            >
              查看结算
            </button>
            <button type="button" class="corner-btn" :disabled="busy" @click="leaveTable">离开牌桌</button>
          </div>
        </div>

        <!-- 对家（北/上方，鸣牌与立牌同一行防止下推） -->
        <div class="seat-top-area">
          <div class="top-seat-row">
            <MahjongSeatPlaque
              :seat="topSeat"
              :wind="windForSeat(topSeat?.seat)"
              :is-dealer="!!topSeat && table.dealerSeat === topSeat.seat"
              :active="table.currentSeat === topSeat?.seat"
              align="center"
            />
            <div v-if="topSeat?.handSize" class="opp-rack-top" aria-hidden="true">
              <span v-for="n in Math.min(topSeat.handSize, 14)" :key="n" class="back-tile-top"></span>
            </div>
            <MahjongMeldGroup
              v-if="topSeat?.melds.length"
              :melds="topSeat.melds"
              :hovered-tile="activeHighlightTile"
              compact
              @hover-tile="hoveredTile = $event"
            />
          </div>
        </div>

        <!-- 中央对弈空间：左家 + (3×3 牌河与罗盘) + 右家 -->
        <div class="table-middle">
          <!-- 上家（左） -->
          <div class="seat-side left">
            <MahjongSeatPlaque
              :seat="leftSeat"
              :wind="windForSeat(leftSeat?.seat)"
              :is-dealer="!!leftSeat && table.dealerSeat === leftSeat.seat"
              :active="table.currentSeat === leftSeat?.seat"
            />
            <div v-if="leftSeat?.handSize" class="opp-rack-side" aria-hidden="true">
              <span v-for="n in Math.min(leftSeat.handSize, 13)" :key="n" class="back-tile-side"></span>
            </div>
            <MahjongMeldGroup
              v-if="leftSeat?.melds.length"
              :melds="leftSeat.melds"
              :hovered-tile="activeHighlightTile"
              compact
              @hover-tile="hoveredTile = $event"
            />
          </div>

          <!-- 3×3 牌河与中央东南西北罗盘 -->
          <div class="center-playfield">
            <!-- 对家牌河 -->
            <div class="river river-north" :class="{ active: table.currentSeat === topSeat?.seat }">
              <MahjongTile
                v-for="(t, i) in topSeat?.discards ?? []"
                :key="`n-${i}`"
                :code="t"
                size="river"
                :highlighted="activeHighlightTile === t"
                :latest="isLatestDiscard(topSeat?.seat, i, topSeat?.discards.length ?? 0)"
                @hover="hoveredTile = $event"
              />
            </div>

            <!-- 上家牌河 -->
            <div class="river river-west" :class="{ active: table.currentSeat === leftSeat?.seat }">
              <MahjongTile
                v-for="(t, i) in leftSeat?.discards ?? []"
                :key="`w-${i}`"
                :code="t"
                size="river"
                :highlighted="activeHighlightTile === t"
                :latest="isLatestDiscard(leftSeat?.seat, i, leftSeat?.discards.length ?? 0)"
                @hover="hoveredTile = $event"
              />
            </div>

            <!-- 正中央黄铜风位罗盘 -->
            <div class="wind-compass">
              <span class="cw cw-n" :class="{ on: table.currentSeat === topSeat?.seat }">{{ windForSeat(topSeat?.seat) }}</span>
              <span class="cw cw-e" :class="{ on: table.currentSeat === rightSeat?.seat }">{{ windForSeat(rightSeat?.seat) }}</span>
              <span class="cw cw-s" :class="{ on: table.currentSeat === mySeatView?.seat }">{{ windForSeat(mySeatView?.seat) }}</span>
              <span class="cw cw-w" :class="{ on: table.currentSeat === leftSeat?.seat }">{{ windForSeat(leftSeat?.seat) }}</span>

              <div class="compass-core">
                <template v-if="table.phase === 'WAITING'">
                  <span class="compass-status">等待开局</span>
                  <small class="compass-wall tabular">第 {{ table.roundNo }} 局</small>
                </template>
                <template v-else-if="table.phase === 'SETTLED'">
                  <span class="compass-status">本局结算</span>
                  <small class="compass-wall tabular">余 {{ table.wallRemaining }} 张</small>
                </template>
                <template v-else>
                  <strong class="compass-timer tabular" :class="{ urgent: turnRemainSec <= 5 }">{{ turnRemainSec }}</strong>
                  <span class="compass-status">
                    {{
                      table.phase === 'CLAIMING'
                        ? '碰杠胡响应'
                        : isMyTurn
                          ? '轮到你出牌'
                          : `${table.seats[table.currentSeat]?.nickname ?? '对手'}出牌`
                    }}
                  </span>
                  <small class="compass-wall tabular">第 {{ table.roundNo }} 局 · 余 {{ table.wallRemaining }}</small>
                </template>
              </div>

              <WzButton
                v-if="table.phase === 'WAITING' && table.seats.filter((s) => s.occupied).length < 4"
                variant="primary"
                size="sm"
                class="fill-bots-btn"
                :disabled="busy"
                @click="fillBotsAndStart"
              >
                补齐机器人开局
              </WzButton>
            </div>

            <!-- 下家牌河 -->
            <div class="river river-east" :class="{ active: table.currentSeat === rightSeat?.seat }">
              <MahjongTile
                v-for="(t, i) in rightSeat?.discards ?? []"
                :key="`e-${i}`"
                :code="t"
                size="river"
                :highlighted="activeHighlightTile === t"
                :latest="isLatestDiscard(rightSeat?.seat, i, rightSeat?.discards.length ?? 0)"
                @hover="hoveredTile = $event"
              />
            </div>

            <!-- 自家牌河 -->
            <div class="river river-south" :class="{ active: table.currentSeat === mySeatView?.seat }">
              <MahjongTile
                v-for="(t, i) in mySeatView?.discards ?? []"
                :key="`s-${i}`"
                :code="t"
                size="river"
                :highlighted="activeHighlightTile === t"
                :latest="isLatestDiscard(mySeatView?.seat, i, mySeatView?.discards.length ?? 0)"
                @hover="hoveredTile = $event"
              />
            </div>
          </div>

          <!-- 下家（右） -->
          <div class="seat-side right">
            <MahjongSeatPlaque
              :seat="rightSeat"
              :wind="windForSeat(rightSeat?.seat)"
              :is-dealer="!!rightSeat && table.dealerSeat === rightSeat.seat"
              :active="table.currentSeat === rightSeat?.seat"
              align="right"
            />
            <div v-if="rightSeat?.handSize" class="opp-rack-side" aria-hidden="true">
              <span v-for="n in Math.min(rightSeat.handSize, 13)" :key="n" class="back-tile-side"></span>
            </div>
            <MahjongMeldGroup
              v-if="rightSeat?.melds.length"
              :melds="rightSeat.melds"
              :hovered-tile="activeHighlightTile"
              compact
              @hover-tile="hoveredTile = $event"
            />
          </div>
        </div>

        <!-- 听牌提示与悬浮操作印章 -->
        <div class="floating-dock">
          <div v-if="table.tingTiles.length" class="ting-tray">
            <span class="ting-badge">听</span>
            <div class="ting-tiles">
              <MahjongTile
                v-for="t in table.tingTiles"
                :key="t"
                :code="t"
                size="tiny"
                :highlighted="activeHighlightTile === t"
                @hover="hoveredTile = $event"
              />
            </div>
          </div>

          <div
            v-if="(isMyTurn && (table.canZimo || table.legalKongs.length || selectedIndex !== null)) || table.pendingActions.length"
            class="seal-actions"
          >
            <template v-if="isMyTurn">
              <button v-if="table.canZimo" type="button" class="seal-btn seal-win" :disabled="busy" @click="doZimo">
                自摸胡
              </button>
              <button
                v-for="k in table.legalKongs"
                :key="k"
                type="button"
                class="seal-btn seal-kong"
                :disabled="busy"
                @click="doKong(k)"
              >
                杠 {{ tileFullLabel(k) }}
              </button>
              <button
                v-if="selectedIndex !== null && mySeatView?.hand[selectedIndex]"
                type="button"
                class="seal-btn seal-discard"
                :disabled="busy"
                @click="doDiscard(mySeatView.hand[selectedIndex])"
              >
                打出 {{ tileFullLabel(mySeatView.hand[selectedIndex]) }}
              </button>
            </template>

            <template v-if="table.pendingActions.length">
              <button
                v-for="act in table.pendingActions"
                :key="act"
                type="button"
                class="seal-btn"
                :class="act === 'HU' ? 'seal-win' : act === 'KONG' ? 'seal-kong' : act === 'PONG' ? 'seal-pong' : 'seal-pass'"
                :disabled="busy"
                @click="doClaim(act)"
              >
                {{ claimLabel(act) }}
              </button>
            </template>
          </div>
        </div>

        <!-- 自己信息与直立手牌台（同一水平行：左铭牌 · 中手牌 · 右鸣牌） -->
        <div class="my-seat-dock">
          <div class="my-plaque-col">
            <MahjongSeatPlaque
              :seat="mySeatView"
              :wind="windForSeat(mySeatView?.seat)"
              :is-dealer="!!mySeatView && table.dealerSeat === mySeatView.seat"
              :active="table.currentSeat === mySeatView?.seat"
            />
          </div>

          <div class="my-hand-rack">
            <MahjongTile
              v-for="entry in myHandEntries"
              :key="`${entry.idx}-${entry.code}`"
              :code="entry.code"
              size="hand"
              :interactive="isMyTurn && !busy"
              :selected="selectedIndex === entry.idx"
              :drawn="entry.isDrawn"
              :highlighted="activeHighlightTile === entry.code"
              :disabled="!isMyTurn || busy"
              @click="onTileClick(entry.idx, entry.code)"
              @hover="hoveredTile = $event"
            />
          </div>

          <MahjongMeldGroup
            v-if="mySeatView?.melds.length"
            :melds="mySeatView.melds"
            :hovered-tile="activeHighlightTile"
            compact
            @hover-tile="hoveredTile = $event"
          />
        </div>

        <!-- 居中玻璃态结算弹窗 -->
        <div v-if="table.phase === 'SETTLED' && !settleCollapsed" class="settle-overlay">
          <div class="settle-modal">
            <div class="settle-head">
              <h3>
                {{
                  table.winType === 'DRAW'
                    ? '荒庄流局'
                    : `${table.seats[table.winnerSeat ?? 0]?.nickname ?? '胜者'} ${table.winType === 'ZIMO' ? '自摸胡' : '点炮胡'} · ×${table.multiplier}`
                }}
              </h3>
              <div v-if="table.fanNames.length" class="fan-tags">
                <WzBadge v-for="f in table.fanNames" :key="f" tone="gold">{{ f }}</WzBadge>
              </div>
            </div>

            <div class="settle-seats">
              <div v-for="s in table.seats" :key="s.seat" class="settle-seat">
                <div class="ss-top">
                  <strong>{{ s.nickname ?? `座位 ${s.seat + 1}` }}</strong>
                  <span class="tabular" :class="{ win: s.delta > 0, loss: s.delta < 0 }">
                    {{ s.delta > 0 ? '+' : '' }}{{ s.delta }}
                  </span>
                </div>
                <div class="ss-hand">
                  <MahjongTile
                    v-for="(t, i) in s.hand"
                    :key="i"
                    :code="t"
                    size="tiny"
                  />
                </div>
              </div>
            </div>

            <WzFairVerifier
              v-if="table.seedCommit"
              encoding="hex"
              :seed-commit="table.seedCommit"
              :server-seed="table.serverSeed"
              title="本局麻将牌墙 SHA-256 验算"
            />

            <div class="settle-actions">
              <WzButton variant="primary" :disabled="busy" @click="readyNextRound">再来一局</WzButton>
              <WzButton variant="ghost" @click="settleCollapsed = true">查看桌面</WzButton>
              <WzButton variant="secondary" :disabled="busy" @click="leaveTable">返回大厅</WzButton>
            </div>
          </div>
        </div>
      </div>
    </div>

    <template #rules>
      <div class="fan-guide">
        <div v-for="item in config?.fanGuide ?? []" :key="item.name" class="fan-item">
          <div class="fi-top">
            <strong>{{ item.name }}</strong>
            <WzBadge tone="gold">{{ item.fan }}</WzBadge>
          </div>
          <small>{{ item.rule }}</small>
        </div>
      </div>
    </template>
  </GameShell>
</template>

<style scoped>
.mj-lobby-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.mj-hero-card {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 24px 26px;
  border-radius: 26px;
  border: 1px solid rgba(245, 196, 105, 0.16);
  background:
    radial-gradient(620px 240px at 50% 10%, rgba(30, 128, 86, 0.24), transparent 70%),
    linear-gradient(175deg, #0b261b 0%, #071610 100%);
  box-shadow: var(--shadow-lg);
}

.lobby-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.kicker {
  display: block;
  margin-bottom: 4px;
  color: var(--accent-gold);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.14em;
}

.lobby-head h2 {
  margin: 0;
  font-size: 22px;
  font-weight: 800;
  letter-spacing: -0.02em;
}

.entry-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.friend-row {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.room-input {
  flex: 1;
  min-width: 150px;
  height: 38px;
  padding: 0 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: rgba(6, 16, 12, 0.58);
  color: var(--text-primary);
  font-size: 13px;
}

.waiting-card {
  padding: 18px 20px;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
}

.wait-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}

.wait-head h3 {
  margin: 0;
  font-size: 14.5px;
  font-weight: 700;
}

.side-count {
  color: var(--text-muted);
  font-size: 12px;
}

.wait-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.wait-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 12px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.wait-row strong {
  display: block;
  font-size: 13px;
}

.wait-row small {
  color: var(--text-muted);
  font-size: 11.5px;
}

/* 红木翡翠 2.5D 四人麻将台 */
.mj-wood-rail {
  padding: 10px;
  border-radius: 32px;
  border: 1px solid rgba(245, 196, 105, 0.28);
  background: linear-gradient(155deg, #4a2a19 0%, #27140b 48%, #160a06 100%);
  box-shadow:
    inset 0 2px 3px rgba(255, 224, 178, 0.16),
    inset 0 -3px 8px rgba(0, 0, 0, 0.72),
    0 24px 56px rgba(0, 0, 0, 0.65);
}

.mj-felt-table {
  position: relative;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 4px;
  height: clamp(490px, calc(100dvh - 134px), 690px);
  min-height: 0;
  padding: 10px 16px 12px;
  border-radius: 24px;
  border: 1.5px solid rgba(245, 196, 105, 0.3);
  background:
    radial-gradient(560px 320px at 50% 44%, rgba(42, 184, 122, 0.24), transparent 72%),
    radial-gradient(960px 560px at 50% 50%, rgba(14, 68, 46, 0.64), transparent 82%),
    repeating-radial-gradient(circle at 50% 50%, rgba(255, 255, 255, 0.012) 0 1px, transparent 1px 4px),
    linear-gradient(175deg, #0b2d20 0%, #061710 100%);
  box-shadow: inset 0 0 0 1px rgba(245, 196, 105, 0.1), inset 0 22px 54px rgba(0, 0, 0, 0.45);
  overflow: hidden;
}

.corner-hud {
  position: absolute;
  top: 10px;
  left: 14px;
  right: 14px;
  z-index: 8;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  pointer-events: none;
}

.room-pill,
.hud-right-tools {
  pointer-events: auto;
}

.room-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 4px 12px;
  border-radius: 999px;
  border: 1px solid rgba(245, 196, 105, 0.22);
  background: rgba(4, 12, 9, 0.56);
  color: var(--text-secondary);
  font-size: 11.5px;
}

.rp-code {
  color: var(--accent-gold-hi);
  font-weight: 800;
}

.hud-right-tools {
  display: flex;
  align-items: center;
  gap: 8px;
}

.corner-btn {
  height: 28px;
  padding: 0 12px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  background: rgba(4, 12, 9, 0.56);
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
}

.corner-btn:hover:not(:disabled) {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.corner-btn.gold {
  border-color: var(--accent-gold);
  color: var(--accent-gold-hi);
}

/* 对家区 */
.seat-top-area {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.top-seat-row {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 14px;
  flex-wrap: wrap;
}

.opp-rack-top {
  display: inline-flex;
  gap: 3px;
  padding: 4px 7px;
  border-radius: 8px;
  background: rgba(3, 10, 7, 0.35);
}

.back-tile-top {
  width: 20px;
  height: 28px;
  border-radius: 4px;
  border: 1px solid rgba(255, 255, 255, 0.16);
  border-top: 3px solid #299465;
  background: linear-gradient(180deg, #1b7d53 0%, #104d33 100%);
  box-shadow: 0 2px 0 #07281a;
}

/* 中央三列空间 */
.table-middle {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: 165px minmax(0, 1fr) 165px;
  align-items: center;
  gap: 8px;
}

.seat-side {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.seat-side.left {
  align-items: flex-start;
}

.seat-side.right {
  align-items: flex-end;
}

.opp-rack-side {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 5px;
  border-radius: 8px;
  background: rgba(3, 10, 7, 0.32);
}

.back-tile-side {
  width: 28px;
  height: 11px;
  border-radius: 3px;
  border: 1px solid rgba(255, 255, 255, 0.16);
  border-left: 4px solid #299465;
  background: linear-gradient(90deg, #1b7d53 0%, #104d33 100%);
  box-shadow: 0 2px 0 #07281a;
}

/* 3x3 牌河与中心罗盘 */
.center-playfield {
  display: grid;
  grid-template-columns: minmax(110px, 1fr) 144px minmax(110px, 1fr);
  grid-template-rows: minmax(46px, auto) 144px minmax(46px, auto);
  grid-template-areas:
    '. north .'
    'west compass east'
    '. south .';
  align-items: center;
  justify-items: center;
  gap: 6px;
}

.river {
  display: grid;
  grid-template-columns: repeat(6, auto);
  gap: 4px;
  min-height: 40px;
  padding: 2px;
}

.river-north {
  grid-area: north;
  align-self: end;
}

.river-south {
  grid-area: south;
  align-self: start;
}

.river-west {
  grid-area: west;
  grid-template-columns: repeat(4, auto);
  justify-self: end;
}

.river-east {
  grid-area: east;
  grid-template-columns: repeat(4, auto);
  justify-self: start;
}

/* 正中东南西北罗盘 */
.wind-compass {
  grid-area: compass;
  position: relative;
  width: 144px;
  height: 144px;
  display: grid;
  place-items: center;
  border-radius: 20px;
  border: 2px solid rgba(245, 196, 105, 0.38);
  background:
    radial-gradient(circle, #13281e 0%, #08120e 82%);
  box-shadow:
    inset 0 0 22px rgba(0, 0, 0, 0.72),
    0 12px 28px rgba(0, 0, 0, 0.55);
}

.cw {
  position: absolute;
  width: 24px;
  height: 24px;
  display: grid;
  place-items: center;
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.05);
  color: rgba(240, 245, 242, 0.42);
  font-size: 11px;
  font-weight: 800;
  transition: all 180ms ease;
}

.cw.on {
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold));
  color: var(--text-ink);
  box-shadow: 0 0 14px rgba(245, 196, 105, 0.65);
}

.cw-n { top: 6px; left: 50%; transform: translateX(-50%); }
.cw-s { bottom: 6px; left: 50%; transform: translateX(-50%); }
.cw-w { left: 6px; top: 50%; transform: translateY(-50%); }
.cw-e { right: 6px; top: 50%; transform: translateY(-50%); }

.compass-core {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  text-align: center;
  padding: 0 20px;
}

.compass-timer {
  font-size: 28px;
  font-weight: 900;
  line-height: 1;
  color: var(--accent-gold-hi);
  text-shadow: 0 0 16px rgba(245, 196, 105, 0.45);
}

.compass-timer.urgent {
  color: #ff6b78;
  text-shadow: 0 0 16px rgba(255, 93, 108, 0.6);
}

.compass-status {
  font-size: 11px;
  font-weight: 700;
  color: var(--text-primary);
}

.compass-wall {
  color: var(--text-muted);
  font-size: 10px;
}

.fill-bots-btn {
  position: absolute;
  bottom: -16px;
  z-index: 6;
  white-space: nowrap;
}

/* 悬浮听牌与印章操作按钮（绝对浮在牌河下方、手牌上方，不占固定行高） */
.floating-dock {
  position: absolute;
  left: 50%;
  bottom: 96px;
  transform: translateX(-50%);
  z-index: 15;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  flex-wrap: wrap;
  max-width: calc(100% - 32px);
  pointer-events: none;
}

.ting-tray,
.seal-actions {
  pointer-events: auto;
}

.ting-tray {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 5px 10px;
  border-radius: 14px;
  border: 1px solid rgba(46, 229, 157, 0.45);
  background: rgba(6, 20, 14, 0.85);
  backdrop-filter: blur(8px);
}

.ting-badge {
  width: 24px;
  height: 24px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: var(--accent-win);
  color: var(--text-ink);
  font-size: 12px;
  font-weight: 900;
}

.ting-tiles {
  display: flex;
  gap: 4px;
}

.seal-actions {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  flex-wrap: wrap;
}

.seal-btn {
  height: 42px;
  padding: 0 22px;
  border-radius: 999px;
  border: 1.5px solid rgba(245, 196, 105, 0.6);
  color: #fff;
  font-size: 15px;
  font-weight: 900;
  letter-spacing: 0.06em;
  cursor: pointer;
  box-shadow: 0 4px 0 rgba(0, 0, 0, 0.55), 0 8px 20px rgba(0, 0, 0, 0.45);
  transition: transform 140ms var(--ease-snappy), filter 140ms ease;
}

.seal-btn:hover:not(:disabled) {
  transform: translateY(-2px) scale(1.04);
  filter: brightness(1.08);
}

.seal-btn:active:not(:disabled) {
  transform: translateY(1px);
}

.seal-win {
  border-color: #ffe291;
  background: linear-gradient(165deg, #e83b4a 0%, #a41928 100%);
  animation: wz-win-burst 1.4s ease infinite;
}

.seal-kong {
  border-color: #ffe291;
  background: linear-gradient(165deg, #1d8a5c 0%, #0e5235 100%);
}

.seal-pong {
  border-color: #ffe291;
  background: linear-gradient(165deg, #2572c4 0%, #14437a 100%);
}

.seal-discard {
  border-color: #fff0b8;
  background: linear-gradient(180deg, #ffe291 0%, var(--accent-gold) 100%);
  color: var(--text-ink);
}

.seal-pass {
  border-color: rgba(255, 255, 255, 0.22);
  background: rgba(12, 18, 24, 0.86);
  color: var(--text-secondary);
}

/* 自家前排手牌台（同一水平行） */
.my-seat-dock {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  gap: 14px;
  flex-wrap: nowrap;
  padding-top: 2px;
}

.my-plaque-col {
  flex: none;
  padding-bottom: 6px;
}

.my-hand-rack {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  gap: 4px;
  padding: 18px 6px 2px;
  overflow-x: auto;
}

/* 居中结算遮罩弹窗 */
.settle-overlay {
  position: absolute;
  inset: 0;
  z-index: 25;
  display: grid;
  place-items: center;
  padding: 20px;
  background: rgba(4, 8, 12, 0.72);
  backdrop-filter: blur(8px);
}

.settle-modal {
  width: min(640px, 100%);
  max-height: 90%;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 22px;
  border-radius: 22px;
  border: 1.5px solid rgba(245, 196, 105, 0.55);
  background: radial-gradient(480px 140px at 50% 0%, rgba(245, 196, 105, 0.14), rgba(9, 13, 17, 0.96));
  box-shadow: 0 24px 60px rgba(0, 0, 0, 0.72);
  animation: wz-pop 200ms var(--ease-snappy);
}

.settle-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.settle-head h3 {
  margin: 0;
  font-size: 18px;
  font-weight: 800;
  color: var(--accent-gold-hi);
}

.fan-tags {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.settle-seats {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.settle-seat {
  padding: 10px 12px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
}

.ss-top {
  display: flex;
  justify-content: space-between;
  margin-bottom: 8px;
  font-size: 12.5px;
}

.ss-top .win { color: var(--accent-win); font-weight: 700; }
.ss-top .loss { color: var(--accent-loss); font-weight: 700; }

.ss-hand {
  display: flex;
  flex-wrap: wrap;
  gap: 3px;
}

.settle-actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.fan-guide {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.fan-item {
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.fi-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 4px;
}

.fan-item small {
  color: var(--text-muted);
  font-size: 12px;
}

@media (max-height: 820px) and (min-width: 641px) {
  .mj-felt-table {
    padding: 8px 14px 10px;
  }

  .center-playfield {
    grid-template-columns: minmax(100px, 1fr) 128px minmax(100px, 1fr);
    grid-template-rows: minmax(40px, auto) 128px minmax(40px, auto);
    gap: 4px;
  }

  .wind-compass {
    width: 128px;
    height: 128px;
  }

  .compass-timer {
    font-size: 24px;
  }

  .floating-dock {
    bottom: 82px;
  }

  .my-hand-rack {
    padding: 12px 4px 2px;
    gap: 4px;
  }
}

@media (max-width: 980px) {
  .corner-hud {
    position: static;
    pointer-events: auto;
  }

  .my-seat-dock {
    flex-wrap: wrap;
  }

  .table-middle {
    grid-template-columns: 1fr;
    gap: 12px;
  }

  .seat-side {
    flex-direction: row;
    align-items: center;
    justify-content: space-between;
  }

  .opp-rack-side {
    display: none;
  }

  .center-playfield {
    grid-template-columns: minmax(0, 1fr) 144px minmax(0, 1fr);
    grid-template-rows: auto 144px auto;
  }

  .wind-compass {
    width: 144px;
    height: 144px;
  }
}

@media (max-width: 640px) {
  .mj-wood-rail {
    padding: 5px;
    border-radius: 22px;
  }

  .mj-felt-table {
    height: auto;
    min-height: 540px;
    padding: 12px;
    border-radius: 18px;
  }

  .floating-dock {
    position: static;
    transform: none;
    max-width: 100%;
    pointer-events: auto;
  }

  .entry-grid,
  .settle-seats {
    grid-template-columns: 1fr;
  }

  .opp-rack-top {
    display: none;
  }

  .center-playfield {
    grid-template-columns: 1fr;
    grid-template-rows: auto;
    grid-template-areas:
      'north'
      'compass'
      'west'
      'east'
      'south';
  }

  .river-west,
  .river-east {
    grid-template-columns: repeat(6, auto);
    justify-self: center;
  }
}
</style>
