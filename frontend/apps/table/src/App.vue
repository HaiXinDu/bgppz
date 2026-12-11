<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { WzComplianceNotice, WzToast } from '@wz/ui'
import ActionBar from './components/ActionBar.vue'
import CenterStage from './components/CenterStage.vue'
import ChatPanel from './components/ChatPanel.vue'
import CounterPanel from './components/CounterPanel.vue'
import HandFan from './components/HandFan.vue'
import SeatPanel from './components/SeatPanel.vue'
import SettleModal from './components/SettleModal.vue'
import StatusOverlay from './components/StatusOverlay.vue'
import TableHud from './components/TableHud.vue'
import TableTopline from './components/TableTopline.vue'
import VerifyDealModal from './components/VerifyDealModal.vue'
import { useTableAudio } from './composables/useTableAudio'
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
  toggleReady,
  type ActionView,
  type SeatView
} from './game'
import { soundMuted, toggleSound } from './sound'
import { PLAY_TYPE_LABEL, RANK_ROWS, sortHand } from './utils/tableHelpers'
import { verifyTableDeal, type DealVerificationReport } from './verifyDeal'

const tick = ref(Date.now())
const showCounter = ref(false)
const showChat = ref(false)
const resultHidden = ref(false)
const showVerify = ref(false)
let timer: number | undefined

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
const highestBid = computed(() => {
  const bids = (view.value?.actions ?? []).filter((action) => action.type === 'BID')
  return bids.reduce((max, action) => Math.max(max, action.score), 0)
})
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

const counterRows = computed(() => {
  const left: Record<string, number> = {}
  for (const row of RANK_ROWS) left[row.key] = row.max
  const decorate = (code: string) => {
    const key = code === 'JB' ? 'SJ' : code === 'JR' ? 'BJ' : code.slice(1)
    if (left[key] !== undefined) left[key] = Math.max(0, left[key] - 1)
  }
  const known = new Set<string>(game.hand)
  for (const action of view.value?.actions ?? []) {
    if (action.type === 'PLAY') action.cards.forEach((code) => known.add(code))
  }
  known.forEach(decorate)
  return RANK_ROWS.map((row) => ({ ...row, left: left[row.key] }))
})

const sortedHand = computed(() => sortHand(game.hand))

function isActing(seat: number | null | undefined): boolean {
  return seat !== null && seat !== undefined && view.value?.currentSeat === seat
    && (phase.value === 'BIDDING' || phase.value === 'PLAYING')
}

function seatName(seat: number | null | undefined): string {
  if (seat === null || seat === undefined || seat < 0) return '牌桌'
  return view.value?.seats[seat]?.nickname ?? '玩家'
}

function roleOf(seat: number | null | undefined): '地主' | '农民' | '' {
  if (seat === null || seat === undefined || seat < 0) return ''
  if ((view.value?.landlordSeat ?? -1) < 0) return ''
  if (view.value?.landlordSeat === seat) return '地主'
  return view.value?.seats[seat]?.occupied ? '农民' : ''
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

const showResult = computed(() => phase.value === 'SETTLE' && !resultHidden.value)
const lockedCommit = computed(() => {
  const id = view.value?.handId
  return id ? (game.lockedCommits[id] ?? null) : null
})
const verifyReport = computed<DealVerificationReport | null>(() => {
  if (!showVerify.value || !view.value) return null
  return verifyTableDeal(view.value, lockedCommit.value)
})

const { announce, bombShake } = useTableAudio({
  view,
  phase,
  myTurn,
  remaining,
  didWin,
  onLeaveSettle: () => {
    resultHidden.value = false
    showVerify.value = false
  }
})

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
  if (!game.authenticated) return
  try {
    await connect()
  } catch (error) {
    game.error = error instanceof Error ? error.message : String(error)
  }
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
  disconnect()
})
</script>

