<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import PlayingCard from './components/PlayingCard.vue'
import coinIcon from './assets/coin.png'
import {
  bid,
  canAct,
  cancelTrustee,
  connect,
  disconnect,
  game,
  inviteLink,
  isMyTurn,
  leaveTable,
  pass,
  playSelected,
  redirectToLogin,
  requestHint,
  sendChat,
  startTrustee,
  toggleCard,
  toggleReady,
  type ActionView,
  type SeatView,
  type SwapView
} from './game'
import {
  sfxBid,
  sfxChat,
  sfxDeal,
  sfxPass,
  sfxPlay,
  sfxSelect,
  sfxSettle,
  sfxSweep,
  sfxTurn,
  sfxUrgentTick,
  soundMuted,
  toggleSound
} from './sound'
import { verifyTableDeal, type DealVerificationReport } from './verifyDeal'

const tick = ref(Date.now())
const showCounter = ref(false)
const showChat = ref(false)
const announce = ref('')
let timer: number | undefined
let announceTimer: number | undefined

const CHAT_PHRASES = [
  '快点吧，我等的花儿都谢了',
  '你是 GG 还是 MM',
  '和你合作真是太愉快了',
  '不好意思，我要离开一会',
  '不要吵了，专心玩吧',
  '你的牌打得也太好了',
  '大家好，很高兴见到各位',
  '倒茶'
]
const CHAT_EMOJIS = ['👍', '😂', '👏', '💣', '☕', '🌹']

const PLAY_TYPE_LABEL: Record<number, string> = {
  0: '单张',
  1: '对子',
  2: '三张',
  3: '三带一',
  4: '三带二',
  5: '顺子',
  6: '连对',
  7: '飞机',
  8: '飞机带单',
  9: '飞机带对',
  10: '四带二',
  11: '四带两对',
  12: '炸弹',
  13: '王炸'
}

const RANK_ROWS = [
  { key: '3', label: '3', max: 4 },
  { key: '4', label: '4', max: 4 },
  { key: '5', label: '5', max: 4 },
  { key: '6', label: '6', max: 4 },
  { key: '7', label: '7', max: 4 },
  { key: '8', label: '8', max: 4 },
  { key: '9', label: '9', max: 4 },
  { key: '10', label: '10', max: 4 },
  { key: 'J', label: 'J', max: 4 },
  { key: 'Q', label: 'Q', max: 4 },
  { key: 'K', label: 'K', max: 4 },
  { key: 'A', label: 'A', max: 4 },
  { key: '2', label: '2', max: 4 },
  { key: 'SJ', label: '小王', max: 1 },
  { key: 'BJ', label: '大王', max: 1 }
]

const view = computed(() => game.view)
const phase = computed(() => view.value?.status ?? 'WAITING')
const baseScore = computed(() => view.value?.baseScore ?? 1)
const myTurn = computed(() => isMyTurn())
const me = computed(() => view.value?.seats[game.seat] ?? null)
const isTrustee = computed(() => !!me.value?.occupied && !!me.value?.robot)
const isLandlord = computed(() => view.value?.landlordSeat === game.seat)
const canReady = computed(() => ['WAITING', 'SETTLE', 'REDEAL'].includes(phase.value))
const waitingForBid = computed(() => phase.value === 'BIDDING' && myTurn.value)
const waitingForPlay = computed(() => phase.value === 'PLAYING' && myTurn.value)
const lastPlay = computed(() => view.value?.lastPlay ?? [])
const bottomCards = computed(() => view.value?.bottomCards ?? [])
const bombCount = computed(() => view.value?.bombCount ?? 0)
const multiplier = computed(
  () => view.value?.multiplier ?? Math.max(1, view.value?.highestBid || highestBid.value) * (2 ** bombCount.value)
)
const springTag = computed(() => view.value?.spring ?? '')

const leftSeat = computed<SeatView | null>(() => {
  if (game.seat < 0) return null
  return view.value?.seats[(game.seat + 1) % 3] ?? null
})
const rightSeat = computed<SeatView | null>(() => {
  if (game.seat < 0) return null
  return view.value?.seats[(game.seat + 2) % 3] ?? null
})

const remaining = computed(() => {
  const deadline = view.value?.deadline ?? 0
  if (!deadline) return 0
  return Math.max(0, Math.ceil((deadline - (tick.value + game.serverOffset)) / 1000))
})

const waitingText = computed(() => {
  const bots = view.value?.seats.filter((seat) => seat.robot).length ?? 0
  return bots > 0 ? `机器人已补位 ${bots} 个，准备后开局` : '等待玩家入座 · 3 人即可开局'
})

const highestBid = computed(() => {
  const bids = (view.value?.actions ?? []).filter((action) => action.type === 'BID')
  return bids.reduce((max, action) => Math.max(max, action.score), 0)
})

const counterRows = computed(() => {
  const left: Record<string, number> = {}
  for (const row of RANK_ROWS) left[row.key] = row.max
  const decorate = (code: string) => {
    const key = code === 'JB' ? 'SJ' : code === 'JR' ? 'BJ' : code.slice(1)
    if (left[key] !== undefined) left[key] = Math.max(0, left[key] - 1)
  }
  // 只扣已知手牌与已打出的牌；底牌在未打出前仍在地主手牌里，不能预先扣除。
  const known = new Set<string>(game.hand)
  for (const action of view.value?.actions ?? []) {
    if (action.type === 'PLAY') action.cards.forEach((code) => known.add(code))
  }
  known.forEach(decorate)
  return RANK_ROWS.map((row) => ({ ...row, left: left[row.key] }))
})

const sortedHand = computed(() => [...game.hand].sort((a, b) => cardValue(b) - cardValue(a)))

function cardValue(code: string): number {
  if (code === 'JB') return 16
  if (code === 'JR') return 17
  const rank = code.slice(1)
  const values: Record<string, number> = { J: 11, Q: 12, K: 13, A: 14, '2': 15 }
  return values[rank] ?? Number(rank)
}

function cardStyle(index: number, total: number): Record<string, string> {
  const middle = (total - 1) / 2
  const step = total > 17 ? 0.85 : 1.35
  const rot = (index - middle) * step
  return {
    '--rot': `${rot.toFixed(2)}deg`,
    '--z': String(index + 1),
    '--overlap': total > 17 ? '42px' : total > 12 ? '36px' : '30px'
  }
}

function isActing(seat: number | null | undefined): boolean {
  return seat !== null && seat !== undefined && view.value?.currentSeat === seat
    && (phase.value === 'BIDDING' || phase.value === 'PLAYING')
}

function ringOffset(seat: number | null | undefined): number {
  const circumference = 182.2
  if (!isActing(seat)) return circumference
  const left = Math.min(20, Math.max(0, remaining.value))
  return circumference * (1 - left / 20)
}

function seatName(seat: number | null | undefined): string {
  if (seat === null || seat === undefined || seat < 0) return '牌桌'
  return view.value?.seats[seat]?.nickname ?? '玩家'
}

function initial(seat: SeatView | null | undefined): string {
  return (seat?.nickname ?? '?').slice(0, 1)
}

function roleOf(seat: number | null | undefined): '地主' | '农民' | '' {
  if (seat === null || seat === undefined || seat < 0) return ''
  if ((view.value?.landlordSeat ?? -1) < 0) return ''
  if (view.value?.landlordSeat === seat) return '地主'
  const occupied = view.value?.seats[seat]?.occupied
  return occupied ? '农民' : ''
}

function isBot(seat: number | null | undefined): boolean {
  if (seat === null || seat === undefined) return false
  const info = view.value?.seats[seat]
  if (!info) return false
  if (typeof info.aiBot === 'boolean') return info.aiBot
  return (info.nickname ?? '').startsWith('机器人')
}

function lastActionOf(seat: number | null | undefined): ActionView | undefined {
  if (seat === null || seat === undefined || seat < 0) return undefined
  const actions = (view.value?.actions ?? []).filter((action) => action.seat === seat)
  return actions[actions.length - 1]
}

function bubbleOf(seat: number | null | undefined): string {
  if (seat === null || seat === undefined || seat < 0) return ''
  const chat = game.bubbles[seat]
  if (chat && chat.until > tick.value) return chat.text
  const allActions = view.value?.actions ?? []
  const action = lastActionOf(seat)
  if (!action) return ''
  if (phase.value === 'BIDDING' && action.type === 'BID') {
    return action.score > 0 ? `叫 ${action.score} 分` : '不叫'
  }
  if (phase.value === 'PLAYING' && lastPlay.value.length && action.type === 'PASS') {
    let lastPlayIdx = -1
    for (let i = allActions.length - 1; i >= 0; i--) {
      if (allActions[i].type === 'PLAY') {
        lastPlayIdx = i
        break
      }
    }
    const passedAfterLastPlay = allActions
      .slice(lastPlayIdx + 1)
      .some((item) => item.seat === seat && item.type === 'PASS')
    return passedAfterLastPlay ? '不出' : ''
  }
  return ''
}

const playTypeLabel = computed(() => PLAY_TYPE_LABEL[view.value?.lastPlayType ?? 0] ?? '出牌')

const stageHint = computed(() => {
  if (phase.value === 'WAITING' || phase.value === 'REDEAL') return waitingText.value
  if (phase.value === 'BIDDING') {
    return myTurn.value ? '轮到你叫分' : `${seatName(view.value?.currentSeat)} 正在叫分…`
  }
  if (phase.value === 'PLAYING') {
    if (myTurn.value) return lastPlay.value.length ? '轮到你跟牌' : '轮到你出牌'
    return `${seatName(view.value?.currentSeat)} 思考中…`
  }
  return '本局结束'
})

const didWin = computed(() => {
  const current = view.value
  if (!current || current.winnerSeat < 0) return false
  const landlordWon = current.winnerSeat === current.landlordSeat
  return (current.landlordSeat === game.seat) === landlordWon
})

