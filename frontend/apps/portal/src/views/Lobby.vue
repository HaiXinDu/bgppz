<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { authState, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ApiError, http } from '../lib/http'
import { lobbySearch, pendingLobbySection } from '../lib/lobbyState'
import { openTableWithHandoff } from '../lib/navigation'

import { WzIcon, translate } from '@wz/ui'
import heroDdzz from '../assets/lobby/hero/mascot-ddzz.webp'

import { catalogError, games, loadCatalog, type LobbyGame } from '../lib/gameCatalog'
import { useLobbyActivity, rouletteColorOf } from '../lib/useLobbyActivity'
import { useDailyCheckin } from '../lib/useDailyCheckin'
import { useLobbySparkles } from '../lib/useLobbySparkles'

const sparklesRef = useLobbySparkles()
const { online, tickerItems, rouletteHistory, rouletteBetting, rouletteLeft, rouletteDashOffset,
  lotteryIssue, lotteryBet, lotteryCd, lotteryLastReds, lotteryLastBlue, beadCells, beadStats } = useLobbyActivity()
const { checkedInToday, claiming, reward, handleCheckin } = useDailyCheckin(showToast)

/* ---------- Types ---------- */
interface HealthBody {
  status: string
  dependencies?: Record<string, string>
}

interface RankRow {
  rank: number
  userId: number
  nickname: string
  coin: number
}

interface JoinResponse {
  tableId: number
  roomCode: string
  seat: number
}

type DdzzMode = 'CLASSIC' | 'NO_SHUFFLE'
type PracticeLevel = 'EASY' | 'NORMAL' | 'HARD'

interface HandRow {
  handId: number
  tableId: number
  gameMode?: DdzzMode
  baseScore: number
  multiplier: number
  seat: number
  landlordSeat: number
  won: boolean
  practice: boolean
  finalScore: number | null
  role: 'LANDLORD' | 'FARMER'
  endedAt: string | null
}

interface CategoryDef {
  key: string
  label: string
  match?: string[]
}

/* ---------- Utilities ---------- */
const fmt = (n: number) => Math.round(n).toLocaleString('zh-CN')
const pad = (n: number) => String(n).padStart(2, '0')
/* ---------- Static Metadata (aligned with wz-lobby) ---------- */
const CATEGORIES: CategoryDef[] = [
  { key: 'ALL', label: '全部' },
  { key: 'CARD', label: '棋牌' },
  { key: 'MAHJONG', label: '麻将' },
  { key: 'POKER', label: '扑克', match: ['HOLDEM', 'BLACKJACK', 'BACCARAT', 'POKER'] },
  { key: 'TABLE', label: '桌面', match: ['ROULETTE', 'TABLE'] },
  { key: 'SLOT', label: '电子' },
  { key: 'LOTTERY', label: '彩票' }
]

const HERO_TABS = [
  { key: 'ddzz', tab: '经典斗地主', icon: 'cards' },
  { key: 'lottery', tab: '幸运双色球', icon: 'lottery' },
  { key: 'holdem', tab: '德州扑克', icon: 'holdem' },
  { key: 'roulette', tab: '幸运轮盘', icon: 'roulette' }
] as const

const AVA_BG = ['#e8c27a', '#7fb0ff', '#6ee0a3', '#ff9a8b', '#c39bff', '#ffd36e', '#8fe3ff', '#f7a8d0']
/* ---------- Reactive State ---------- */
const router = useRouter()
const loggedIn = computed(() => isLoggedIn() && !!authState.user)
const busy = ref(false)

// Games & filters
const ddzz = computed(() => games.value.find(game => game.code === 'ddzz'))
const ddzzMode = ref<DdzzMode>('CLASSIC')
const practiceLevelKey = 'wz_ddzz_practice_level'
const savedLevel = localStorage.getItem(practiceLevelKey)
const practiceLevel = ref<PracticeLevel>(savedLevel === 'EASY' || savedLevel === 'HARD' ? savedLevel : 'NORMAL')
watch(practiceLevel, level => {
  try {
    localStorage.setItem(practiceLevelKey, level)
  } catch {
    // 浏览器禁止写入时仍可使用本次选择。
  }
})
const curCat = ref('ALL')
const catalogLoading = ref(!games.value.length)
const ddzzDisabled = computed(() => busy.value || ddzz.value?.status !== 'ON' || catalogError.value)

// Health
const health = ref<HealthBody | null>(null)
const healthFailed = ref(false)
const healthOk = computed(() => !healthFailed.value && health.value?.status === 'UP')
const healthLabel = computed(() => {
  if (healthFailed.value) return '服务暂时不可用'
  if (!health.value) return '服务状态检查中'
  return health.value.status === 'UP' ? '全服运行正常' : '部分服务波动'
})

// Toast
const toastMsg = ref('')
const toastVisible = ref(false)
let toastTimer: number | undefined

function showToast(msg: string) {
  toastMsg.value = msg
  toastVisible.value = true
  window.clearTimeout(toastTimer)
  toastTimer = window.setTimeout(() => {
    toastVisible.value = false
  }, 2600)
}

/* ---------- Hero Carousel ---------- */
const heroRef = ref<HTMLElement | null>(null)
const heroIdx = ref(0)
const heroTabs = ref<HTMLElement>()
watch(heroIdx, (index) => {
  const rail = heroTabs.value
  const tab = rail?.children[index] as HTMLElement | undefined
  if (!rail || !tab || rail.scrollWidth <= rail.clientWidth) return
  rail.scrollTo({ left: tab.offsetLeft - (rail.clientWidth - tab.offsetWidth) / 2 })
}, { flush: 'post' })
const heroPaused = ref(false)
const heroProgressKey = ref(0)
const heroPx = ref(0)
const heroPy = ref(0)
let swipeStartX: number | null = null