<template>
  <main class="table-app">
    <TableHud
      :room-code="view?.roomCode ?? ''"
      :connected="game.connected"
      :base-score="baseScore"
      :coin="game.coin"
      :practice="!!view?.practice"
      :phase="phase"
      :result-hidden="resultHidden"
      :has-server-seed="!!view?.serverSeed"
      :sound-muted="soundMuted"
      @copy-invite="copyInvite"
      @show-result="resultHidden = false"
      @show-verify="showVerify = true"
      @toggle-sound="toggleSound"
      @toggle-counter="showCounter = !showCounter"
      @leave="leave"
    />

    <div v-if="game.reconnecting" class="banner" role="status">连接已断开，正在自动重连…</div>

    <div class="arena-rail">
      <section class="arena" :class="{ 'bomb-shake': bombShake }">
        <div class="arena-watermark" aria-hidden="true">
          <span class="wm-spade">♠</span>
          <span class="wm-text">拾光牌桌 · VIP CARD ROOM</span>
        </div>

      <transition name="announce">
        <div v-if="announce" class="play-announce" aria-live="polite">{{ announce }}</div>
      </transition>

      <TableTopline
        :bottom-cards="bottomCards"
        :phase="phase"
        :base-score="baseScore"
        :multiplier="multiplier"
        :bomb-count="bombCount"
        :spring-tag="springTag"
        :seed-commit="view?.seedCommit"
        :has-server-seed="!!view?.serverSeed"
        @show-verify="showVerify = true"
        @copy-commit="copyCommit"
      />

      <SeatPanel
        :seat="leftSeat"
        side="left"
        :acting="isActing(leftSeat?.seat)"
        :remaining="remaining"
        :role="roleOf(leftSeat?.seat)"
        :bubble="bubbleOf(leftSeat?.seat)"
      />

      <SeatPanel
        :seat="rightSeat"
        side="right"
        :acting="isActing(rightSeat?.seat)"
        :remaining="remaining"
        :role="roleOf(rightSeat?.seat)"
        :bubble="bubbleOf(rightSeat?.seat)"
      />

      <CenterStage
        :phase="phase"
        :reveal-rows="revealRows"
        :last-play="lastPlay"
        :last-play-owner="seatName(view?.lastPlaySeat)"
        :play-type-label="playTypeLabel"
        :stage-hint="stageHint"
        :waiting-for-play="waitingForPlay"
        :remaining="remaining"
        :current-actor-name="seatName(view?.currentSeat)"
      />

      <SeatPanel
        :seat="me"
        side="mine"
        :acting="isActing(game.seat)"
        :remaining="remaining"
        :role="roleOf(game.seat)"
        :bubble="bubbleOf(game.seat)"
        :self-hand-count="game.hand.length"
        :is-trustee="isTrustee"
      />

      <HandFan
        :hand="sortedHand"
        :selected="game.selected"
        :phase="phase"
        :waiting-text="waitingText"
      />

      <ActionBar
        :phase="phase"
        :can-ready="canReady"
        :is-ready="!!me?.ready"
        :is-trustee="isTrustee"
        :waiting-for-bid="waitingForBid"
        :can-act-now="canAct()"
        :selected-count="game.selected.length"
        :has-last-play="!!lastPlay.length"
        :highest-bid="highestBid"
        :current-actor-name="seatName(view?.currentSeat)"
        :remaining="remaining"
        @toggle-counter="showCounter = !showCounter"
        @toggle-chat="showChat = !showChat"
        @ask-trustee="askTrustee"
        @toggle-ready="toggleReady"
        @cancel-trustee="cancelTrustee"
        @bid="bid"
        @clear-selection="game.selected = []"
        @request-hint="requestHint"
        @pass="pass"
        @play-selected="playSelected"
      />

      <CounterPanel :open="showCounter" :rows="counterRows" @close="showCounter = false" />
      <ChatPanel :open="showChat" @close="showChat = false" @say="say" />

      <div v-if="phase === 'WAITING'" class="waiting-note">
        <span class="pulse-dot"></span>
        {{ waitingText }}
      </div>
      </section>
    </div>

    <WzToast :message="game.error || game.message" :kind="game.error ? 'error' : 'info'" />

    <StatusOverlay
      :dissolved="game.dissolved"
      :authenticated="game.authenticated"
      @leave="leave"
      @login="redirectToLogin"
    />

    <SettleModal
      :open="showResult"
      :did-win="didWin"
      :is-landlord="isLandlord"
      :landlord-won="view?.winnerSeat === view?.landlordSeat"
      :base-score="baseScore"
      :coin="game.coin"
      :multiplier="multiplier"
      :bomb-count="bombCount"
      :spring-tag="springTag"
      :has-server-seed="!!view?.serverSeed"
      :rows="settleRows"
      @ready="toggleReady"
      @verify="showVerify = true"
      @hide="resultHidden = true"
      @leave="leave"
    />

    <VerifyDealModal
      :open="showVerify"
      :report="verifyReport"
      :seats="view?.seats ?? []"
      :landlord-seat="view?.landlordSeat ?? -1"
      @close="showVerify = false"
      @copy-params="copyVerifyParams"
    />

    <WzComplianceNotice />
  </main>