const settleRows = computed(() => {
  const current = view.value
  if (!current) return []
  const landlordWon = current.winnerSeat === current.landlordSeat
  return current.seats.map((seat) => {
    const isLandlordSeat = seat.seat === current.landlordSeat
    return {
      ...seat,
      role: isLandlordSeat ? '地主' : '农民',
      delta: current.deltas?.[seat.seat] ?? 0,
      self: seat.seat === game.seat,
      win: isLandlordSeat === landlordWon
    }
  })
})

/** 结算弹窗默认盖住牌桌，允许收起后复盘；下一局开始时自动恢复。 */
const resultHidden = ref(false)
const showVerify = ref(false)
const bombShake = ref(false)
const showResult = computed(() => phase.value === 'SETTLE' && !resultHidden.value)
const lockedCommit = computed(() => {
  const id = view.value?.handId
  return id ? (game.lockedCommits[id] ?? null) : null
})
const verifyReport = computed<DealVerificationReport | null>(() => {
  if (!showVerify.value || !view.value) return null
  return verifyTableDeal(view.value, lockedCommit.value)
})

let shakeTimer: number | undefined
let lastUrgentKey = ''
let knownBubbleKeys = new Set<string>()
let suppressNextClick = false

const dragState = ref({
  active: false,
  pointerId: -1,
  startIdx: -1,
  endIdx: -1,
  moved: false
})

function triggerBombShake() {
  bombShake.value = true
  window.clearTimeout(shakeTimer)
  shakeTimer = window.setTimeout(() => {
    bombShake.value = false
  }, 400)
}

watch(phase, (value, oldValue) => {
  if (value !== 'SETTLE') {
    resultHidden.value = false
    showVerify.value = false
  }
  if (value !== 'PLAYING') {
    announce.value = ''
  }
  if (value === 'BIDDING' && oldValue !== 'BIDDING') {
    sfxDeal()
  }
  if (value === 'SETTLE' && oldValue && oldValue !== 'SETTLE') {
    sfxSettle(didWin.value)
  }
})

watch(
  () => ({
    handId: view.value?.handId ?? '',
    count: view.value?.actions?.length ?? 0
  }),
  (next, prev) => {
    if (!next.handId || next.count === 0) return
    if (next.handId !== prev.handId && next.count > 1) return
    if (next.count > prev.count || (next.handId !== prev.handId && next.count === 1)) {
      const latest = view.value?.actions?.[next.count - 1]
      if (!latest) return
      if (latest.type === 'BID') {
        sfxBid(latest.score)
      } else if (latest.type === 'PASS') {
        sfxPass()
      } else if (latest.type === 'PLAY') {
        const playType = view.value?.lastPlayType ?? 0
        sfxPlay(playType)
        if (playType >= 5) {
          announce.value = PLAY_TYPE_LABEL[playType] ?? ''
          window.clearTimeout(announceTimer)
          announceTimer = window.setTimeout(() => {
            announce.value = ''
          }, 1800)
        }
        if (playType === 12 || playType === 13) {
          triggerBombShake()
        }
      }
    }
  }
)

watch(myTurn, (val, prev) => {
  if (val && !prev && (phase.value === 'BIDDING' || phase.value === 'PLAYING')) {
    sfxTurn()
  }
})

watch(remaining, (val) => {
  if (!myTurn.value || (phase.value !== 'BIDDING' && phase.value !== 'PLAYING')) return
  if (val > 0 && val <= 3) {
    const key = `${view.value?.handId ?? ''}:${view.value?.actions?.length ?? 0}:${val}`
    if (key !== lastUrgentKey) {
      lastUrgentKey = key
      sfxUrgentTick()
    }
  }
})

watch(
  () => Object.entries(game.bubbles).map(([seat, item]) => `${seat}:${item.until}`),
  (keys) => {
    const hasNew = keys.some((k) => !knownBubbleKeys.has(k))
    knownBubbleKeys = new Set(keys)
    if (hasNew && keys.length > 0) {
      sfxChat()
    }
  }
)

function isDragPreview(index: number): boolean {
  if (!dragState.value.active || !dragState.value.moved) return false
  const lo = Math.min(dragState.value.startIdx, dragState.value.endIdx)
  const hi = Math.max(dragState.value.startIdx, dragState.value.endIdx)
  return index >= lo && index <= hi
}

function detectSmartCombo(rangeCodes: string[]): string[] | null {
  if (game.selected.length !== 0 || rangeCodes.length < 5) return null
  const byRank = new Map<number, string[]>()
  let minR = 99
  let maxR = 0
  for (const code of rangeCodes) {
    const val = cardValue(code)
    if (val < 3 || val > 14) return null
    minR = Math.min(minR, val)
    maxR = Math.max(maxR, val)
    const list = byRank.get(val) ?? []
    list.push(code)
    byRank.set(val, list)
  }
  const span = maxR - minR + 1
  if (rangeCodes.length <= span) return null
  for (let r = minR; r <= maxR; r++) {
    if (!byRank.has(r)) return null
  }
  const allAtLeastTwo = Array.from({ length: span }, (_, i) => byRank.get(minR + i)!.length >= 2).every(Boolean)
  if (span >= 3 && allAtLeastTwo) {
    const picked: string[] = []
    for (let r = maxR; r >= minR; r--) {
      picked.push(...byRank.get(r)!.slice(0, 2))
    }
    return picked
  }
  if (span >= 5) {
    const picked: string[] = []
    for (let r = maxR; r >= minR; r--) {
      picked.push(byRank.get(r)![0])
    }
    return picked
  }
  return null
}

function onCardPointerDown(index: number, event: PointerEvent) {
  if (event.button !== 0) return
  dragState.value = {
    active: true,
    pointerId: event.pointerId,
    startIdx: index,
    endIdx: index,
    moved: false
  }
}

function onWindowPointerMove(event: PointerEvent) {
  if (!dragState.value.active || event.pointerId !== dragState.value.pointerId) return
  const target = document.elementFromPoint(event.clientX, event.clientY)?.closest('[data-card-index]') as HTMLElement | null
  if (!target) return
  const idx = Number(target.dataset.cardIndex)
  if (!Number.isInteger(idx) || idx < 0 || idx >= sortedHand.value.length) return
  if (idx !== dragState.value.endIdx) {
    dragState.value.endIdx = idx
    if (idx !== dragState.value.startIdx) {
      dragState.value.moved = true
      sfxSweep()
    }
  }
}

function onWindowPointerUp(event: PointerEvent) {
  if (!dragState.value.active || event.pointerId !== dragState.value.pointerId) return
  const { startIdx, endIdx, moved } = dragState.value
  dragState.value = { active: false, pointerId: -1, startIdx: -1, endIdx: -1, moved: false }
  if (!moved) return

  suppressNextClick = true
  window.setTimeout(() => {
    suppressNextClick = false
  }, 0)

  const lo = Math.min(startIdx, endIdx)
  const hi = Math.max(startIdx, endIdx)
  const rangeCodes = sortedHand.value.slice(lo, hi + 1)
  if (!rangeCodes.length) return

  const smartCombo = detectSmartCombo(rangeCodes)
  if (smartCombo) {
    game.selected = smartCombo
  } else {
    for (const code of rangeCodes) {
      toggleCard(code)
    }
  }
  sfxSelect(game.selected.length > 0)
}

function onCardClick(code: string) {
  if (suppressNextClick) {
    suppressNextClick = false
    return
  }
  toggleCard(code)
  sfxSelect(game.selected.includes(code))
}

function clearSelection() {
  if (!game.selected.length) return
  game.selected = []
  sfxSelect(false)
}

async function copyCommit() {
  const commit = view.value?.seedCommit
  if (!commit) return
  try {
    await navigator.clipboard.writeText(commit)
    showMessage('发牌承诺哈希已复制，结算后可核验')
  } catch {
    showMessage(commit)
  }
}

async function copyVerifyParams() {
  const current = view.value
  if (!current) return
  const text = JSON.stringify(
    {
      tableId: current.tableId,
      roundNo: current.roundNo ?? 1,
      seedCommit: current.seedCommit,
      serverSeed: current.serverSeed,
      swaps: current.swaps ?? []
    },
    null,
    2
  )
  try {
    await navigator.clipboard.writeText(text)
    showMessage('验牌参数已复制')
  } catch {
    showMessage('请手动复制上方验牌参数')
  }
}

function swapLabel(swap: SwapView): string {
  const donor = swap.donorSeat >= 0 ? `座位 ${swap.donorSeat + 1}` : '底牌'
  return `座位 ${swap.targetSeat + 1} ${swap.targetOut} ⇄ ${donor} ${swap.donorIn}`
}

/** 结算后公开的对手余牌，自己的一手仍由底部手牌区展示。 */
const revealRows = computed(() => {
  const current = view.value
  if (!current || current.status !== 'SETTLE') return []
  return current.seats
    .filter((seat) => seat.seat !== game.seat && seat.occupied)
    .map((seat) => ({
      ...seat,
      cards: seat.cards ?? [],
      role: seat.seat === current.landlordSeat ? '地主' : '农民'
    }))
})

function canBid(score: number): boolean {
  return waitingForBid.value && (score === 0 || score > highestBid.value)
}

function showMessage(text: string) {
  game.message = text
  window.setTimeout(() => {
    if (game.message === text) game.message = ''
  }, 3000)
}

async function copyInvite() {
  const link = inviteLink()
  try {
    await navigator.clipboard.writeText(link)
    showMessage('邀请链接已复制')
  } catch {
    showMessage(link)
  }
}

function say(text: string) {
  sendChat(text)
  showChat.value = false
}

