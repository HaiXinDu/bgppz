<script setup lang="ts">
import { computed, defineAsyncComponent, onMounted, onUnmounted, ref } from 'vue'
import { WzComplianceNotice, WzToast } from '@wz/ui'
import ActionBar from './components/ActionBar.vue'
import CenterStage from './components/CenterStage.vue'
import Scenery from './components/Scenery.vue'
import HandFan from './components/HandFan.vue'
import SeatPanel from './components/SeatPanel.vue'
import StatusOverlay from './components/StatusOverlay.vue'
import TableEffects from './components/TableEffects.vue'
import TableHud from './components/TableHud.vue'
import TableTopline from './components/TableTopline.vue'

const ChatPanel = defineAsyncComponent(() => import('./components/ChatPanel.vue'))
const CounterPanel = defineAsyncComponent(() => import('./components/CounterPanel.vue'))
const SettleModal = defineAsyncComponent(() => import('./components/SettleModal.vue'))
const VerifyDealModal = defineAsyncComponent(() => import('./components/VerifyDealModal.vue'))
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
  STICKER_COOLDOWN_MS,
  startTrustee,
  toggleReady,
  type ActionView,
  type SeatView
} from './game'
import { soundMuted, toggleSound } from './sound'
import { cardValue, canBeatPlay, PLAY_TYPE_LABEL, RANK_ROWS, sortHand } from './utils/tableHelpers'
import { verifyTableDeal, type DealVerificationReport } from './verifyDeal'

const tick = ref(Date.now())
const showCounter = ref(false)
const showChat = ref(false)
const stickerCooldown = computed(() => {
  const ms = Math.min(STICKER_COOLDOWN_MS, game.stickerReadyAt - tick.value)
  return Math.max(0, Math.ceil(ms / 1000))
})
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
const effectiveLastPlay = computed(() =>
  view.value?.lastPlaySeat === game.seat ? [] : lastPlay.value
)
const canPlaySelected = computed(
  () => phase.value === 'PLAYING' && game.selected.length > 0 && canBeatPlay(game.selected, effectiveLastPlay.value)
)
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

const lastPlayFrom = computed<'left' | 'right' | 'mine' | ''>(() => {
  const seat = view.value?.lastPlaySeat ?? -1
  if (seat < 0 || !lastPlay.value.length) return ''
  if (seat === game.seat) return 'mine'
  if (seat === leftSeat.value?.seat) return 'left'
  if (seat === rightSeat.value?.seat) return 'right'
  return ''
})