</template>

<style scoped>
.banner {
  padding: 9px 14px;
  border-radius: var(--radius-md);
  border: 1px solid rgba(255, 180, 84, 0.4);
  background: var(--accent-warn-soft);
  color: var(--accent-warn);
  text-align: center;
  font-size: 13px;
  font-weight: 600;
}

.arena-rail {
  flex: 1;
  display: flex;
  padding: 10px;
  border-radius: 36px;
  border: 1px solid rgba(245, 196, 105, 0.24);
  background: linear-gradient(155deg, #43271a 0%, #24130b 48%, #150b07 100%);
  box-shadow:
    inset 0 2px 3px rgba(255, 224, 178, 0.14),
    inset 0 -3px 8px rgba(0, 0, 0, 0.72),
    0 24px 56px rgba(0, 0, 0, 0.65);
}

.arena {
  position: relative;
  flex: 1;
  display: grid;
  grid-template-columns: 184px minmax(0, 1fr) 184px;
  grid-template-rows: auto minmax(180px, 1fr) auto auto;
  grid-template-areas:
    'top top top'
    'left center right'
    'self hand hand'
    'bar bar bar';
  gap: 14px;
  padding: 20px 24px 18px;
  border-radius: 28px;
  border: 1px solid rgba(245, 196, 105, 0.28);
  background:
    radial-gradient(680px 360px at 50% 40%, rgba(42, 184, 122, 0.24), transparent 68%),
    radial-gradient(1100px 600px at 50% 50%, rgba(16, 74, 49, 0.6), transparent 82%),
    repeating-radial-gradient(circle at 50% 50%, rgba(255, 255, 255, 0.012) 0 1px, transparent 1px 4px),
    linear-gradient(168deg, #0c2b1e 0%, #071710 100%);
  box-shadow:
    inset 0 0 0 1px rgba(245, 196, 105, 0.1),
    inset 0 26px 68px rgba(0, 0, 0, 0.45);
  overflow: hidden;
}

.arena::before {
  content: '';
  position: absolute;
  inset: 12px;
  border-radius: 20px;
  border: 1px solid rgba(245, 196, 105, 0.12);
  pointer-events: none;
}

.arena.bomb-shake {
  animation: wz-shake 400ms ease-in-out;
}

.arena-watermark {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  color: rgba(245, 196, 105, 0.045);
  pointer-events: none;
  user-select: none;
}

.wm-spade {
  font-size: 148px;
  line-height: 0.9;
}

.wm-text {
  font-size: 12px;
  font-weight: 800;
  letter-spacing: 0.36em;
}

.play-announce {
  position: absolute;
  top: 42%;
  left: 50%;
  transform: translate(-50%, -50%);
  z-index: 30;
  padding: 12px 32px;
  border-radius: var(--radius-pill);
  border: 1.5px solid var(--accent-gold-hi);
  background: radial-gradient(circle, rgba(24, 18, 10, 0.96), rgba(9, 13, 17, 0.94));
  color: var(--accent-gold-hi);
  font-size: 28px;
  font-weight: 900;
  letter-spacing: 0.1em;
  text-shadow: 0 2px 14px rgba(245, 196, 105, 0.55);
  box-shadow: 0 0 42px rgba(245, 196, 105, 0.36), 0 16px 40px rgba(0, 0, 0, 0.65);
  animation: wz-win-burst 1s ease;
  pointer-events: none;
}

.waiting-note {
  position: absolute;
  left: 50%;
  bottom: 72px;
  transform: translateX(-50%);
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 5px 12px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-win);
  background: rgba(9, 13, 17, 0.78);
  color: var(--accent-win);
  font-size: 12px;
}

.pulse-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--accent-win);
  animation: wz-pulse-dot 1.8s infinite;
}

.announce-enter-active,
.announce-leave-active {
  transition: opacity 200ms ease, transform 200ms var(--ease-snappy);
}

.announce-enter-from,
.announce-leave-to {
  opacity: 0;
  transform: translate(-50%, -50%) scale(0.85);
}

@media (max-width: 860px) {
  .arena-rail {
    padding: 5px;
    border-radius: 24px;
  }

  .arena {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    grid-template-rows: auto auto auto auto auto;
    grid-template-areas:
      'top top'
      'left right'
      'center center'
      'hand hand'
      'bar bar';
    padding: 14px 12px;
    border-radius: 20px;
  }

  .arena::before {
    inset: 8px;
    border-radius: 14px;
  }
}
</style>