function goHero(i: number) {
  const len = HERO_TABS.length
  heroIdx.value = ((i % len) + len) % len
  heroProgressKey.value += 1
}

function onHeroTabAnimEnd(e: AnimationEvent, idx: number) {
  if (idx === heroIdx.value && e.animationName.includes('htabProgress')) {
    goHero(heroIdx.value + 1)
  }
}

function onHeroKeydown(e: KeyboardEvent) {
  if (e.key === 'ArrowLeft') goHero(heroIdx.value - 1)
  if (e.key === 'ArrowRight') goHero(heroIdx.value + 1)
}

function onHeroPointerDown(e: PointerEvent) {
  if (e.pointerType !== 'mouse') swipeStartX = e.clientX
}

function onHeroPointerUp(e: PointerEvent) {
  if (swipeStartX === null) return
  const dx = e.clientX - swipeStartX
  swipeStartX = null
  if (Math.abs(dx) > 50) goHero(heroIdx.value + (dx < 0 ? 1 : -1))
}

let heroMoveRaf = 0
let heroMoveEvt: MouseEvent | null = null
let heroRectCache: DOMRect | null = null

function onHeroMouseMove(e: MouseEvent) {
  heroMoveEvt = e
  if (heroMoveRaf) return
  heroMoveRaf = window.requestAnimationFrame(() => {
    heroMoveRaf = 0
    const evt = heroMoveEvt
    const el = heroRef.value
    if (!evt || !el) return
    if (!heroRectCache) heroRectCache = el.getBoundingClientRect()
    const r = heroRectCache
    if (!r.width || !r.height) return
    heroPx.value = Number(((evt.clientX - r.left) / r.width - 0.5).toFixed(3))
    heroPy.value = Number(((evt.clientY - r.top) / r.height - 0.5).toFixed(3))
  })
}

function onHeroMouseLeave() {
  if (heroMoveRaf) {
    window.cancelAnimationFrame(heroMoveRaf)
    heroMoveRaf = 0
  }
  heroMoveEvt = null
  heroRectCache = null
  heroPx.value = 0
  heroPy.value = 0
}

/* ---------- 6-Digit Room Code ---------- */
const codeDigits = ref<string[]>(['', '', '', '', '', ''])
const codeInputRefs = ref<(HTMLInputElement | null)[]>([])
const codeError = ref(false)

function setCodeInputRef(el: unknown, idx: number) {
  codeInputRefs.value[idx] = el as HTMLInputElement | null
}

function onCodeInput(idx: number, e: Event) {
  const inp = e.target as HTMLInputElement
  const clean = inp.value.replace(/\D/g, '').slice(-1)
  codeDigits.value[idx] = clean
  inp.value = clean
  if (clean && idx < 5) {
    codeInputRefs.value[idx + 1]?.focus()
  }
}

function onCodeKeydown(idx: number, e: KeyboardEvent) {
  if (e.key === 'Backspace' && !codeDigits.value[idx] && idx > 0) {
    codeInputRefs.value[idx - 1]?.focus()
  }
}

function onCodePaste(e: ClipboardEvent) {
  const digits = (e.clipboardData?.getData('text') || '').replace(/\D/g, '').slice(0, 6)
  if (!digits) return
  e.preventDefault()
  for (let i = 0; i < 6; i++) {
    codeDigits.value[i] = digits[i] ?? ''
  }
  codeInputRefs.value[Math.min(digits.length, 5)]?.focus()
}

function triggerCodeError() {
  codeError.value = false
  requestAnimationFrame(() => {
    codeError.value = true
    window.setTimeout(() => {
      codeError.value = false
    }, 400)
  })
}

async function submitRoomCode() {
  const code = codeDigits.value.join('')
  if (!/^\d{6}$/.test(code)) {
    codeInputRefs.value[codeDigits.value.indexOf('')]?.focus()
    triggerCodeError()
    showToast('请输入完整的 6 位房号')
    return
  }
  await enterTable(() => http<JoinResponse>('/api/tables/join-by-code', { body: { roomCode: code } }))
}

/* ---------- Real Table Entry Actions ---------- */
async function enterTable(joinCall: () => Promise<JoinResponse>) {
  if (!ddzz.value || ddzz.value.status !== 'ON' || catalogError.value) {
    showToast('斗地主暂不可用，请稍后再试')
    return
  }
  if (!loggedIn.value) {
    router.push({ path: '/login', query: { redirect: '/' } })
    return
  }
  if (busy.value) return
  busy.value = true
  try {
    const joined = await joinCall()
    await openTableWithHandoff(joined.tableId)
  } catch (e) {
    showToast(e instanceof ApiError ? e.message : '进入牌桌失败，请稍后重试')
  } finally {
    busy.value = false
  }
}

function quickStart() {
  return enterTable(() => http<JoinResponse>('/api/tables/quick-join', { body: { baseScore: ddzz.value?.minBet, gameMode: ddzzMode.value } }))
}

function practice() {
  return enterTable(() => http<JoinResponse>('/api/tables/practice', {
    body: { baseScore: ddzz.value?.minBet, level: practiceLevel.value, gameMode: ddzzMode.value }
  }))
}

function createFriendRoom() {
  return enterTable(() => http<JoinResponse>('/api/tables/friend-room', { body: { baseScore: ddzz.value?.minBet, gameMode: ddzzMode.value } }))
}