const lastPlayKey = computed(() => {
  const actions = view.value?.actions ?? []
  let playCount = 0
  for (const a of actions) {
    if (a.type === 'PLAY') playCount += 1
  }
  return `${view.value?.handId ?? ''}:${playCount}:${lastPlay.value.join(',')}`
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

const grouped = ref(false)
function clearOnBlank(event: MouseEvent) {
  if (!(event.target as Element).closest('button, .hand, .tbl-modal, input, .player, .self-seat')) game.selected = []
}
const sortedHand = computed(() => {
  const hand = sortHand(game.hand)
  if (!grouped.value) return hand
  const sizes = new Map<number, number>()
  for (const card of hand) {
    const rank = cardValue(card)
    sizes.set(rank, (sizes.get(rank) ?? 0) + 1)
  }
  return hand.sort((a, b) => sizes.get(cardValue(b))! - sizes.get(cardValue(a))!)
})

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

function settleDeltaOf(seat: number | null | undefined): number | null {
  if (phase.value !== 'SETTLE' || seat === null || seat === undefined || seat < 0) return null
  return view.value?.deltas?.[seat] ?? null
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

const { activeEffect, shakeLevel, dealWave } = useTableAudio({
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
      gameMode: current.gameMode === 'NO_SHUFFLE' ? 'NO_SHUFFLE' : 'CLASSIC',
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
  if (sendChat(text)) showChat.value = false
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

function onKeydown(event: KeyboardEvent) {
  const target = event.target as HTMLElement | null
  if (showChat.value) {
    if (event.key === 'Escape') showChat.value = false
    return
  }
  if (target?.closest('.chat-trigger') && (event.key === 'Enter' || event.key === ' ')) return
  if (target && ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)) return
  if (showResult.value || showVerify.value || document.querySelector('dialog[open]')) return

  if (event.key === 'Escape' && game.selected.length > 0) {
    event.preventDefault()
    game.selected = []
    return
  }
  if (!canAct()) return

  if ((event.key === 'Enter' || event.key === ' ') && canPlaySelected.value) {
    event.preventDefault()
    playSelected()
  } else if ((event.key === 'h' || event.key === 'H') && !event.ctrlKey && !event.metaKey) {
    event.preventDefault()
    requestHint()
  } else if ((event.key === 'p' || event.key === 'P') && effectiveLastPlay.value.length > 0 && !event.ctrlKey && !event.metaKey) {
    event.preventDefault()
    pass()
  }
}

onMounted(async () => {
  timer = window.setInterval(() => (tick.value = Date.now()), 500)
  window.addEventListener('keydown', onKeydown)
  if (!game.authenticated) return
  try {
    await connect()
  } catch (error) {
    game.error = error instanceof Error ? error.message : String(error)
  }
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
  window.removeEventListener('keydown', onKeydown)
  disconnect()
})
</script>

<template>
  <main class="table-app">
    <TableHud
      v-if="view"
      :room-code="view.roomCode"
      :connected="game.connected"
      :coin="game.coin"
      :practice="!!view?.practice"
      :bot-level="view.botLevel"
      :game-mode="view?.gameMode === 'NO_SHUFFLE' ? 'NO_SHUFFLE' : 'CLASSIC'"
      :phase="phase"
      :result-hidden="resultHidden"
      :has-server-seed="!!view?.serverSeed"
      :sound-muted="soundMuted"
      @copy-invite="copyInvite"
      @show-result="resultHidden = false"
      @show-verify="showVerify = true"
      @toggle-sound="toggleSound"
      @leave="leave"
    />

    <div v-if="game.reconnecting" class="banner" role="status">连接已断开，正在自动重连…</div>

    <div class="arena-rail">
      <section
        class="arena"
        @dblclick="clearOnBlank"
        :class="{
          'bomb-shake': shakeLevel === 'bomb',
          'rocket-shake': shakeLevel === 'rocket',
          'my-turn-glow': myTurn && (phase === 'BIDDING' || phase === 'PLAYING'),
          'urgent-glow': myTurn && (phase === 'BIDDING' || phase === 'PLAYING') && remaining > 0 && remaining <= 4
        }"
      >
        <div v-if="!view" class="syncing" role="status">
          <span>正在同步牌桌信息...</span>
          <button class="tbl-btn ghost" type="button" @click="leave">离开</button>
        </div>
        <template v-else>
        <Scenery />
        <TableEffects :effect="activeEffect" />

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
          :settle-delta="settleDeltaOf(leftSeat?.seat)"
        />

        <SeatPanel
          :seat="rightSeat"
          side="right"
          :acting="isActing(rightSeat?.seat)"
          :remaining="remaining"
          :role="roleOf(rightSeat?.seat)"
          :bubble="bubbleOf(rightSeat?.seat)"
          :settle-delta="settleDeltaOf(rightSeat?.seat)"
        />

        <CenterStage
          :phase="phase"
          :reveal-rows="revealRows"
          :last-play="lastPlay"
          :last-play-owner="seatName(view?.lastPlaySeat)"
          :last-play-from="lastPlayFrom"
          :last-play-key="lastPlayKey"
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
          :settle-delta="settleDeltaOf(game.seat)"
        />

        <HandFan
          :hand="sortedHand"
          :last-play="effectiveLastPlay"
          :selected="game.selected"
          :phase="phase"
          :is-landlord="isLandlord && phase === 'PLAYING'"
          :deal-wave="dealWave"
          :can-act-now="canAct()"
          :can-play-selected="canPlaySelected"
          :has-last-play="!!effectiveLastPlay.length"
        />

        <ActionBar
          :phase="phase"
          :grouped="grouped"
          @sort="grouped = !grouped"
          :can-ready="canReady"
          :is-ready="!!me?.ready"
          :is-trustee="isTrustee"
          :waiting-for-bid="waitingForBid"
          :can-act-now="canAct()"
          :selected-count="game.selected.length"
          :can-play-selected="canPlaySelected"
          :has-last-play="!!effectiveLastPlay.length"
          :highest-bid="highestBid"
          :current-actor-name="seatName(view?.currentSeat)"
          :remaining="remaining"
          :chat-open="showChat"
          @toggle-counter="showChat = false; showCounter = !showCounter"
          @toggle-chat="showCounter = false; showChat = !showChat"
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
        <ChatPanel v-if="showChat" :cooldown="stickerCooldown" @close="showChat = false" @say="say" />
        </template>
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
      :practice="!!view?.practice"
      :did-win="didWin"
      :is-landlord="isLandlord"
      :landlord-won="view?.winnerSeat === view?.landlordSeat"
      :base-score="baseScore"
      :coin="game.coin"
      :multiplier="multiplier"
      :bomb-count="bombCount"
      :spring-tag="springTag"
      :game-mode="view?.gameMode === 'NO_SHUFFLE' ? 'NO_SHUFFLE' : 'CLASSIC'"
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
.syncing {
  grid-area: 1 / 1 / -1 / -1;
  display: grid;
  place-content: center;
  justify-items: center;
  gap: 16px;
}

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
  min-width: 0;
  padding: 5px;
  border-radius: 28px;
  border: 1px solid rgba(245, 196, 105, 0.3);
  background:
    radial-gradient(600px 180px at 50% 0%, rgba(245, 196, 105, 0.14), transparent 72%),
    linear-gradient(155deg, #845a34, #37201a 22%, #372016 70%, #99663d);
  box-shadow:
    inset 0 2px 4px rgba(255, 224, 178, 0.18),
    inset 0 -3px 10px rgba(0, 0, 0, 0.78),
    0 26px 60px rgba(0, 0, 0, 0.68);
}

.arena {
  position: relative;
  flex: 1;
  display: grid;
  min-width: 0;
  --seat-width: clamp(150px, 14vw, 182px);
  grid-template-columns: var(--seat-width) minmax(0, 1fr) var(--seat-width);
  grid-template-rows: auto minmax(182px, 1fr) auto auto;
  grid-template-areas:
    'top top top'
    'left center right'
    'self hand hand'
    'bar bar bar';
  gap: 8px 14px;
  padding: 16px 24px;
  border-radius: 23px;
  border: 1px solid rgba(245, 196, 105, 0.32);
  background: #042925;
  box-shadow:
    inset 0 0 0 1px rgba(245, 196, 105, 0.12),
    inset 0 28px 72px rgba(0, 0, 0, 0.48);
  overflow: hidden;
  transition: box-shadow 260ms ease, border-color 260ms ease;
}

.arena::before {
  content: '';
  position: absolute;
  inset: 7px;
  border-radius: 17px;
  border: 1px solid rgba(245, 196, 105, 0.14);
  pointer-events: none;
}

.arena.my-turn-glow {
  border-color: rgba(245, 196, 105, 0.56);
  box-shadow:
    inset 0 0 38px rgba(245, 196, 105, 0.14),
    inset 0 0 0 1px rgba(255, 227, 163, 0.24),
    inset 0 28px 72px rgba(0, 0, 0, 0.42);
}

.arena.urgent-glow {
  border-color: rgba(255, 93, 108, 0.72);
  box-shadow:
    inset 0 0 46px rgba(255, 93, 108, 0.2),
    inset 0 0 0 1px rgba(255, 130, 140, 0.35),
    inset 0 28px 72px rgba(0, 0, 0, 0.44);
}

.arena.bomb-shake {
  animation: wz-shake 420ms ease-in-out;
}

.arena.rocket-shake {
  animation: wz-rocket-shake 600ms cubic-bezier(0.36, 0.07, 0.19, 0.97);
}

@keyframes wz-rocket-shake {
  0%,
  100% {
    transform: translate3d(0, 0, 0);
  }
  12% {
    transform: translate3d(-9px, 4px, 0) rotate(-0.35deg);
  }
  26% {
    transform: translate3d(9px, -4px, 0) rotate(0.35deg);
  }
  42% {
    transform: translate3d(-7px, -3px, 0) rotate(-0.2deg);
  }
  58% {
    transform: translate3d(7px, 3px, 0) rotate(0.2deg);
  }
  74% {
    transform: translate3d(-4px, 1px, 0);
  }
  88% {
    transform: translate3d(3px, -1px, 0);
  }
}

.arena > :not(.scenery, .fx-layer) { isolation: isolate; }
.arena::before { z-index: 1; border: 2px solid #a9efd34d; box-shadow: inset 0 0 7px #51e0be40; }
.arena-rail {
  background: repeating-linear-gradient(172deg,#481d0f22 0 2px,transparent 3px 7px),
    linear-gradient(148deg,#b97a40,#433125 25%,#17524b 60%,#8d5325);
}

@media (min-width: 861px) and (max-height: 760px) {
  .arena { padding: 12px 18px; gap: 4px 12px; }
}

@media (max-width: 860px) {
  .arena-rail {
    padding: 3px;
    border-radius: 18px;
  }

  .arena {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    grid-template-rows: auto auto minmax(120px, 1fr) auto auto auto;
    grid-template-areas:
      'top top'
      'left right'
      'center center'
      'self self'
      'hand hand'
      'bar bar';
    padding: 10px;
    gap: 6px;
    border-radius: 15px;

  }

  .arena::before {
    inset: 4px;
    border-radius: 11px;
  }
}
@media (max-width: 540px) and (max-height: 840px) {
  .arena { padding: 7px 9px; gap: 4px; grid-template-rows: auto auto minmax(106px, 1fr) auto auto auto; }
}
</style>

<style src="./styles/landscape.css"></style>