function askTrustee() {
  if (window.confirm('开启托管后系统会替你出牌，确定托管？')) {
    startTrustee()
  }
}

function leave() {
  if (
    ['PLAYING', 'BIDDING'].includes(game.view?.status ?? '')
    && !window.confirm('对局中离开将进入托管，确定离开？')
  ) {
    return
  }
  leaveTable()
}

onMounted(async () => {
  timer = window.setInterval(() => (tick.value = Date.now()), 500)
  window.addEventListener('pointermove', onWindowPointerMove)
  window.addEventListener('pointerup', onWindowPointerUp)
  window.addEventListener('pointercancel', onWindowPointerUp)
  if (!game.authenticated) return
  try {
    await connect()
  } catch (error) {
    game.error = error instanceof Error ? error.message : String(error)
  }
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
  window.clearTimeout(shakeTimer)
  window.clearTimeout(announceTimer)
  window.removeEventListener('pointermove', onWindowPointerMove)
  window.removeEventListener('pointerup', onWindowPointerUp)
  window.removeEventListener('pointercancel', onWindowPointerUp)
  disconnect()
})
</script>

<template>
  <main class="table">
    <header class="hud">
      <div class="hud-left">
        <div class="brand">
          <span class="brand-mark">♠</span>
          <div class="brand-text">
            <b>拾光牌桌</b>
            <small>欢乐经典场</small>
          </div>
        </div>
        <span class="room-code">
          <span class="room-label">房号</span>
          <b class="code">{{ view?.roomCode ?? '' }}</b>
        </span>
        <button v-if="view?.roomCode" class="hud-btn" type="button" @click="copyInvite">邀请</button>
      </div>
      <div class="hud-right">
        <span class="conn" :class="{ live: game.connected }">
          <i></i>{{ game.connected ? '已连接' : '重连中' }}
        </span>
        <span class="field-chip">底注 {{ baseScore }}</span>
        <span class="field-chip"><img :src="coinIcon" class="coin-icon" alt="" />蛙币 {{ game.coin }}</span>
        <span v-if="view?.practice" class="field-chip">练习桌 · 不消耗蛙币</span>
        <button
          v-if="phase === 'SETTLE' && resultHidden"
          class="hud-btn accent"
          type="button"
          @click="resultHidden = false"
        >
          查看结算
        </button>
        <button
          v-if="phase === 'SETTLE' && view?.serverSeed"
          class="hud-btn accent"
          type="button"
          @click="showVerify = true"
        >
          一键验牌
        </button>
        <button class="hud-btn" type="button" @click="toggleSound">{{ soundMuted ? '静音' : '音效' }}</button>
        <button class="hud-btn" type="button" @click="showCounter = !showCounter">记牌器</button>
        <button class="hud-btn danger" type="button" @click="leave">离开</button>
      </div>
    </header>

    <div v-if="game.reconnecting" class="banner">连接已断开，正在自动重连…</div>

    <section class="arena" :class="{ 'bomb-shake': bombShake }">
      <div class="arena-glow"></div>
      <div class="table-emblem" aria-hidden="true"></div>
      <div class="arena-watermark">♠</div>

      <transition name="announce">
        <div v-if="announce" class="play-announce" aria-live="polite">{{ announce }}</div>
      </transition>

      <div class="topline">
        <div class="bottom-cards">
          <span class="tag">底牌</span>
          <template v-if="bottomCards.length">
            <PlayingCard v-for="code in bottomCards" :key="code" :code="code" small />
          </template>
          <template v-else>
            <span v-for="n in 3" :key="n" class="card-back"></span>
          </template>
          <span v-if="!bottomCards.length && phase === 'BIDDING'" class="tag ghost">叫地主后揭晓</span>
        </div>
        <div class="stakes multiplier">
          <span class="stake-label">底注 <b>{{ baseScore }}</b></span>
          <span class="times">×{{ multiplier }}</span>
          <em v-if="bombCount" class="bomb-chip">炸弹 ×{{ bombCount }}</em>
          <em v-if="springTag" class="bomb-chip spring">{{ springTag }}</em>
        </div>
        <div class="topline-right">
          <button
            v-if="view?.seedCommit && phase === 'SETTLE' && view?.serverSeed"
            class="commit-chip verified"
            type="button"
            @click="showVerify = true"
          >
            ✓ 一键验牌
          </button>
          <button
            v-else-if="view?.seedCommit"
            class="commit-chip"
            type="button"
            :title="view.seedCommit"
            @click="copyCommit"
          >
            承诺已锁定 · {{ view.seedCommit.slice(0, 8) }}…
          </button>
          <div class="phase-chip">{{ phase === 'BIDDING' ? '叫地主' : phase === 'PLAYING' ? '对局中' : phase === 'SETTLE' ? '已结算' : '等待开局' }}</div>
        </div>
      </div>

      <div class="player seat opponent left" :class="{ acting: isActing(leftSeat?.seat) }">
        <div class="avatar-wrap">
          <svg class="timer-ring" viewBox="0 0 64 64" aria-hidden="true">
            <circle class="ring-bg" cx="32" cy="32" r="29" />
            <circle
              class="ring-fg"
              :class="{ urgent: remaining <= 3 }"
              cx="32"
              cy="32"
              r="29"
              :style="{ strokeDashoffset: ringOffset(leftSeat?.seat) }"
            />
          </svg>
          <span class="avatar">{{ leftSeat?.occupied ? initial(leftSeat) : '空' }}</span>
          <span v-if="roleOf(leftSeat?.seat)" class="role" :class="{ landlord: roleOf(leftSeat?.seat) === '地主' }">
            {{ roleOf(leftSeat?.seat) }}
          </span>
        </div>
        <div class="p-meta">
          <p class="p-name name">
            {{ leftSeat?.occupied ? leftSeat.nickname : '等待入座' }}
            <span v-if="leftSeat?.robot && leftSeat?.occupied && !isBot(leftSeat?.seat)" class="tiny">托管</span>
            <span v-else-if="leftSeat?.occupied && !leftSeat.online" class="tiny">离线</span>
          </p>
          <p class="p-score">{{ leftSeat?.score ?? 0 }} <em>分</em></p>
          <div class="p-count">
            <span class="back-stack"><i v-for="n in Math.min(leftSeat?.handSize ?? 0, 3)" :key="n"></i></span>
            {{ leftSeat?.handSize ?? 0 }} 张
          </div>
        </div>
        <transition name="fade">
          <span v-if="bubbleOf(leftSeat?.seat)" class="bubble">{{ bubbleOf(leftSeat?.seat) }}</span>
        </transition>
      </div>

      <div class="player seat opponent right" :class="{ acting: isActing(rightSeat?.seat) }">
        <div class="avatar-wrap">
          <svg class="timer-ring" viewBox="0 0 64 64" aria-hidden="true">
            <circle class="ring-bg" cx="32" cy="32" r="29" />
            <circle
              class="ring-fg"
              :class="{ urgent: remaining <= 3 }"
              cx="32"
              cy="32"
              r="29"
              :style="{ strokeDashoffset: ringOffset(rightSeat?.seat) }"
            />
          </svg>
          <span class="avatar">{{ rightSeat?.occupied ? initial(rightSeat) : '空' }}</span>
          <span v-if="roleOf(rightSeat?.seat)" class="role" :class="{ landlord: roleOf(rightSeat?.seat) === '地主' }">
            {{ roleOf(rightSeat?.seat) }}
          </span>
        </div>
        <div class="p-meta">
          <p class="p-name name">
            {{ rightSeat?.occupied ? rightSeat.nickname : '等待入座' }}
            <span v-if="rightSeat?.robot && rightSeat?.occupied && !isBot(rightSeat?.seat)" class="tiny">托管</span>
            <span v-else-if="rightSeat?.occupied && !rightSeat.online" class="tiny">离线</span>
          </p>
          <p class="p-score">{{ rightSeat?.score ?? 0 }} <em>分</em></p>
          <div class="p-count">
            <span class="back-stack"><i v-for="n in Math.min(rightSeat?.handSize ?? 0, 3)" :key="n"></i></span>
            {{ rightSeat?.handSize ?? 0 }} 张
          </div>
        </div>
        <transition name="fade">
          <span v-if="bubbleOf(rightSeat?.seat)" class="bubble">{{ bubbleOf(rightSeat?.seat) }}</span>
        </transition>
      </div>

      <div class="center-stage">
        <div v-if="phase === 'SETTLE' && revealRows.length" class="reveal-panel">
          <p class="reveal-title">对手剩余手牌</p>
          <div v-for="row in revealRows" :key="row.seat" class="reveal-row">
            <span class="reveal-who">
              <b>{{ row.nickname }}</b>
              <em>{{ row.role }}</em>
            </span>
            <div class="reveal-cards">
              <PlayingCard v-for="code in row.cards" :key="code" :code="code" small />
              <span v-if="!row.cards.length" class="reveal-empty">已出完</span>
            </div>
          </div>
        </div>
        <template v-else>
          <div class="play-zone" :class="{ empty: !lastPlay.length }">
            <span v-if="lastPlay.length" class="play-owner">
              {{ seatName(view?.lastPlaySeat) }} · {{ playTypeLabel }}
            </span>
            <div v-if="lastPlay.length" class="played-cards last-play">
              <PlayingCard v-for="code in lastPlay" :key="code" :code="code" small />
            </div>
            <p v-else class="stage-hint">{{ stageHint }}</p>
          </div>
          <div v-if="waitingForPlay" class="turn-tip">轮到你出牌 · {{ remaining }}s</div>
          <div v-else-if="phase === 'PLAYING'" class="wait-tip">
            {{ seatName(view?.currentSeat) }} 出牌中<span v-if="remaining"> · {{ remaining }}s</span>
          </div>
        </template>
      </div>

      <div class="self-seat mine" :class="{ acting: isActing(game.seat) }">
        <div class="avatar-wrap small">
          <svg class="timer-ring" viewBox="0 0 64 64" aria-hidden="true">
            <circle class="ring-bg" cx="32" cy="32" r="29" />
            <circle
              class="ring-fg"
              :class="{ urgent: remaining <= 3 }"
              cx="32"
              cy="32"
              r="29"
              :style="{ strokeDashoffset: ringOffset(game.seat) }"
            />
          </svg>
          <span class="avatar">{{ (me?.nickname ?? '我').slice(0, 1) }}</span>
          <span v-if="isLandlord" class="role landlord">地主</span>
          <span v-else-if="me?.occupied && (view?.landlordSeat ?? -1) >= 0" class="role">农民</span>
        </div>
        <div class="p-meta">
          <p class="p-name name">
            {{ me?.nickname ?? '我' }}
            <span v-if="isTrustee" class="tiny">托管中</span>
          </p>
          <p class="p-score">{{ me?.score ?? 0 }} <em>分</em></p>
          <p class="p-count">剩 {{ game.hand.length }} 张</p>
        </div>
        <transition name="fade">
          <span v-if="bubbleOf(game.seat)" class="bubble self-bubble">{{ bubbleOf(game.seat) }}</span>
        </transition>
      </div>

      <div class="hand-area" @click.self="clearSelection" @contextmenu.prevent="clearSelection">
        <div v-if="sortedHand.length" class="hand">
          <PlayingCard
            v-for="(code, index) in sortedHand"
            :key="code"
            :data-card-index="index"
            :code="code"
            :selected="game.selected.includes(code)"
            :preview="isDragPreview(index)"
            :style="cardStyle(index, sortedHand.length)"
            @pointerdown="onCardPointerDown(index, $event)"
            @click="onCardClick(code)"
          />
        </div>
        <div v-else class="hand-empty">
          <p>{{ phase === 'WAITING' ? waitingText : phase === 'BIDDING' ? '发牌完成，等待叫地主' : phase === 'SETTLE' ? '本局你的牌已出完' : '等待发牌…' }}</p>
        </div>
      </div>

      <div class="action-bar">
        <div class="utilities">
          <button class="tool" type="button" @click="showCounter = !showCounter">记牌器</button>
          <button class="tool" type="button" @click="showChat = !showChat">快捷语</button>
          <button v-if="phase === 'PLAYING' && !isTrustee" class="tool" type="button" @click="askTrustee">托管</button>
          <span v-if="isTrustee" class="tool on">托管中</span>
        </div>

        <div class="controls">
          <button v-if="canReady" class="btn primary" type="button" @click="toggleReady">
            {{ me?.ready ? '取消准备' : '准备' }}
          </button>

          <template v-if="isTrustee">
            <button class="btn primary" type="button" @click="cancelTrustee">结束托管</button>
            <span class="hint">系统正在替你出牌</span>
          </template>

          <template v-else>
            <template v-if="waitingForBid">
              <button class="btn ghost" type="button" @click="bid(0)">不叫</button>
              <button class="btn" type="button" :disabled="!canBid(1)" @click="bid(1)">1 分</button>
              <button class="btn" type="button" :disabled="!canBid(2)" @click="bid(2)">2 分</button>
              <button class="btn primary" type="button" :disabled="!canBid(3)" @click="bid(3)">3 分</button>
            </template>

            <template v-else-if="canAct()">
              <button v-if="game.selected.length" class="btn ghost" type="button" @click="clearSelection">重选</button>
              <button class="btn ghost" type="button" @click="requestHint">提示</button>
              <button class="btn ghost" type="button" :disabled="!lastPlay.length" @click="pass">不要</button>
              <button class="btn primary" type="button" :disabled="!game.selected.length" @click="playSelected">
                出牌
              </button>
            </template>

            <template v-else-if="phase === 'PLAYING'">
              <span class="hint">等待 {{ seatName(view?.currentSeat) }} 出牌<span v-if="remaining"> · {{ remaining }}s</span></span>
            </template>

            <template v-else-if="phase === 'BIDDING'">
              <span class="hint">等待 {{ seatName(view?.currentSeat) }} 叫分<span v-if="remaining"> · {{ remaining }}s</span></span>
            </template>
          </template>
        </div>
      </div>

      <transition name="pop">
        <aside v-if="showCounter" class="counter-panel">
          <header>
            <b>记牌器</b>
            <button type="button" @click="showCounter = false">×</button>
          </header>
          <div class="counter-grid">
            <div v-for="row in counterRows" :key="row.key" class="cnt" :class="{ zero: row.left === 0 }">
              <span>{{ row.label }}</span>
              <b>{{ row.left }}</b>
            </div>
          </div>
          <p class="counter-note">按我的手牌与全部出牌流水计算剩余张数</p>
        </aside>
      </transition>

      <transition name="pop">
        <aside v-if="showChat" class="chat-panel">
          <header>
            <b>快捷语</b>
            <button type="button" @click="showChat = false">×</button>
          </header>
          <div class="phrase-list">
            <button v-for="phrase in CHAT_PHRASES" :key="phrase" type="button" @click="say(phrase)">
              {{ phrase }}
            </button>
          </div>
          <div class="emoji-row">
            <button v-for="emoji in CHAT_EMOJIS" :key="emoji" type="button" @click="say(emoji)">{{ emoji }}</button>
          </div>
        </aside>
      </transition>

      <div v-if="phase === 'WAITING'" class="waiting-note">
        <span class="pulse-dot"></span>
        {{ waitingText }}
      </div>
    </section>

    <div v-if="game.error" class="toast">{{ game.error }}</div>
    <div v-if="game.message" class="toast info">{{ game.message }}</div>

    <div v-if="game.dissolved" class="overlay">
      <div class="result">
        <p class="eyebrow">ROOM CLOSED</p>
        <h2>牌桌已解散</h2>
        <p class="result-sub">管理员已关闭这张牌桌。</p>
        <button class="btn primary wide" type="button" @click="leave">返回大厅</button>
      </div>
    </div>

    <div v-if="!game.authenticated" class="overlay">
      <div class="result">
        <p class="eyebrow">SIGN IN</p>
        <h2>请先登录</h2>
        <p class="result-sub">登录后会自动回到这张牌桌。</p>
        <button class="btn primary wide" type="button" @click="redirectToLogin">前往登录</button>
      </div>
    </div>

    <div v-if="showResult" class="overlay">
      <div class="result settle" :class="{ win: didWin }">
        <p class="eyebrow">{{ didWin ? '本局获胜' : '本局落败' }}</p>
        <h2>{{ didWin ? '你赢了' : '你输了' }}</h2>
        <p class="result-sub">
          {{ view?.landlordSeat === game.seat ? '地主' : '农民' }}身份 ·
          {{ view?.winnerSeat === view?.landlordSeat ? '地主获胜' : '农民获胜' }}
        </p>

        <div class="settle-chips">
          <span>底注 {{ baseScore }}</span>
          <span><img :src="coinIcon" class="coin-icon" alt="" />蛙币余额 {{ game.coin }}</span>
          <span>倍数 ×{{ multiplier }}</span>
          <span v-if="bombCount">炸弹 {{ bombCount }}</span>
          <span v-if="springTag" class="spring">{{ springTag }}</span>
        </div>

        <ul class="settle-list">
          <li v-for="row in settleRows" :key="row.seat" :class="{ self: row.self, win: row.win }">
            <span class="who">
              {{ row.nickname }}
              <em>{{ row.role }}{{ row.self ? ' · 我' : '' }}</em>
            </span>
            <span class="pts" :class="{ minus: row.delta < 0 }">
              {{ row.delta > 0 ? '+' : '' }}{{ row.delta }}
            </span>
          </li>
        </ul>

        <button class="btn primary wide" type="button" @click="toggleReady">再来一局</button>
        <button
          v-if="view?.serverSeed"
          class="btn ghost wide"
          type="button"
          @click="showVerify = true"
        >
          一键验牌
        </button>
        <button class="btn ghost wide" type="button" @click="resultHidden = true">查看牌桌</button>
        <button class="btn ghost wide" type="button" @click="leave">返回大厅</button>
      </div>
    </div>

    <div v-if="showVerify && verifyReport" class="overlay verify-overlay" @click.self="showVerify = false">
      <div class="result verify-modal">
        <p class="eyebrow">PROVABLY FAIR · DEAL VERIFICATION</p>
        <h2>本局发牌验证</h2>
        <div class="verify-banner" :class="{ ok: verifyReport.ok, fail: !verifyReport.ok }">
          <span class="verify-dot"></span>
          <b>
            {{
              verifyReport.ok
                ? '验证通过 · 发牌承诺与整局牌面 100% 吻合'
                : verifyReport.error || '核验存在差异，请检查下方明细'
            }}
          </b>
        </div>

        <ul class="verify-checks">
          <li :class="{ pass: verifyReport.commitValid }">
            <span>SHA-256 种子承诺校验</span>
            <em>
              {{ verifyReport.commitValid ? '通过' : '失败' }}
              <template v-if="verifyReport.preLockedMatch === true"> · 开局事前锁定一致</template>
              <template v-else-if="verifyReport.preLockedMatch === false"> · 与开局锁定不一致</template>
            </em>
          </li>
          <li :class="{ pass: verifyReport.bottomMatch }">
            <span>底牌 3 张一致性核对</span>
            <em>{{ verifyReport.bottomMatch ? '完全一致' : '不一致' }}</em>
          </li>
          <li :class="{ pass: verifyReport.allSeatsMatch }">
            <span>三家 54 张发牌与出牌流水核对</span>
            <em>{{ verifyReport.allSeatsMatch ? '全部吻合' : '存在差异' }}</em>
          </li>
          <li class="pass">
            <span>置换日志透明度</span>
            <em>
              {{
                verifyReport.swaps.length === 0
                  ? '纯随机发牌（0 次策略换牌）'
                  : `共 ${verifyReport.swaps.length} 次置换`
              }}
            </em>
          </li>
        </ul>

        <div v-if="verifyReport.swaps.length" class="verify-swaps">
          <p class="verify-sub">置换记录明细</p>
          <div class="swap-tags">
            <span v-for="(swap, idx) in verifyReport.swaps" :key="idx">{{ swapLabel(swap) }}</span>
          </div>
        </div>

        <div class="verify-replay">
          <p class="verify-sub">客户端本地重算初始牌面（第 {{ verifyReport.roundNo }} 局 · 桌号 {{ verifyReport.tableId }}）</p>
          <div v-for="(cards, sIdx) in verifyReport.recomputedHands" :key="sIdx" class="verify-hand-row">
            <span class="verify-seat">
              {{ view?.seats[sIdx]?.nickname ?? `座位 ${sIdx + 1}` }}
              <em v-if="sIdx === view?.landlordSeat">地主</em>
            </span>
            <div class="verify-cards">
              <PlayingCard v-for="code in cards" :key="code" :code="code" small />
            </div>
          </div>
          <div class="verify-hand-row">
            <span class="verify-seat">底牌</span>
            <div class="verify-cards">
              <PlayingCard v-for="code in verifyReport.recomputedBottom" :key="code" :code="code" small />
            </div>
          </div>
        </div>

        <div class="verify-params">
          <div><span>Commit</span><code>{{ verifyReport.seedCommit }}</code></div>
          <div><span>ServerSeed</span><code>{{ verifyReport.serverSeed }}</code></div>
        </div>

        <div class="verify-actions">
          <button class="btn ghost" type="button" @click="copyVerifyParams">复制验牌参数</button>
          <button class="btn primary" type="button" @click="showVerify = false">关闭</button>
        </div>
      </div>
    </div>
  </main>