function playGame(code: string) {
  const g = games.value.find((item) => item.code === code)
  if (!g || catalogError.value) return showToast('游戏目录暂不可用')
  if (g.status === 'OFF') {
    showToast(`${g.name} 维护中，请稍后再来`)
    return
  }
  if (g.status === 'SOON') {
    showToast(`${g.name} 即将上线，敬请期待`)
    return
  }
  if (g.code === 'ddzz') {
    void quickStart()
    return
  }
  router.push(g.route)
}

/* ---------- Game Catalog Filtering ---------- */
function catMatch(c: CategoryDef, g: LobbyGame): boolean {
  if (c.key === 'ALL') return true
  if (c.match) return c.match.includes(g.category)
  return c.key === g.category
}

const categories = computed(() => CATEGORIES.map(c => ({
  ...c, count: games.value.filter(g => catMatch(c, g)).length
})))

function resetFilters() {
  lobbySearch.value = ''
  curCat.value = 'ALL'
}

const filteredGames = computed(() => {
  const cat = CATEGORIES.find((c) => c.key === curCat.value) ?? CATEGORIES[0]
  const kw = lobbySearch.value.trim().toLowerCase()
  return games.value.filter(
    (g) => catMatch(cat, g) && (!kw || [g.name, translate(g.name), g.code].some(name => name.toLowerCase().includes(kw)))
  )
})

watch(lobbySearch, (val, prev) => {
  if (!val.trim()) return
  curCat.value = 'ALL'
  if (prev.trim() || document.activeElement?.id === 'lobbyMobileSearch') return
  document.getElementById('lobby')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
})

/* ---------- Side Column: Profile & Check-in ---------- */
const recentHands = ref<HandRow[]>([])
const myRank = ref(-1)
const settledHands = computed(() => recentHands.value.filter((h) => h.finalScore !== null))
const winRateText = computed(() => {
  if (!settledHands.value.length) return '--'
  const wins = settledHands.value.filter((h) => h.won).length
  return `${((wins / settledHands.value.length) * 100).toFixed(1)}%`
})
const maxStreak = computed(() => {
  let best = 0
  let cur = 0
  for (const h of settledHands.value) {
    if (h.won) {
      cur += 1
      if (cur > best) best = cur
    } else {
      cur = 0
    }
  }
  return best
})
const vipLevel = computed(() => {
  const coin = authState.user?.coin ?? 0
  if (coin >= 500000) return 5
  if (coin >= 100000) return 4
  if (coin >= 30000) return 3
  if (coin >= 5000) return 2
  return 1
})
const vipProgress = computed(() => {
  const coin = authState.user?.coin ?? 0
  const thresholds = [0, 5000, 30000, 100000, 500000]
  const lv = vipLevel.value
  const floor = thresholds[lv - 1] ?? 0
  const ceil = thresholds[lv] ?? 500000
  const pct = lv === 5 ? 100 : Math.min(100, Math.max(0, Math.round(((coin - floor) / Math.max(1, ceil - floor)) * 100)))
  return { pct, remain: Math.max(0, ceil - coin), next: lv + 1 }
})

/* ---------- Side Column: Leaderboard ---------- */
type RankPeriod = 'day' | 'week' | 'total'
const rankTab = ref<RankPeriod>('day')
const rankRows = ref<RankRow[]>([])
const rankLoading = ref(false)
const rankError = ref(false)
let rankRequest = 0
async function loadLeaderboard(periodKey: RankPeriod) {
  const request = ++rankRequest
  rankTab.value = periodKey
  rankLoading.value = true
  rankError.value = false
  rankRows.value = []
  try {
    const rows = await http<RankRow[]>('/api/leaderboard?gameCode=global&limit=8&period=' + periodKey)
    if (request === rankRequest) rankRows.value = rows
  } catch {
    if (request === rankRequest) rankError.value = true
  } finally {
    if (request === rankRequest) rankLoading.value = false
  }
}

/* ---------- Side Column: Recent Records ---------- */
function formatShortTime(value: string | null): string {
  if (!value) return '刚刚'
  return value.slice(5, 16)
}

async function refreshCatalog() {
  catalogLoading.value = !games.value.length
  try {
    await loadCatalog()
  } finally {
    catalogLoading.value = false
  }
}

async function loadUserData() {
  if (!loggedIn.value) {
    recentHands.value = []
    myRank.value = -1
    return
  }
  const [profileRes, handsRes, meRankRes] = await Promise.allSettled([
    http<{ coin: number }>('/api/auth/me'),
    http<HandRow[]>('/api/hands/recent?limit=5'),
    http<{ rank: number }>('/api/leaderboard/me?gameCode=global')
  ])
  if (profileRes.status === 'fulfilled' && !claiming.value && !checkedInToday.value) {
    updateCoinBalance(profileRes.value.coin)
  }
  if (handsRes.status === 'fulfilled') {
    recentHands.value = handsRes.value
  }
  if (meRankRes.status === 'fulfilled') {
    myRank.value = meRankRes.value.rank
  }
}

function onVisibilityChange() {
  heroPaused.value = document.hidden
}

onMounted(async () => {
  document.addEventListener('visibilitychange', onVisibilityChange)

  // Handle pending anchor scroll from topbar navigation
  if (pendingLobbySection.value) {
    const target = pendingLobbySection.value
    pendingLobbySection.value = null
    await nextTick()
    document.getElementById(target)?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }

  // Parallel backend hydration
  const [healthRes] = await Promise.allSettled([
    http<HealthBody>('/api/health'),
    refreshCatalog(),
    loadLeaderboard('day'),
    loadUserData()
  ])
  if (healthRes.status === 'fulfilled') {
    health.value = healthRes.value
    healthFailed.value = false
  } else {
    health.value = null
    healthFailed.value = true
  }
})

onUnmounted(() => {
  onHeroMouseLeave()
  window.clearTimeout(toastTimer)
  document.removeEventListener('visibilitychange', onVisibilityChange)
})
</script>

<template>
  <div class="wz-lobby-root">
    <canvas ref="sparklesRef" id="sparkles" aria-hidden="true"></canvas>

    <!-- ========== 中奖播报 ========== -->
    <div v-if="tickerItems.length" class="ticker" role="marquee" aria-label="中奖播报">
      <span class="ticker__label"><WzIcon name="bell" :size="15" /> 播报</span>
      <div class="ticker__track">
        <div class="ticker__list">
          <template v-for="copy in 2" :key="copy">
            <span v-for="(item, idx) in tickerItems" :key="`${copy}-${idx}`">
              「{{ item.gameName }}」结算入账 <span class="coin coin--sm"></span><b>{{ fmt(item.amount) }}</b> 蛙币
            </span>
          </template>
        </div>
      </div>
    </div>

    <div class="layout">
      <!-- Hero 轮播 -->
      <section
        ref="heroRef"
        class="hero"
        :class="{ 'is-paused': heroPaused }"
        :style="{ '--px': heroPx, '--py': heroPy }"
        id="hero"
        aria-roledescription="carousel"
        aria-label="精选推荐"
        tabindex="0"
        @keydown="onHeroKeydown"
        @pointerdown="onHeroPointerDown"
        @pointerup="onHeroPointerUp"
        @pointercancel="swipeStartX = null"
        @mousemove="onHeroMouseMove"
        @mouseleave="onHeroMouseLeave"
      >
        <div class="hero__slides">
          <!-- Slide 1: 斗地主 -->
          <article class="slide slide--ddzz" :class="{ 'is-active': heroIdx === 0 }" :aria-hidden="heroIdx !== 0">
            <div class="slide__bg"><img :src="heroDdzz" fetchpriority="high" alt="" /></div>
            <div class="slide__body">
              <span class="pill">拾光精选</span>
              <h1>{{ ddzzMode === 'NO_SHUFFLE' ? '不洗牌斗地主' : '经典斗地主' }}<span class="seal">{{ ddzzMode === 'NO_SHUFFLE' ? '高能' : '三人' }}</span></h1>
              <p>{{ ddzzMode === 'NO_SHUFFLE' ? '牌型聚簇连发，炸弹飞机频出，局局高倍过瘾。' : '三人叫分，抢当地主。约上好友，开桌见分晓。' }}</p>
              <div class="slide__meta">
                <span v-if="online('ddzz')"><i class="dot dot--live"></i><b class="mono">{{ online('ddzz') }}</b> 人近期在线</span>
                <span>底分 <b>{{ ddzz?.minBet ?? "—" }}</b></span>
                <span><router-link to="/rules"><WzIcon name="shield" :size="15" /> 发牌可验证</router-link></span>
              </div>
              <div class="hero-controls">
                <div class="hero-mode" role="group" aria-label="斗地主玩法模式">
                  <button
                    type="button"
                    class="hero-mode__btn"
                    :class="{ 'is-active': ddzzMode === 'CLASSIC' }"
                    :aria-pressed="ddzzMode === 'CLASSIC'"
                    @click="ddzzMode = 'CLASSIC'"
                  >
                    经典模式
                  </button>
                  <button
                    type="button"
                    class="hero-mode__btn"
                    :class="{ 'is-active': ddzzMode === 'NO_SHUFFLE' }"
                    :aria-pressed="ddzzMode === 'NO_SHUFFLE'"
                    @click="ddzzMode = 'NO_SHUFFLE'"
                  >
                    不洗牌模式
                  </button>
                </div>
              </div>
              <div class="slide__cta">
                <button type="button" class="btn btn--gold btn--lg cta" :disabled="ddzzDisabled" @click="quickStart">
                  <WzIcon name="zap" :size="18" /> {{ busy ? '正在入座…' : '立即匹配' }}
                </button>
                <div class="practice-entry">
                  <button type="button" class="btn btn--ghost btn--lg" :disabled="ddzzDisabled" aria-describedby="practice-note" @click="practice">
                    <WzIcon name="bot" :size="18" /> 人机练习
                  </button>
                  <label class="practice-level">
                    <select v-model="practiceLevel" :disabled="ddzzDisabled" aria-label="练习难度"
                            title="练习难度" @keydown.stop @pointerdown.stop>
                      <option value="EASY">简单</option>
                      <option value="NORMAL">普通</option>
                      <option value="HARD">困难</option>
                    </select>
                    <WzIcon name="chevron-down" :size="14" />
                  </label>
                </div>
              </div>
              <small id="practice-note">练习只计积分，钱包不变动</small>
            </div>
          </article>

          <!-- Slide 2: 双色球 -->
          <article class="slide slide--lottery" :class="{ 'is-active': heroIdx === 1 }" :aria-hidden="heroIdx !== 1">
            <div class="slide__bg"><div class="scene cv-lottery"></div></div>
            <div class="slide__body">
              <span class="pill">定期开奖 · 6 红 1 蓝</span>
              <h1>幸运双色球</h1>
              <p>本期投注 <span class="coin coin--sm"></span> <strong>{{ lotteryBet }}</strong></p>
              <p>本期距封盘 <strong class="mono cd-chip">{{ lotteryCd }}</strong></p>
              <div class="slide__cta">
                <button type="button" class="btn btn--gold btn--lg" @click="playGame('lottery')">去选号</button>
                <button type="button" class="btn btn--ghost btn--lg" @click="playGame('lottery')">开奖记录</button>
              </div>
            </div>
          </article>

          <!-- Slide 3: 德州扑克 -->
          <article class="slide slide--holdem" :class="{ 'is-active': heroIdx === 2 }" :aria-hidden="heroIdx !== 2">
            <div class="slide__bg"><div class="scene cv-holdem"></div></div>
            <div class="slide__body">
              <span class="pill">双人对决</span>
              <h1>德州扑克</h1>
              <p>翻牌、转牌、河牌，七张牌中挑出最强五张。</p>
              <div class="slide__meta">
                <span v-if="online('holdem')"><i class="dot dot--live"></i><b class="mono">{{ online('holdem') }}</b> 人近期在线</span>
                <span>盲注 <b>{{ games.find(g => g.code === 'holdem')?.minBet ?? '—' }}</b> 起</span>
              </div>
              <div class="slide__cta">
                <button type="button" class="btn btn--gold btn--lg" @click="playGame('holdem')">立即入座</button>
                <button type="button" class="btn btn--ghost btn--lg" @click="router.push('/rules')">牌型说明</button>
              </div>
            </div>
          </article>

          <!-- Slide 4: 幸运轮盘 -->
          <article class="slide slide--roulette" :class="{ 'is-active': heroIdx === 3 }" :aria-hidden="heroIdx !== 3">
            <div class="slide__bg"><div class="scene cv-roulette"></div></div>
            <div class="slide__body">
              <span class="pill">欧式轮盘 · 37 格</span>
              <h1>幸运轮盘</h1>
              <p>
                多人同屏，定时开奖。<span v-if="rouletteLeft">{{ rouletteBetting ? '下注剩余' : '开奖中，下一局' }}</span>
                <strong class="mono cd-chip">{{ rouletteLeft ? rouletteLeft + 's' : '—' }}</strong>
              </p>
              <div class="slide__meta">
                <span v-if="online('roulette')"><i class="dot dot--live"></i><b class="mono">{{ online('roulette') }}</b> 人近期在线</span>
                <span>红 / 黑 / 单 / 双</span>
              </div>
              <div class="slide__cta">
                <button type="button" class="btn btn--gold btn--lg" @click="playGame('roulette')">进入下注</button>
                <button type="button" class="btn btn--ghost btn--lg" @click="playGame('roulette')">历史走势</button>
              </div>
            </div>
          </article>
        </div>

        <button type="button" class="hero__nav hero__nav--prev" aria-label="上一张" @click="goHero(heroIdx - 1)">
          <svg viewBox="0 0 24 24"><path d="M15 5l-7 7 7 7" /></svg>
        </button>
        <button type="button" class="hero__nav hero__nav--next" aria-label="下一张" @click="goHero(heroIdx + 1)">
          <svg viewBox="0 0 24 24"><path d="M9 5l7 7-7 7" /></svg>
        </button>

        <div ref="heroTabs" class="hero__tabs" @pointerdown.stop role="tablist" aria-label="精选游戏">
          <button
            v-for="(t, i) in HERO_TABS"
            :key="t.key"
            type="button"
            class="htab"
            :class="{ 'is-active': heroIdx === i }"
            role="tab"
            :aria-label="t.tab"
            :aria-selected="heroIdx === i"
            @click="goHero(i)"
          >
            <i class="htab__bar">
              <b :key="heroIdx === i ? heroProgressKey : -1" @animationend="onHeroTabAnimEnd($event, i)"></b>
            </i>
            <span class="htab__ico"><WzIcon :name="t.icon" :size="21" /></span>
            <span class="htab__txt">
              <strong>{{ t.tab }}</strong>
            </span>
          </button>
        </div>
      </section>

      <!-- 个人名片 / 游客欢迎卡 -->
      <section class="panel profile" :class="{ 'profile--guest': !loggedIn }">
        <template v-if="loggedIn && authState.user">
          <div class="profile__head">
            <div class="profile__ava" aria-hidden="true"></div>
            <div>
              <strong>{{ authState.user.nickname }}</strong>
              <small>UID {{ authState.user.userId }} · 余额等级 {{ vipLevel }}</small>
            </div>
          </div>
          <div class="profile__coin">
            <span>我的蛙币</span>
            <b><span class="coin"></span><span>{{ fmt(authState.user.coin ?? 0) }}</span></b>
          </div>
          <button
            type="button"
            class="btn btn--gold btn--block"
            :disabled="checkedInToday || claiming"
            @click="handleCheckin"
          >
            <template v-if="checkedInToday">今日已签到 ✓</template>
            <template v-else>{{ claiming ? '领取中…' : reward ? '每日签到 +' + reward : '每日签到' }} <span class="coin coin--sm"></span></template>
          </button>
        </template>

        <template v-else>
          <div class="profile__head">
            <div class="profile__ava" aria-hidden="true"></div>
            <div>
              <strong>拾光牌桌 · 游客</strong>
              <small>登录同步蛙币与全站战绩</small>
            </div>
          </div>
          <div class="profile__guest-cta">
            <router-link class="btn btn--gold btn--block" to="/register">注册领币</router-link>
            <router-link class="btn btn--ghost btn--block" to="/login">登录</router-link>
          </div>
        </template>
      </section>

      <section class="panel quick" aria-label="斗地主好友房">
        <div class="panel__head">
          <h3><WzIcon name="users" :size="20" /> 斗地主好友房</h3>
          <router-link class="panel-link" to="/rules"><WzIcon name="shield" :size="14" /> 发牌规则</router-link>
        </div>
        <button type="button" class="btn quick__create" :disabled="ddzzDisabled" @click="createFriendRoom">
          <WzIcon name="plus" :size="18" /> 创建好友房
          <small>{{ ddzzMode === 'NO_SHUFFLE' ? '不洗牌模式' : '经典模式' }}</small>
        </button>
        <div class="room-label" id="codeLabel">输入 6 位房号</div>
        <form class="quick__room" aria-labelledby="codeLabel" autocomplete="off" @submit.prevent="submitRoomCode">
          <div class="roomcode" :class="{ 'is-error': codeError }">
            <input
              v-for="idx in 6"
              :key="idx"
              :ref="(el) => setCodeInputRef(el, idx - 1)"
              :value="codeDigits[idx - 1]"
              inputmode="numeric"
              placeholder="·"
              @focus="($event.target as HTMLInputElement).select()"
              maxlength="1"
              :aria-label="`房号第 ${idx} 位`"
              @input="onCodeInput(idx - 1, $event)"
              @keydown="onCodeKeydown(idx - 1, $event)"
              @paste="onCodePaste"
            />
          </div>
          <button class="btn btn--gold" type="submit" :disabled="ddzzDisabled">进房 <WzIcon name="arrow-right" :size="16" /></button>
        </form>
      </section>

      <div class="main-col">
        <!-- 游戏大厅 -->
        <section class="section" id="lobby">
          <div class="section__head">
            <h2>游戏大厅 <small>{{ filteredGames.length }} 款</small></h2>
            <label class="mobile-search">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <circle cx="11" cy="11" r="7" />
                <path d="m20 20-3.5-3.5" />
              </svg>
              <input id="lobbyMobileSearch" v-model="lobbySearch" type="search" aria-label="搜索游戏 / 编码" placeholder="搜索游戏 / 编码" autocomplete="off" />
            </label>
            <div class="tabs" role="tablist" aria-label="游戏分类">
              <button
                v-for="c in categories"
                :key="c.key"
                type="button"
                role="tab"
                :aria-selected="curCat === c.key"
                :class="{ 'is-active': curCat === c.key }"
                @click="curCat = c.key"
              >
                {{ c.label }}<i>{{ c.count }}</i>
              </button>
            </div>
          </div>

          <div v-if="catalogLoading" class="games" role="status" aria-label="加载中…">
            <div v-for="n in 4" :key="n" class="game-skeleton"></div>
          </div>
          <div v-else-if="!catalogError && filteredGames.length" class="games">
            <article
              v-for="(g, i) in filteredGames"
              :key="g.code"
              class="game"
              :class="{ 'game--featured': g.featured, 'is-off': g.status !== 'ON' }"
              :style="{ animationDelay: `${i * 40}ms` }"
              @click="playGame(g.code)"
            >
              <div class="game__cover" :class="`cv-${g.code}`">
                <div v-if="g.hasArt" class="scene game__img"></div>
                <WzIcon v-else class="game__glyph" :name="g.icon" :size="48" />
                <span class="game__shine"></span>
                <div class="game__badges">
                  <span v-if="g.status === 'OFF'" class="game__badge">维护中</span>
                  <span v-else-if="g.status === 'SOON'" class="game__badge">即将上线</span>
                  <span v-else-if="g.badge === 'hot'" class="game__badge game__badge--hot">热门</span>
                  <span v-else-if="g.badge === 'new'" class="game__badge game__badge--new">新游</span>
                </div>
                <span class="game__playicon" aria-hidden="true">
                  <svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z" /></svg>
                </span>
                <span v-if="online(g.code)" class="game__online" title="过去 90 秒访问游戏的登录人数"><b class="mono">{{ online(g.code) }}</b> 人近期在线</span>
              </div>

              <div class="game__body">
                <div class="game__title">
                  <h3>{{ g.name }}</h3>
                </div>
                <div v-if="g.code === 'ddzz'" class="game__modes" role="group" aria-label="斗地主玩法模式">
                  <button
                    type="button"
                    class="game__mode-pill"
                    :class="{ 'is-active': ddzzMode === 'CLASSIC' }"
                    :aria-pressed="ddzzMode === 'CLASSIC'"
                    @click.stop="ddzzMode = 'CLASSIC'"
                    @keydown.enter.stop
                  >
                    经典模式
                  </button>
                  <button
                    type="button"
                    class="game__mode-pill"
                    :class="{ 'is-active': ddzzMode === 'NO_SHUFFLE' }"
                    :aria-pressed="ddzzMode === 'NO_SHUFFLE'"
                    @click.stop="ddzzMode = 'NO_SHUFFLE'"
                    @keydown.enter.stop
                  >
                    不洗牌模式
                  </button>
                </div>
                <p v-else class="game__desc">{{ g.desc }}</p>
                <div class="game__foot">
                  <span class="game__limit">限额 <b>{{ fmt(g.minBet) }}</b> – <b>{{ fmt(g.maxBet) }}</b></span>
                  <button
                    type="button"
                    class="btn btn--gold btn--sm"
                    :aria-label="g.name + ' · ' + (g.status === 'ON' ? '开始' : g.status === 'OFF' ? '维护' : '敬请期待')"
                    :disabled="g.status !== 'ON' || (g.code === 'ddzz' && busy)"
                    @click.stop="playGame(g.code)"
                  >
                    {{ g.status === 'OFF' ? '维护' : g.status === 'SOON' ? '敬请期待' : '开始' }}
                  </button>
                </div>
              </div>
            </article>
          </div>
          <p v-else-if="catalogError" class="empty">游戏目录暂时不可用，<button @click="refreshCatalog">重试</button></p>
          <p v-else class="empty" role="status">
            <img src="../assets/lobby/mascot-search.webp" width="88" height="88" alt="" />
            没有找到匹配的游戏
            <button v-if="lobbySearch || curCat !== 'ALL'" type="button" @click="resetFilters">清除筛选</button>
          </p>
        </section>

        <!-- 实时开奖 -->
        <section class="section" id="live">
          <div class="section__head">
            <h2>实时开奖 <small>LIVE</small></h2>
          </div>

          <div class="live">
            <!-- 幸运轮盘 -->
            <article class="live__card live--roulette">
              <header>
                <h3><WzIcon name="roulette" :size="18" /> 幸运轮盘</h3>
                <span class="tag tag--live">百人同屏</span>
              </header>
              <div
                class="ring"
                :class="{
                  'is-urgent': rouletteBetting && rouletteLeft <= 10,
                  'is-drawing': !rouletteBetting
                }"
              >
                <svg viewBox="0 0 120 120" aria-hidden="true">
                  <circle class="ring__bg" cx="60" cy="60" r="52" />
                  <circle
                    class="ring__fg"
                    cx="60"
                    cy="60"
                    r="52"
                    :style="{ strokeDashoffset: rouletteDashOffset }"
                  />
                </svg>
                <div class="ring__txt">
                  <b class="mono">{{ rouletteLeft || '—' }}</b>
                  <small>{{ !rouletteLeft ? '等待更新' : rouletteBetting ? '下注中' : '开奖中' }}</small>
                </div>
              </div>
              <div class="history" aria-label="近期开奖号码">
                <i v-for="(n, idx) in rouletteHistory" :key="`${idx}-${n}`" :class="rouletteColorOf(n)">{{ n }}</i>
              </div>
              <button type="button" class="btn btn--gold btn--block" @click="playGame('roulette')">进入下注</button>
            </article>

            <!-- 幸运双色球 -->
            <article class="live__card live--lottery">
              <header>
                <h3><WzIcon name="lottery" :size="18" /> 幸运双色球</h3>
                <span class="tag">第 <b class="mono">{{ lotteryIssue }}</b> 期</span>
              </header>
              <div class="pool">
                <small>本期已投注（蛙币）</small>
                <strong class="mono"><span class="coin coin--md"></span><span>{{ lotteryBet }}</span></strong>
              </div>
              <div class="cd">
                <span>距封盘</span>
                <b class="mono">{{ lotteryCd }}</b>
              </div>
              <div class="last">
                <small>上期开奖</small>
                <div class="balls balls--sm">
                  <i v-for="n in lotteryLastReds" :key="`r-${n}`" class="ball ball--r">{{ pad(n) }}</i>
                  <i v-if="lotteryLastBlue != null" class="ball ball--b">{{ pad(lotteryLastBlue) }}</i>
                  <small v-else>暂无开奖记录</small>
                </div>
              </div>
              <button type="button" class="btn btn--gold btn--block" @click="playGame('lottery')">立即投注</button>
            </article>

            <!-- 百家乐珠盘路 -->
            <article class="live__card live--baccarat">
              <header>
                <h3><WzIcon name="baccarat" :size="18" /> 百家乐 · 我的珠盘路</h3>
                <span class="tag">8 副牌</span>
              </header>
              <small v-if="!loggedIn || !beadCells.length">{{ loggedIn ? '暂无个人记录' : '登录后查看个人记录' }}</small>
              <div v-else class="bead" aria-label="珠盘路">
                <i v-for="(cell, idx) in beadCells" :key="idx" :class="cell">
                  {{ cell === 'B' ? '庄' : cell === 'P' ? '闲' : cell === 'T' ? '和' : '' }}
                </i>
              </div>
              <div v-if="loggedIn && beadCells.length" class="bead__stat">
                <span class="B">庄<b>{{ beadStats.B }}</b></span>
                <span class="P">闲<b>{{ beadStats.P }}</b></span>
                <span class="T">和<b>{{ beadStats.T }}</b></span>
                <span>局数<b>{{ beadStats.total }}</b></span>
              </div>
              <button type="button" class="btn btn--gold btn--block" @click="playGame('baccarat')">进入牌桌</button>
            </article>
          </div>
        </section>
      </div>

      <!-- ========== 侧栏 ========== -->
      <aside class="side-col">
        <!-- 排行榜 -->
        <section class="panel" id="rank">
          <div class="panel__head">
            <h3 title="今日和本周按游戏净收益排序，总榜按钱包余额排序"><WzIcon name="trophy" :size="18" /> {{ rankTab === 'total' ? '余额榜' : '收益榜' }}</h3>
            <div class="seg">
              <button type="button" :class="{ 'is-active': rankTab === 'day' }" @click="loadLeaderboard('day')">今日</button>
              <button type="button" :class="{ 'is-active': rankTab === 'week' }" @click="loadLeaderboard('week')">本周</button>
              <button type="button" :class="{ 'is-active': rankTab === 'total' }" @click="loadLeaderboard('total')">总榜</button>
            </div>
          </div>
          <ol v-if="rankRows.length" class="rank">
            <li v-for="(r, i) in rankRows" :key="`${rankTab}-${r.userId}-${i}`">
              <span class="rank__no">{{ r.rank || i + 1 }}</span>
              <span
                class="rank__ava"
                :style="{ background: `${AVA_BG[i % AVA_BG.length]}22`, color: AVA_BG[i % AVA_BG.length] }"
              >
                {{ (r.nickname || '玩').slice(0, 1) }}
              </span>
              <span class="rank__name">
                {{ r.nickname }}
                <em v-if="loggedIn && r.userId === authState.user?.userId" class="rank__me">我</em>
              </span>
              <span class="rank__score">{{ fmt(r.coin) }}</span>
            </li>
          </ol>
          <p v-else class="side-empty">{{ rankLoading ? '加载榜单中…' : rankError ? '榜单暂时不可用，请稍后重试' : '暂无上榜记录，来开第一局吧！' }}</p>
        </section>

        <!-- 最近战绩 -->
        <section class="panel" id="records">
          <div class="panel__head">
            <h3><WzIcon name="history" :size="18" /> 最近战绩</h3>
            <router-link :to="loggedIn ? '/history' : '/login?redirect=/history'" class="panel-link">全部 ›</router-link>
          </div>
          <template v-if="loggedIn">
            <div class="profile__vip" title="仅按当前余额计算展示等级">
              <div class="bar"><i :style="{ width: `${vipProgress.pct}%` }"></i></div>
              <small>
                {{
                  vipProgress.remain > 0
                    ? `距等级 ${vipProgress.next} 还需 ${fmt(vipProgress.remain)} 蛙币`
                    : '已达最高余额等级'
                }}
              </small>
            </div>
            <div class="profile__stats">
              <div><b>{{ settledHands.length }}</b><small>近局数</small></div>
              <div><b>{{ winRateText }}</b><small>胜率</small></div>
              <div><b>{{ myRank > 0 ? `#${myRank}` : maxStreak }}</b><small>{{ myRank > 0 ? '总榜排名' : '最高连胜' }}</small></div>
            </div>
          </template>
          <ul v-if="loggedIn && recentHands.length" class="records">
            <li v-for="h in recentHands" :key="h.handId">
              <span class="records__ico" style="background: #1f5a40"><WzIcon name="cards" :size="18" /></span>
              <span class="records__main">
                <strong><span v-if="h.practice" class="practice-tag">练习</span>{{ h.gameMode === 'NO_SHUFFLE' ? '不洗牌斗地主' : '经典斗地主' }}</strong>
                <small>{{ h.role === 'LANDLORD' ? '地主' : '农民' }} · ×{{ h.multiplier }} · {{ formatShortTime(h.endedAt) }}</small>
              </span>
              <span class="records__amt" :class="(h.finalScore ?? 0) >= 0 ? 'win' : 'lose'">
                {{ (h.finalScore ?? 0) > 0 ? '+' : '' }}{{ fmt(h.finalScore ?? 0) }}
                <small>{{ h.practice ? '分（不计蛙币）' : '蛙币' }}</small>
              </span>
            </li>
          </ul>
          <p v-else-if="loggedIn" class="side-empty">还没有对局记录，快去开一局吧！</p>
          <p v-else class="side-empty">
            <router-link to="/login" class="side-login-link">登录账号</router-link> 后查看你的最近对局与流水。
          </p>
        </section>

        <!-- 公告 -->
        <section class="panel notice">
          <div class="panel__head"><h3><WzIcon name="bell" :size="18" /> 公告</h3></div>
          <ul>
            <li><span class="tag tag--new">新</span>欢乐麻将上线人机补位，等人不再久</li>
            <li><span class="tag">签到</span>每日按北京时间更新签到状态</li>
            <li><span class="tag">说明</span>近期在线按过去 90 秒内访问游戏的登录账号去重</li>
          </ul>
        </section>
      </aside>
    </div>

    <!-- ========== 页脚 ========== -->
    <footer class="footer">
      <div class="footer__inner">
        <div class="footer__badges">
          <span><WzIcon name="lock" :size="14" /> 发牌种子承诺 · 可验证公平</span>
          <span><WzIcon name="coin" :size="14" /> 统一钱包 · 业务幂等结算</span>
          <span><WzIcon name="shield" :size="14" /> 账号安全 · 全链路鉴权</span>
          <span class="footer__health">
            <i class="health-dot" :class="{ ok: healthOk }" aria-hidden="true"></i>
            {{ healthLabel }}
          </span>
        </div>
        <p class="footer__warn">
          抵制不良游戏，拒绝盗版游戏。注意自我保护，谨防受骗上当。适度游戏益脑，沉迷游戏伤身。合理安排时间，享受健康生活。<br />
          蛙币为平台内虚拟道具，仅限娱乐使用，未满 18 周岁请勿参与。
        </p>
        <p class="footer__copy">
          © 2026 拾光牌桌 wz ·
          <router-link to="/rules">公平验证协议</router-link> ·
          <router-link to="/rules">发牌规则</router-link> ·
          <router-link :to="loggedIn ? '/history' : '/login'">战绩查询</router-link> ·
          <router-link :to="loggedIn ? '/recharge' : '/login'">蛙币钱包</router-link>
        </p>
      </div>
    </footer>

    <!-- Toast -->
    <div class="toast" :class="{ 'is-show': toastVisible }" role="status" aria-live="polite">{{ toastMsg }}</div>
  </div>
</template>

<style scoped src="./lobby.css"></style>