</template>

<style>
:root {
  --gold: #e8b969;
  --gold-deep: #b98735;
  --text: #f3f7f2;
  --muted: #9db3a7;
  --line: rgba(255, 255, 255, 0.09);
}

* {
  box-sizing: border-box;
}

.coin-icon { width: 14px; height: 14px; margin-right: 4px; vertical-align: -2px; object-fit: contain; }

body {
  margin: 0;
  color: var(--text);
  font-family: 'Segoe UI', 'PingFang SC', 'Hiragino Sans GB', system-ui, sans-serif;
  background:
    radial-gradient(1200px 620px at 50% -10%, #1d5b43 0%, transparent 62%),
    radial-gradient(900px 520px at 88% 4%, rgba(232, 185, 105, 0.08), transparent 60%),
    radial-gradient(900px 560px at 8% 96%, rgba(30, 120, 160, 0.1), transparent 62%),
    #07110d;
  min-height: 100vh;
  overflow-x: hidden;
}

body::before {
  content: '';
  position: fixed;
  inset: 0;
  z-index: 999;
  pointer-events: none;
  opacity: 0.05;
  background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='140' height='140'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='0.85' numOctaves='2'/%3E%3C/filter%3E%3Crect width='140' height='140' filter='url(%23n)'/%3E%3C/svg%3E");
}

.table {
  max-width: 1400px;
  margin: 0 auto;
  padding: 12px 20px 18px;
  min-height: 100dvh;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

/* ---------- 顶栏 ---------- */
.hud {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.hud-left,
.hud-right {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
}

.brand-mark {
  width: 38px;
  height: 38px;
  display: grid;
  place-items: center;
  border-radius: 12px;
  background: linear-gradient(160deg, #ffe4ac, #cf9a45 68%, #a9762c);
  color: #2a1c08;
  font-size: 20px;
  box-shadow: 0 8px 20px rgba(0, 0, 0, 0.4), inset 0 1px 0 rgba(255, 255, 255, 0.7);
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.1;
}

.brand-text b {
  font-size: 15px;
  letter-spacing: 0.06em;
}

.brand-text small {
  font-size: 10px;
  color: rgba(244, 213, 141, 0.7);
  letter-spacing: 0.22em;
  margin-top: 2px;
}

.room-code {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border-radius: 999px;
  font-size: 11px;
  letter-spacing: 0.08em;
  color: rgba(207, 230, 218, 0.6);
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid var(--line);
  font-variant-numeric: tabular-nums;
}

.room-code .code {
  font-size: 13px;
  font-weight: 700;
  letter-spacing: 0.14em;
  color: #f3e6c9;
}

.hud-btn {
  padding: 7px 13px;
  border-radius: 999px;
  font-size: 12px;
  color: #d9e8de;
  background: rgba(255, 255, 255, 0.06);
  border: 1px solid var(--line);
  cursor: pointer;
  font-family: inherit;
  transition: background 0.15s ease, color 0.15s ease, border-color 0.15s ease;
}

.hud-btn:hover {
  background: rgba(255, 255, 255, 0.12);
}

.hud-btn.danger {
  color: #f0857c;
  border-color: rgba(240, 133, 124, 0.32);
  background: rgba(240, 133, 124, 0.07);
}

.hud-btn.accent {
  color: #f4d58d;
  border-color: rgba(232, 185, 105, 0.4);
  background: rgba(232, 185, 105, 0.12);
}

.conn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--muted);
}

.conn i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #e5534b;
}

.conn.live i {
  background: #43d17c;
  box-shadow: 0 0 8px #43d17c;
}

.field-chip {
  padding: 6px 12px;
  border-radius: 999px;
  font-size: 12px;
  color: #f4d58d;
  border: 1px solid rgba(232, 185, 105, 0.35);
  background: rgba(232, 185, 105, 0.1);
}

.banner {
  padding: 9px 14px;
  border-radius: 10px;
  font-size: 13px;
  color: #f4d58d;
  background: rgba(232, 185, 105, 0.12);
  border: 1px solid rgba(232, 185, 105, 0.32);
}

/* ---------- 牌桌 ---------- */
.arena {
  position: relative;
  flex: 1;
  min-height: 620px;
  padding: 14px 22px 16px;
  border-radius: 34px;
  display: grid;
  grid-template-columns: 250px minmax(0, 1fr) 250px;
  grid-template-rows: auto minmax(0, 1fr) auto auto;
  grid-template-areas:
    'top top top'
    'left center right'
    'self hand hand'
    'bar bar bar';
  gap: 8px 12px;
  background:
    radial-gradient(72% 82% at 50% 40%, #1c7a55 0%, #10563c 46%, #0a3627 78%, #07251a 100%);
  border: 1px solid rgba(255, 255, 255, 0.09);
  box-shadow:
    inset 0 0 110px rgba(0, 0, 0, 0.58),
    inset 0 2px 0 rgba(255, 255, 255, 0.07),
    0 28px 60px rgba(0, 0, 0, 0.45);
  overflow: clip;
}

.arena::before {
  content: '';
  position: absolute;
  inset: 12px;
  border-radius: 26px;
  border: 1px solid rgba(232, 185, 105, 0.18);
  pointer-events: none;
  z-index: 0;
}

.arena-glow {
  position: absolute;
  inset: -30% -10%;
  background: radial-gradient(closest-side, rgba(255, 255, 255, 0.08), transparent 70%);
  pointer-events: none;
}

.arena-watermark {
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -50%);
  font-size: 420px;
  line-height: 1;
  color: rgba(255, 255, 255, 0.022);
  pointer-events: none;
  user-select: none;
  z-index: 0;
}

.table-emblem {
  position: absolute;
  left: 50%;
  top: 47%;
  width: 560px;
  height: 360px;
  transform: translate(-50%, -50%);
  border-radius: 50%;
  border: 1px solid rgba(232, 185, 105, 0.1);
  box-shadow:
    inset 0 0 80px rgba(0, 0, 0, 0.18),
    0 0 0 18px rgba(232, 185, 105, 0.018);
  pointer-events: none;
  z-index: 0;
}

.table-emblem::before {
  content: '';
  position: absolute;
  inset: 26px;
  border-radius: 50%;
  border: 1px dashed rgba(232, 185, 105, 0.07);
}

.topline {
  grid-area: top;
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 2px 6px 0;
  flex-wrap: wrap;
}

.bottom-cards {
  display: flex;
  align-items: center;
  gap: 7px;
  min-height: 62px;
}

.tag {
  font-size: 10.5px;
  letter-spacing: 0.16em;
  color: rgba(207, 230, 218, 0.6);
  margin-right: 2px;
}

.tag.ghost {
  color: rgba(207, 230, 218, 0.38);
  letter-spacing: 0.04em;
}

.card-back {
  width: 42px;
  height: 60px;
  border-radius: 6px;
  background:
    repeating-linear-gradient(45deg, #1d4d7a 0 5px, #163e63 5px 10px);
  border: 1px solid rgba(243, 230, 201, 0.5);
  box-shadow: 0 4px 10px rgba(0, 0, 0, 0.3), inset 0 0 0 2px rgba(7, 30, 48, 0.8);
}

.stakes {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 14px;
  border-radius: 999px;
  background: rgba(4, 20, 14, 0.5);
  border: 1px solid rgba(232, 185, 105, 0.28);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.06);
}

.stake-label {
  font-size: 11px;
  color: rgba(207, 230, 218, 0.72);
}

.stake-label b {
  color: #f4d58d;
  font-size: 13px;
}

.times {
  font-size: 20px;
  font-weight: 800;
  color: #f4d58d;
  font-variant-numeric: tabular-nums;
  text-shadow: 0 0 16px rgba(232, 185, 105, 0.4);
  line-height: 1;
}

.bomb-chip {
  font-style: normal;
  font-size: 10.5px;
  color: #ffb4a8;
  padding: 2px 7px;
  border-radius: 999px;
  background: rgba(229, 83, 75, 0.16);
  border: 1px solid rgba(229, 83, 75, 0.3);
}

.bomb-chip.spring {
  color: #ffd88f;
  background: rgba(232, 185, 105, 0.16);
  border-color: rgba(232, 185, 105, 0.35);
}

.phase-chip {
  font-size: 11px;
  letter-spacing: 0.14em;
  color: rgba(207, 230, 218, 0.55);
  padding: 6px 12px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.08);
}

/* ---------- 玩家 ---------- */
.player {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 16px;
  background: rgba(4, 20, 14, 0.42);
  border: 1px solid rgba(255, 255, 255, 0.07);
  transition: border-color 0.2s ease, box-shadow 0.2s ease, transform 0.2s ease;
  align-self: start;
  margin-top: 16px;
}

.player.left {
  grid-area: left;
  justify-self: start;
}

.player.right {
  grid-area: right;
  justify-self: end;
  flex-direction: row-reverse;
  text-align: right;
}

.player.right .p-name,
.player.right .p-count {
  justify-content: flex-end;
}

.player.acting {
  border-color: rgba(232, 185, 105, 0.6);
  box-shadow: 0 0 0 1px rgba(232, 185, 105, 0.28), 0 12px 30px rgba(0, 0, 0, 0.3), 0 0 24px rgba(232, 185, 105, 0.12);
  transform: translateY(-2px);
}

.avatar-wrap {
  position: relative;
  width: 64px;
  height: 64px;
  flex: none;
  display: grid;
  place-items: center;
}

.avatar-wrap.small {
  width: 56px;
  height: 56px;
}

.timer-ring {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  transform: rotate(-90deg);
  pointer-events: none;
}

.ring-bg {
  fill: none;
  stroke: rgba(255, 255, 255, 0.09);
  stroke-width: 2.5;
}

.ring-fg {
  fill: none;
  stroke: #f4d58d;
  stroke-width: 2.5;
  stroke-linecap: round;
  stroke-dasharray: 182.2;
  transition: stroke-dashoffset 0.3s linear, stroke 0.3s ease;
}

.ring-fg.urgent {
  stroke: #ff7a6e;
  filter: drop-shadow(0 0 4px rgba(255, 122, 110, 0.7));
}

.avatar {
  width: 48px;
  height: 48px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  font-size: 19px;
  font-weight: 700;
  color: #17352a;
  background:
    radial-gradient(circle at 32% 28%, #fff3d6, #e8c98f 45%, #b98a3e 100%);
  border: 2px solid rgba(255, 240, 205, 0.85);
  box-shadow: 0 6px 16px rgba(0, 0, 0, 0.4), inset 0 2px 3px rgba(255, 255, 255, 0.8);
}

.avatar-wrap.small .avatar {
  width: 42px;
  height: 42px;
  font-size: 16px;
}

.role {
  position: absolute;
  left: 50%;
  bottom: -3px;
  transform: translateX(-50%);
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 10px;
  font-weight: 700;
  color: #133226;
  background: linear-gradient(160deg, #cfe9d8, #8fc9a8);
  border: 1px solid rgba(255, 255, 255, 0.5);
  white-space: nowrap;
  box-shadow: 0 3px 8px rgba(0, 0, 0, 0.35);
}

.role.landlord {
  color: #3a2507;
  background: linear-gradient(160deg, #ffe8b6, #e2ae5a);
  border-color: #fff1cf;
}

.p-meta {
  min-width: 0;
}

.p-name {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 6px;
  max-width: 150px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tiny {
  font-size: 9.5px;
  font-weight: 400;
  padding: 1px 5px;
  border-radius: 4px;
  color: #f4d58d;
  background: rgba(232, 185, 105, 0.14);
  border: 1px solid rgba(232, 185, 105, 0.28);
}

.p-score {
  margin: 3px 0 0;
  font-size: 12px;
  color: #cfe6da;
  font-variant-numeric: tabular-nums;
}

.p-score em {
  font-style: normal;
  font-size: 10px;
  color: rgba(207, 230, 218, 0.5);
}

.p-count {
  margin-top: 5px;
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11px;
  color: rgba(207, 230, 218, 0.66);
  font-variant-numeric: tabular-nums;
}

.back-stack {
  display: flex;
  align-items: center;
  height: 16px;
}

.back-stack i {
  width: 11px;
  height: 16px;
  margin-left: -6px;
  border-radius: 2px;
  background: repeating-linear-gradient(45deg, #1d4d7a 0 2px, #163e63 2px 4px);
  border: 1px solid rgba(243, 230, 201, 0.4);
}

.back-stack i:first-child {
  margin-left: 0;
}

.bubble {
  position: absolute;
  left: 50%;
  bottom: calc(100% + 12px);
  transform: translateX(-50%);
  padding: 7px 12px;
  border-radius: 12px;
  font-size: 12px;
  line-height: 1.35;
  color: #2a1c08;
  background: linear-gradient(170deg, #fffaf0, #f2e0bd);
  box-shadow: 0 10px 24px rgba(0, 0, 0, 0.35);
  white-space: nowrap;
  max-width: 240px;
  overflow: hidden;
  text-overflow: ellipsis;
  z-index: 6;
}

.bubble::after {
  content: '';
  position: absolute;
  left: 50%;
  top: 100%;
  transform: translateX(-50%);
  border: 6px solid transparent;
  border-top-color: #f2e0bd;
}

.player.right .bubble {
  left: auto;
  right: 50%;
  transform: translateX(50%);
}

.self-seat {
  grid-area: self;
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 8px 10px;
  border-radius: 16px;
  background: rgba(4, 20, 14, 0.42);
  border: 1px solid rgba(255, 255, 255, 0.07);
  align-self: end;
}

.self-seat.acting {
  border-color: rgba(232, 185, 105, 0.55);
  box-shadow: 0 0 22px rgba(232, 185, 105, 0.14);
}

.self-bubble {
  left: 0;
  transform: none;
}

.self-bubble::after {
  left: 26px;
  transform: none;
}

/* ---------- 中央出牌区 ---------- */
.center-stage {
  grid-area: center;
  position: relative;
  z-index: 2;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  min-height: 180px;
}

.play-zone {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 12px 20px 14px;
  border-radius: 18px;
  min-width: 220px;
  min-height: 112px;
  justify-content: center;
  background: rgba(4, 18, 12, 0.28);
  border: 1px dashed rgba(255, 255, 255, 0.1);
  box-shadow: inset 0 0 40px rgba(0, 0, 0, 0.18);
  transition: border-color 0.2s ease, background 0.2s ease;
}

.play-zone:not(.empty) {
  border-style: solid;
  border-color: rgba(232, 185, 105, 0.22);
  background: rgba(4, 18, 12, 0.38);
  box-shadow: inset 0 0 50px rgba(0, 0, 0, 0.22), 0 10px 30px rgba(0, 0, 0, 0.25);
}

.play-owner {
  font-size: 11px;
  letter-spacing: 0.08em;
  color: rgba(244, 213, 141, 0.8);
}

.played-cards {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  justify-content: center;
}

.stage-hint {
  margin: 0;
  font-size: 12.5px;
  color: rgba(207, 230, 218, 0.55);
  letter-spacing: 0.06em;
}

.turn-tip {
  padding: 6px 16px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  color: #2a1c08;
  background: linear-gradient(160deg, #ffe7b6, #e8b969);
  box-shadow: 0 6px 18px rgba(232, 185, 105, 0.3);
  animation: breathe 1.6s ease-in-out infinite;
}

.wait-tip {
  font-size: 11.5px;
  color: rgba(207, 230, 218, 0.5);
  letter-spacing: 0.05em;
}

/* ---------- 结算复盘：对手余牌 ---------- */
.reveal-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px 16px 14px;
  border-radius: 18px;
  background: rgba(4, 18, 12, 0.38);
  border: 1px solid rgba(232, 185, 105, 0.22);
  box-shadow: inset 0 0 50px rgba(0, 0, 0, 0.22), 0 10px 30px rgba(0, 0, 0, 0.25);
  max-width: 100%;
}

.reveal-title {
  margin: 0;
  font-size: 10.5px;
  letter-spacing: 0.16em;
  color: rgba(207, 230, 218, 0.6);
  text-align: center;
}

.reveal-row {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.reveal-who {
  flex: none;
  width: 86px;
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.reveal-who b {
  font-size: 12px;
  font-weight: 600;
  color: #d7e8dd;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.reveal-who em {
  font-style: normal;
  font-size: 9.5px;
  color: rgba(207, 230, 218, 0.5);
}

.reveal-cards {
  display: flex;
  align-items: center;
  min-height: 60px;
  min-width: 0;
  padding: 2px 2px 4px;
  overflow-x: auto;
  overflow-y: hidden;
  scrollbar-width: thin;
}

.reveal-cards::-webkit-scrollbar {
  height: 5px;
}

.reveal-cards::-webkit-scrollbar-thumb {
  background: rgba(232, 185, 105, 0.25);
  border-radius: 999px;
}

.reveal-cards .card {
  margin-left: -26px;
}

.reveal-cards .card:first-child {
  margin-left: 0;
}

.reveal-empty {
  font-size: 12px;
  color: rgba(207, 230, 218, 0.45);
}

@keyframes breathe {
  0%, 100% { transform: scale(1); filter: brightness(1); }
  50% { transform: scale(1.03); filter: brightness(1.06); }
}

/* ---------- 手牌 ---------- */
.hand-area {
  grid-area: hand;
  position: relative;
  z-index: 3;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  min-width: 0;
  padding: 26px 4px 2px;
}

.hand {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  padding-top: 8px;
  max-width: 100%;
  touch-action: none;
  user-select: none;
}

.hand .card {
  margin-left: calc(var(--overlap, 30px) * -1);
}

.hand .card:first-child {
  margin-left: 0;
}

.hand-empty {
  display: grid;
  place-items: center;
  min-height: 120px;
  width: 100%;
  border-radius: 16px;
  border: 1px dashed rgba(255, 255, 255, 0.08);
  color: rgba(207, 230, 218, 0.42);
  font-size: 12.5px;
  letter-spacing: 0.06em;
}

.hand-empty p {
  margin: 0;
}

/* ---------- 操作栏 ---------- */
.action-bar {
  grid-area: bar;
  position: relative;
  z-index: 4;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 8px 6px 2px;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
}

.utilities {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
}

.tool {
  padding: 7px 12px;
  border-radius: 9px;
  font-size: 11.5px;
  font-family: inherit;
  color: #cfe6da;
  background: rgba(255, 255, 255, 0.055);
  border: 1px solid rgba(255, 255, 255, 0.09);
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease;
}

.tool:hover {
  background: rgba(255, 255, 255, 0.1);
}

.tool.on {
  color: #f4d58d;
  border-color: rgba(232, 185, 105, 0.35);
  background: rgba(232, 185, 105, 0.1);
}

.controls {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.btn {
  padding: 11px 24px;
  border-radius: 12px;
  border: 1px solid rgba(255, 255, 255, 0.14);
  background: rgba(255, 255, 255, 0.06);
  color: #eaf6ee;
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
  font-family: inherit;
  transition: transform 0.12s ease, background 0.12s ease, border-color 0.12s ease, opacity 0.12s ease;
}

.btn:hover:not(:disabled) {
  background: rgba(255, 255, 255, 0.11);
  transform: translateY(-1px);
}

.btn:active:not(:disabled) {
  transform: translateY(1px) scale(0.98);
}

.btn:disabled {
  opacity: 0.38;
  cursor: not-allowed;
}

.btn.ghost {
  background: rgba(6, 24, 17, 0.4);
  border-color: rgba(255, 255, 255, 0.12);
  color: #cfe6da;
}

.btn.primary {
  background: linear-gradient(160deg, #ffe7b6, #e8b969 55%, #cf9a45);
  border-color: #f0cf8f;
  color: #33210a;
  box-shadow: 0 4px 0 rgba(139, 95, 28, 0.9), 0 12px 26px rgba(232, 185, 105, 0.18);
}

.btn.primary:hover:not(:disabled) {
  filter: brightness(1.05);
  box-shadow: 0 5px 0 rgba(139, 95, 28, 0.9), 0 14px 30px rgba(232, 185, 105, 0.25);
}

.btn.primary:active:not(:disabled) {
  transform: translateY(3px);
  box-shadow: 0 1px 0 rgba(139, 95, 28, 0.9);
}

.btn.wide {
  width: 100%;
  margin-top: 8px;
}

.hint {
  font-size: 12px;
  color: var(--muted);
}

/* ---------- 记牌器 ---------- */
.counter-panel {
  position: absolute;
  right: 18px;
  bottom: 76px;
  z-index: 12;
  width: 294px;
  padding: 14px;
  border-radius: 16px;
  background: linear-gradient(180deg, rgba(13, 40, 30, 0.98), rgba(6, 22, 16, 0.98));
  border: 1px solid rgba(232, 185, 105, 0.28);
  box-shadow: 0 22px 50px rgba(0, 0, 0, 0.5);
}

.counter-panel header,
.chat-panel header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.counter-panel header b,
.chat-panel header b {
  font-size: 13px;
  letter-spacing: 0.08em;
  color: #f4d58d;
}

.counter-panel header button,
.chat-panel header button {
  width: 22px;
  height: 22px;
  border-radius: 6px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  background: transparent;
  color: #cfe6da;
  cursor: pointer;
  font-size: 14px;
  line-height: 1;
}

.counter-grid {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 6px;
}

.cnt {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  padding: 6px 2px;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.045);
  border: 1px solid rgba(255, 255, 255, 0.06);
}

.cnt span {
  font-size: 11px;
  color: rgba(207, 230, 218, 0.7);
}

.cnt b {
  font-size: 15px;
  color: #f4d58d;
  font-variant-numeric: tabular-nums;
}

.cnt.zero {
  opacity: 0.35;
}

.cnt.zero b {
  color: #9db3a7;
}

.counter-note {
  margin: 10px 0 0;
  font-size: 10.5px;
  line-height: 1.5;
  color: rgba(207, 230, 218, 0.42);
}

/* ---------- 快捷语 ---------- */
.chat-panel {
  position: absolute;
  right: 18px;
  bottom: 76px;
  z-index: 12;
  width: 268px;
  padding: 14px;
  border-radius: 16px;
  background: linear-gradient(180deg, rgba(13, 40, 30, 0.98), rgba(6, 22, 16, 0.98));
  border: 1px solid rgba(232, 185, 105, 0.28);
  box-shadow: 0 22px 50px rgba(0, 0, 0, 0.5);
}

.phrase-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.phrase-list button {
  padding: 8px 10px;
  text-align: left;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.07);
  background: rgba(255, 255, 255, 0.04);
  color: #d7e8dd;
  font-size: 12px;
  font-family: inherit;
  cursor: pointer;
  transition: background 0.15s ease;
}

.phrase-list button:hover {
  background: rgba(232, 185, 105, 0.14);
}

.emoji-row {
  display: flex;
  justify-content: space-between;
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px solid rgba(255, 255, 255, 0.07);
}

.emoji-row button {
  width: 34px;
  height: 34px;
  border-radius: 9px;
  font-size: 17px;
  border: 1px solid rgba(255, 255, 255, 0.07);
  background: rgba(255, 255, 255, 0.04);
  cursor: pointer;
}

.emoji-row button:hover {
  background: rgba(232, 185, 105, 0.16);
}

.waiting-note {
  position: absolute;
  left: 50%;
  bottom: 186px;
  transform: translateX(-50%);
  z-index: 2;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 6px 14px;
  border-radius: 999px;
  font-size: 11.5px;
  color: rgba(207, 230, 218, 0.55);
  background: rgba(4, 20, 14, 0.4);
  border: 1px solid rgba(255, 255, 255, 0.07);
  white-space: nowrap;
}

.pulse-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #43d17c;
  box-shadow: 0 0 8px #43d17c;
  animation: pulse 1.4s ease-in-out infinite;
}

@keyframes pulse {
  0%, 100% { opacity: 0.4; }
  50% { opacity: 1; }
}

/* ---------- 提示与弹层 ---------- */
.toast {
  position: fixed;
  left: 50%;
  top: 18px;
  transform: translateX(-50%);
  background: #b42318;
  color: #fff;
  padding: 9px 18px;
  border-radius: 10px;
  font-size: 13px;
  box-shadow: 0 12px 30px rgba(0, 0, 0, 0.45);
  z-index: 30;
}

.toast.info {
  background: #1f5b43;
}

.overlay {
  position: fixed;
  inset: 0;
  background: rgba(3, 10, 7, 0.74);
  backdrop-filter: blur(7px);
  display: grid;
  place-items: center;
  z-index: 20;
  padding: 18px;
}

.result {
  width: 360px;
  max-width: 100%;
  background: linear-gradient(180deg, #143226, #0a1a13);
  border: 1px solid rgba(255, 255, 255, 0.1);
  border-radius: 20px;
  padding: 26px 26px 22px;
  text-align: center;
  box-shadow: 0 40px 80px rgba(0, 0, 0, 0.6);
  animation: pop-in 0.4s cubic-bezier(0.34, 1.5, 0.64, 1) both;
}

@keyframes pop-in {
  from { opacity: 0; transform: scale(0.9) translateY(12px); }
  to { opacity: 1; transform: scale(1) translateY(0); }
}

.result.settle.win {
  border-color: rgba(232, 185, 105, 0.55);
  box-shadow:
    0 40px 80px rgba(0, 0, 0, 0.6),
    0 0 70px rgba(232, 185, 105, 0.2),
    0 0 26px rgba(232, 185, 105, 0.16);
}

.eyebrow {
  margin: 0 0 4px;
  font-size: 10.5px;
  letter-spacing: 0.24em;
  color: rgba(244, 213, 141, 0.7);
}

.result h2 {
  margin: 0;
  font-size: 30px;
  letter-spacing: 0.06em;
}

.result.win h2 {
  background: linear-gradient(160deg, #fff0c8, #cf9a45 78%);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
  filter: drop-shadow(0 0 16px rgba(232, 185, 105, 0.4));
}

.result-sub {
  margin: 8px 0 16px;
  font-size: 12px;
  color: var(--muted);
}

.settle-chips {
  display: flex;
  justify-content: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.settle-chips span {
  padding: 4px 9px;
  border-radius: 999px;
  font-size: 10.5px;
  color: #f4d58d;
  background: rgba(232, 185, 105, 0.1);
  border: 1px solid rgba(232, 185, 105, 0.25);
}

.settle-chips span.spring {
  color: #ffd88f;
  background: rgba(232, 185, 105, 0.18);
}

.settle-list {
  list-style: none;
  padding: 0;
  margin: 0 0 14px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.settle-list li {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 9px 12px;
  border-radius: 10px;
  font-size: 13px;
  color: #d7e8dd;
  background: rgba(255, 255, 255, 0.035);
  border: 1px solid transparent;
}

.settle-list li.self {
  border-color: rgba(232, 185, 105, 0.28);
  background: rgba(232, 185, 105, 0.07);
}

.settle-list li.win .who {
  color: #f4d58d;
}

.settle-list .who {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.settle-list em {
  font-style: normal;
  font-size: 10px;
  color: rgba(207, 230, 218, 0.55);
  padding: 1px 5px;
  border-radius: 4px;
  border: 1px solid rgba(255, 255, 255, 0.08);
}

.pts {
  color: #6ee7a8;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.pts.minus {
  color: #f0857c;
}

/* ---------- 过渡 ---------- */
.pop-enter-active,
.pop-leave-active {
  transition: opacity 0.16s ease, transform 0.16s ease;
}

.pop-enter-from,
.pop-leave-to {
  opacity: 0;
  transform: translateY(6px) scale(0.96);
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.18s ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}

/* ---------- 响应式 ---------- */
@media (max-width: 1080px) {
  .arena {
    grid-template-columns: 200px minmax(0, 1fr) 200px;
  }

  .p-name {
    max-width: 110px;
  }
}

@media (max-width: 860px) {
  .table {
    padding: 10px 10px 14px;
  }

  .arena {
    min-height: 660px;
    padding: 10px 12px 12px;
    border-radius: 24px;
    grid-template-columns: 1fr 1fr;
    grid-template-rows: auto auto minmax(140px, 1fr) auto auto;
    grid-template-areas:
      'top top'
      'left right'
      'center center'
      'hand hand'
      'bar bar';
    gap: 8px;
  }

  .self-seat {
    display: none;
  }

  .self-seat .avatar-wrap {
    width: 46px;
    height: 46px;
  }

  .self-seat .avatar {
    width: 34px;
    height: 34px;
    font-size: 13px;
  }

  .self-seat .p-score,
  .self-seat .p-count {
    display: none;
  }

  .player {
    padding: 7px 8px;
    gap: 7px;
    margin-top: 8px;
    min-width: 0;
  }

  .player.right {
    flex-direction: row;
    text-align: left;
  }

  .player.right .p-name,
  .player.right .p-count {
    justify-content: flex-start;
  }

  .player.right .bubble {
    left: 50%;
    right: auto;
    transform: translateX(-50%);
  }

  .avatar-wrap {
    width: 46px;
    height: 46px;
  }

  .avatar {
    width: 34px;
    height: 34px;
    font-size: 13px;
  }

  .role {
    font-size: 9px;
    padding: 0 5px;
  }

  .p-name {
    max-width: 82px;
    font-size: 12.5px;
  }

  .p-score {
    font-size: 11px;
  }

  .p-count {
    font-size: 10px;
  }

  .tiny {
    display: none;
  }

  .topline {
    gap: 6px;
  }

  .tag.ghost {
    display: none;
  }

  .stakes {
    padding: 5px 9px;
    gap: 6px;
  }

  .times {
    font-size: 16px;
  }

  .stake-label {
    font-size: 10px;
  }

  .phase-chip {
    display: none;
  }

  .bottom-cards {
    min-height: 56px;
  }

  .bottom-cards .card.small,
  .bottom-cards .card-back {
    width: 34px;
    height: 48px;
  }

  .hand-area {
    padding-top: 24px;
  }

  .reveal-panel {
    padding: 10px 12px 12px;
  }

  .reveal-who {
    width: 68px;
  }

  .reveal-cards .card {
    margin-left: -30px;
  }

  .hand .card {
    margin-left: -42px;
  }

  .action-bar {
    flex-direction: column;
    align-items: stretch;
    justify-content: center;
    gap: 8px;
  }

  .utilities {
    display: flex;
    justify-content: center;
    width: 100%;
  }

  .controls {
    justify-content: center;
    width: 100%;
  }

  .btn {
    padding: 10px 18px;
    font-size: 13px;
  }

  .waiting-note {
    bottom: 210px;
    max-width: 90%;
    white-space: normal;
    text-align: center;
  }

  .counter-panel,
  .chat-panel {
    left: 10px;
    right: 10px;
    bottom: 70px;
    width: auto;
  }
}

@media (max-width: 520px) {
  .brand-text small,
  .room-code {
    display: none;
  }

  .hand .card {
    margin-left: -50px;
  }

  .arena {
    min-height: 600px;
  }

  .self-seat {
    display: none;
  }

  .counter-grid {
    grid-template-columns: repeat(5, 1fr);
  }
}

/* ---------- 承诺徽章、一键验牌与炸弹震动 ---------- */
.topline-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.commit-chip {
  padding: 5px 11px;
  border-radius: 999px;
  font-size: 11px;
  font-family: inherit;
  color: rgba(207, 230, 218, 0.78);
  background: rgba(4, 20, 14, 0.45);
  border: 1px solid rgba(255, 255, 255, 0.12);
  cursor: pointer;
  transition: border-color 0.15s ease, background 0.15s ease, color 0.15s ease;
}

.commit-chip:hover {
  border-color: rgba(232, 185, 105, 0.45);
  color: #f4d58d;
}

.commit-chip.verified {
  color: #82e6b0;
  border-color: rgba(67, 209, 124, 0.42);
  background: rgba(67, 209, 124, 0.12);
  font-weight: 600;
}

.arena.bomb-shake {
  animation: bomb-shake 0.38s cubic-bezier(0.36, 0.07, 0.19, 0.97);
}

.play-announce {
  position: absolute;
  left: 50%;
  top: 27%;
  z-index: 6;
  transform: translate(-50%, -50%);
  padding: 6px 24px;
  border-radius: 999px;
  background: radial-gradient(ellipse at center, rgba(4, 18, 12, 0.72), transparent 74%);
  color: #ffe9b8;
  font-size: clamp(22px, 3.2vw, 38px);
  font-weight: 800;
  letter-spacing: 0.18em;
  text-shadow: 0 2px 0 rgba(80, 40, 0, 0.35), 0 0 26px rgba(232, 185, 105, 0.45);
  pointer-events: none;
  white-space: nowrap;
  animation: announce-pop 0.36s cubic-bezier(0.2, 0.9, 0.3, 1.25) both;
}

.announce-enter-active,
.announce-leave-active {
  transition: opacity 0.22s ease;
}

.announce-enter-from,
.announce-leave-to {
  opacity: 0;
}

@keyframes announce-pop {
  from { opacity: 0; letter-spacing: 0.34em; filter: blur(4px); }
  to { opacity: 1; letter-spacing: 0.18em; filter: blur(0); }
}

@keyframes bomb-shake {
  0%, 100% { transform: translate(0, 0); }
  15% { transform: translate(-5px, 3px); }
  30% { transform: translate(5px, -3px); }
  45% { transform: translate(-4px, -2px); }
  60% { transform: translate(4px, 2px); }
  75% { transform: translate(-2px, 1px); }
}

.verify-overlay {
  z-index: 25;
}

.verify-modal {
  width: min(640px, 100%);
  max-height: 88vh;
  overflow-y: auto;
  text-align: left;
  padding: 24px;
}

.verify-modal .eyebrow,
.verify-modal h2 {
  text-align: center;
}

.verify-modal h2 {
  font-size: 24px;
  margin-bottom: 14px;
}

.verify-banner {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 11px 14px;
  border-radius: 12px;
  font-size: 13px;
  margin-bottom: 14px;
}

.verify-banner.ok {
  color: #a9f5cb;
  background: rgba(67, 209, 124, 0.12);
  border: 1px solid rgba(67, 209, 124, 0.35);
}

.verify-banner.fail {
  color: #ffb4a8;
  background: rgba(229, 83, 75, 0.14);
  border: 1px solid rgba(229, 83, 75, 0.35);
}

.verify-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex: none;
  background: currentColor;
  box-shadow: 0 0 8px currentColor;
}

.verify-checks {
  list-style: none;
  padding: 0;
  margin: 0 0 14px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.verify-checks li {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 10px;
  font-size: 12.5px;
  background: rgba(255, 255, 255, 0.035);
  border: 1px solid rgba(255, 255, 255, 0.07);
}

.verify-checks li.pass em {
  color: #6ee7a8;
}

.verify-checks li:not(.pass) em {
  color: #f0857c;
}

.verify-checks em {
  font-style: normal;
  font-size: 12px;
  font-weight: 600;
  text-align: right;
}

.verify-sub {
  margin: 0 0 8px;
  font-size: 11.5px;
  color: rgba(207, 230, 218, 0.65);
}

.verify-swaps {
  margin-bottom: 14px;
}

.swap-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.swap-tags span {
  padding: 4px 9px;
  border-radius: 8px;
  font-size: 11.5px;
  color: #f4d58d;
  background: rgba(232, 185, 105, 0.12);
  border: 1px solid rgba(232, 185, 105, 0.28);
}

.verify-replay {
  padding: 12px;
  border-radius: 12px;
  background: rgba(4, 18, 12, 0.45);
  border: 1px solid rgba(255, 255, 255, 0.07);
  margin-bottom: 12px;
}

.verify-hand-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 8px;
}

.verify-seat {
  flex: none;
  width: 78px;
  font-size: 11.5px;
  color: #d7e8dd;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.verify-seat em {
  display: inline-block;
  margin-left: 4px;
  font-style: normal;
  font-size: 10px;
  color: #f4d58d;
}

.verify-cards {
  display: flex;
  align-items: center;
  flex: 1;
  min-width: 0;
  overflow-x: auto;
  padding: 2px 0;
}

.verify-cards .card {
  margin-left: -24px;
}

.verify-cards .card:first-child {
  margin-left: 0;
}

.verify-params {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 14px;
  font-size: 11px;
}

.verify-params > div {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 10px;
  border-radius: 8px;
  background: rgba(0, 0, 0, 0.25);
}

.verify-params span {
  flex: none;
  width: 74px;
  color: rgba(207, 230, 218, 0.6);
}

.verify-params code {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: #9ee7c0;
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
}

.verify-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

@media (prefers-reduced-motion: reduce) {
  *,
  *::before,
  *::after {
    animation-duration: 0.01ms !important;
    animation-iteration-count: 1 !important;
    transition-duration: 0.01ms !important;
  }
}
</style>
