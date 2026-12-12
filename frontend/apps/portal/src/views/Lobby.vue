<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { WzBadge, WzGameArt, WzIcon, type IconName } from '@wz/ui'
import { authState, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ApiError, http } from '../lib/http'
import { openTableWithHandoff } from '../lib/navigation'

interface HealthBody {
  status: string
  dependencies: Record<string, string>
}

interface RankRow {
  rank: number
  userId: number
  nickname: string
  coin: number
}

interface WaitingTable {
  tableId: number
  roomCode: string
  baseScore: number
  status: string
  matchable: boolean
  seated: number
  humans: number
  waitingSince: number
}

interface JoinResponse {
  tableId: number
  roomCode: string
  seat: number
}

interface GameCatalogItem {
  gameCode: string
  name: string
  category: string
  routePath: string
  description: string
  enabled: boolean
  comingSoon: boolean
  minBet: number
  maxBet: number
  maxPayout: number
}

interface HandRow {
  handId: number
  tableId: number
  baseScore: number
  multiplier: number
  seat: number
  landlordSeat: number
  won: boolean
  finalScore: number | null
  role: 'LANDLORD' | 'FARMER'
  endedAt: string | null
}

type StartMode = 'quick' | 'easy' | 'normal' | 'hard' | 'code' | 'friend'

const startModes: { key: StartMode; label: string; icon: IconName; hint: string }[] = [
  { key: 'quick', label: '快速匹配', icon: 'spade', hint: '按底分自动匹配等待中的牌桌，没有就为你新建一张。' },
  { key: 'easy', label: '简单人机', icon: 'bot', hint: '机器人保守叫分、偶尔漏压，适合熟悉规则。' },
  { key: 'normal', label: '普通人机', icon: 'bot', hint: '机器人按最小代价压牌，并会配合队友。' },
  { key: 'hard', label: '困难人机', icon: 'bot', hint: '机器人记牌、保留顺子，优先出剩余手数最少的牌。' },
  { key: 'code', label: '房号入座', icon: 'users', hint: '输入 6 位房号加入好友牌桌。' },
  { key: 'friend', label: '创建好友房', icon: 'users', hint: '按当前底分新建一张不参与匹配的牌桌并立即入座。' }
]
const practiceLevel: Partial<Record<StartMode, 'EASY' | 'NORMAL' | 'HARD'>> = {
  easy: 'EASY',
  normal: 'NORMAL',
  hard: 'HARD'
}

const router = useRouter()
const health = ref<HealthBody | null>(null)
const healthFailed = ref(false)
const ranks = ref<RankRow[]>([])
const myRank = ref<number>(-1)
const joinError = ref('')
const busy = ref(false)
const roomCodeInput = ref('')
const baseScore = ref(1)
const waitingTables = ref<WaitingTable[]>([])
const catalogGames = ref<GameCatalogItem[]>([])
const recentHands = ref<HandRow[]>([])
const startMode = ref<StartMode>('quick')
let tableTimer: number | undefined
let unmounted = false

const activeMode = computed(() => startModes.find((mode) => mode.key === startMode.value) ?? startModes[0])
const loggedIn = computed(() => isLoggedIn() && !!authState.user)
const healthState = computed<'checking' | 'up' | 'degraded' | 'down'>(() => {
  if (healthFailed.value) return 'down'
  if (!health.value) return 'checking'
  return health.value.status === 'UP' ? 'up' : 'degraded'
})
const healthLabel = computed(() => {
  if (healthState.value === 'up') return '全服运行正常'
  if (healthState.value === 'degraded') return '部分服务波动'
  if (healthState.value === 'down') return '服务暂时不可用'
  return '连接检查中'
})
const healthSummary = computed(() => {
  if (!health.value) return healthLabel.value
  const deps = Object.entries(health.value.dependencies ?? {})
    .map(([k, v]) => `${k}:${v}`)
    .join(' · ')
  return deps ? `服务 ${health.value.status} (${deps})` : `服务 ${health.value.status}`
})

const settledHands = computed(() => recentHands.value.filter((hand) => hand.finalScore !== null))
const winRate = computed(() => {
  if (!settledHands.value.length) return -1
  return Math.round((settledHands.value.filter((hand) => hand.won).length / settledHands.value.length) * 100)
})
const netScore = computed(() => settledHands.value.reduce((sum, hand) => sum + (hand.finalScore ?? 0), 0))
const openGames = computed(() => catalogGames.value.filter((game) => game.enabled && !game.comingSoon))
const soonGames = computed(() => catalogGames.value.filter((game) => game.comingSoon || !game.enabled))

function medal(rank: number) {
  return rank === 1 ? 'gold' : rank === 2 ? 'silver' : rank === 3 ? 'bronze' : ''
}

function shortTime(value: string | null) {
  return value ? value.slice(5, 16) : '刚刚'
}

async function enter(joinCall: () => Promise<JoinResponse>) {
  if (!loggedIn.value) {
    router.push({ path: '/login', query: { redirect: '/' } })
    return
  }
  joinError.value = ''
  busy.value = true
  try {
    const joined = await joinCall()
    await openTableWithHandoff(joined.tableId)
  } catch (e) {
    joinError.value = e instanceof ApiError ? e.message : '进入牌桌失败，请稍后重试'
  } finally {
    busy.value = false
  }
}

function quickStart() {
  return enter(() => http<JoinResponse>('/api/tables/quick-join', { body: { baseScore: baseScore.value } }))
}

function joinByCode() {
  const code = roomCodeInput.value.trim()
  if (!/^\d{6}$/.test(code)) {
    joinError.value = '请输入 6 位数字房号'
    return
  }
  return enter(() => http<JoinResponse>('/api/tables/join-by-code', { body: { roomCode: code } }))
}

function createFriendRoom() {
  return enter(() => http<JoinResponse>('/api/tables/friend-room', { body: { baseScore: baseScore.value } }))
}

function practice(level: 'EASY' | 'NORMAL' | 'HARD') {
  return enter(() => http<JoinResponse>('/api/tables/practice', { body: { baseScore: baseScore.value, level } }))
}

function start() {
  const level = practiceLevel[startMode.value]
  if (level) return practice(level)
  if (startMode.value === 'code') return joinByCode()
  if (startMode.value === 'friend') return createFriendRoom()
  return quickStart()
}

function joinTable(row: WaitingTable) {
  roomCodeInput.value = row.roomCode
  startMode.value = 'code'
  return joinByCode()
}

async function loadRanks() {
  try {
    ranks.value = await http<RankRow[]>('/api/leaderboard?gameCode=global&limit=8&period=total')
  } catch {
    ranks.value = []
  }
  if (!loggedIn.value) {
    myRank.value = -1
    return
  }
  try {
    const me = await http<{ rank: number }>('/api/leaderboard/me?gameCode=global')
    myRank.value = me.rank
  } catch {
    myRank.value = -1
  }
}

async function loadWaitingTables() {
  if (!loggedIn.value) {
    waitingTables.value = []
    return
  }
  try {
    const rows = await http<WaitingTable[]>('/api/tables')
    waitingTables.value = rows
      .filter((row) => row.status === 'WAITING' && row.matchable && row.humans < 3)
      .sort((a, b) => b.humans - a.humans || a.waitingSince - b.waitingSince)
  } catch {
    waitingTables.value = []
  }
}

async function loadRecentHands() {
  if (!loggedIn.value) {
    recentHands.value = []
    return
  }
  try {
    recentHands.value = await http<HandRow[]>('/api/hands/recent?limit=5')
  } catch {
    recentHands.value = []
  }
}

function startTablePolling() {
  stopTablePolling()
  tableTimer = window.setInterval(() => {
    if (document.visibilityState !== 'visible') return
    void loadWaitingTables()
  }, 5000)
}

function stopTablePolling() {
  if (tableTimer) {
    window.clearInterval(tableTimer)
    tableTimer = undefined
  }
}

function onVisibilityChange() {
  if (!loggedIn.value) return
  if (document.visibilityState === 'visible') {
    void loadWaitingTables()
    if (!tableTimer) startTablePolling()
  } else {
    stopTablePolling()
  }
}

onMounted(async () => {
  const [healthResult, gamesResult] = await Promise.allSettled([
    http<HealthBody>('/api/health'),
    http<GameCatalogItem[]>('/api/games')
  ])
  if (healthResult.status === 'fulfilled') {
    health.value = healthResult.value
    healthFailed.value = false
  } else {
    health.value = null
    healthFailed.value = true
  }
  catalogGames.value =
    gamesResult.status === 'fulfilled' ? gamesResult.value.filter((item) => item.gameCode !== 'ddzz') : []
  await loadRanks()

  if (loggedIn.value) {
    try {
      const profile = await http<{ coin: number }>('/api/auth/me')
      updateCoinBalance(profile.coin)
    } catch {
      // 余额刷新失败时保留本地缓存值
    }
    if (unmounted) return
    await Promise.all([loadWaitingTables(), loadRecentHands()])
    if (unmounted) return
    startTablePolling()
  }
  document.addEventListener('visibilitychange', onVisibilityChange)
})

onUnmounted(() => {
  unmounted = true
  stopTablePolling()
  document.removeEventListener('visibilitychange', onVisibilityChange)
})
</script>

<template>
  <div class="lobby-page">
    <!-- 1. 主舞台：开局优先 -->
    <section class="hero-stage" aria-labelledby="table-entry-title">
      <div class="hero-card">
        <div class="hero-copy">
          <div class="hero-eyebrow">
            <WzBadge tone="win" dot>三人斗地主 · 实时开桌</WzBadge>
            <span class="hero-tag">发牌可验算 · 断线秒续</span>
          </div>

          <h1 id="table-entry-title">经典斗地主</h1>
          <p class="hero-sub">选好底分和开局方式，一键入座。每一副牌都支持客户端本地 SHA-256 核验。</p>

          <template v-if="loggedIn">
            <div class="start-modes" role="group" aria-label="选择开局方式">
              <button
                v-for="mode in startModes"
                :key="mode.key"
                type="button"
                class="mode-chip"
                :class="{ active: startMode === mode.key }"
                :aria-pressed="startMode === mode.key"
                :disabled="busy"
                @click="startMode = mode.key"
              >
                <WzIcon :name="mode.icon" :size="13" />
                <span>{{ mode.label }}</span>
              </button>
            </div>

            <div class="hero-controls">
              <div class="stake-pills" role="group" aria-label="选择底分">
                <span class="stake-caption">底分</span>
                <button
                  v-for="score in [1, 2, 5, 10]"
                  :key="score"
                  class="stake-pill tabular"
                  :class="{ active: baseScore === score }"
                  type="button"
                  :aria-pressed="baseScore === score"
                  :disabled="busy"
                  @click="baseScore = score"
                >
                  {{ score }}
                </button>
              </div>

              <input
                v-if="startMode === 'code'"
                id="room-code"
                v-model="roomCodeInput"
                class="room-input tabular"
                maxlength="6"
                inputmode="numeric"
                pattern="[0-9]*"
                placeholder="6 位房号"
                aria-label="6 位房间号"
                @keyup.enter="start"
              />

              <button class="cta" type="button" :disabled="busy" :aria-busy="busy" @click="start">
                <WzIcon :name="busy ? 'refresh' : 'spade'" :size="17" :class="{ spin: busy }" />
                <span class="cta-main">{{ busy ? '正在入座…' : '立即开始' }}</span>
                <span class="cta-meta tabular">底分 {{ baseScore }}</span>
                <WzIcon name="arrow-right" :size="16" class="cta-arrow" />
              </button>
            </div>

            <p class="mode-hint">{{ activeMode.hint }}</p>
          </template>

          <template v-else>
            <div class="hero-guest">
              <router-link to="/register" class="cta guest-cta">
                <WzIcon name="spade" :size="17" />
                <span class="cta-main">注册领币开桌</span>
                <WzIcon name="arrow-right" :size="16" class="cta-arrow" />
              </router-link>
              <router-link to="/login" class="guest-login">已有账号，直接登录</router-link>
            </div>
            <p class="mode-hint">登录后可选择快速匹配、人机练习、房号入座或创建好友房。</p>
          </template>
        </div>

        <div class="hero-art" aria-hidden="true">
          <div class="art-ring"></div>
          <div class="fan-card c1"><span>♠</span></div>
          <div class="fan-card c2"><b>A</b><span>♥</span><small>A</small></div>
          <div class="fan-card c3"><b>2</b><span>♣</span><small>2</small></div>
        </div>
      </div>

      <p v-if="joinError" class="form-alert join-alert" role="alert">{{ joinError }}</p>
    </section>

    <!-- 2. 我的近况：让回访用户一眼看到价值 -->
    <section v-if="loggedIn" class="stat-strip" aria-label="我的近况">
      <div class="stat-item">
        <span class="stat-label">蛙币余额</span>
        <strong class="stat-value tabular">{{ authState.user?.coin ?? 0 }}</strong>
      </div>
      <div class="stat-item">
        <span class="stat-label">蛙币榜排名</span>
        <strong class="stat-value tabular">{{ myRank > 0 ? `#${myRank}` : '未上榜' }}</strong>
      </div>
      <div class="stat-item">
        <span class="stat-label">近 5 局胜率</span>
        <strong class="stat-value tabular">{{ winRate < 0 ? '暂无' : `${winRate}%` }}</strong>
      </div>
      <div class="stat-item">
        <span class="stat-label">近 5 局净分</span>
        <strong class="stat-value tabular" :class="{ plus: netScore > 0, minus: netScore < 0 }">
          {{ netScore > 0 ? '+' : '' }}{{ netScore }}
        </strong>
      </div>
      <div class="stat-actions">
        <router-link to="/recharge" class="stat-link primary">
          <WzIcon name="wallet" :size="14" />
          <span>充值</span>
        </router-link>
        <router-link to="/history" class="stat-link">
          <WzIcon name="history" :size="14" />
          <span>战绩</span>
        </router-link>
      </div>
    </section>

    <section v-else class="guest-strip" aria-label="注册引导">
      <div class="guest-copy">
        <strong>新用户注册即送初始蛙币</strong>
        <span>8 款玩法共用同一账户与余额，先玩人机也不消耗蛙币。</span>
      </div>
      <div class="guest-actions">
        <router-link to="/register" class="stat-link primary">注册领币</router-link>
        <router-link to="/login" class="stat-link">已有账号登录</router-link>
      </div>
    </section>

    <!-- 3. 等待中的牌桌 -->
    <section v-if="loggedIn" class="resume-strip" aria-label="等待中的牌桌">
      <header class="strip-head">
        <h2>等待中的牌桌</h2>
        <span class="strip-count tabular">{{ waitingTables.length }}</span>
      </header>
      <ul v-if="waitingTables.length" class="strip-list">
        <li v-for="row in waitingTables.slice(0, 4)" :key="row.tableId">
          <span class="w-code tabular">{{ row.roomCode }}</span>
          <span class="row-name tabular">{{ row.humans }}/3 人 · 底分 {{ row.baseScore }}</span>
          <button
            type="button"
            class="w-join"
            :disabled="busy"
            :aria-label="`加入房间 ${row.roomCode}`"
            @click="joinTable(row)"
          >
            加入
          </button>
        </li>
      </ul>
      <p v-else class="strip-empty">暂无等待中牌桌，上方「快速匹配」会自动为你开桌。</p>
    </section>

    <!-- 4. 娱乐场馆 -->
    <section v-if="catalogGames.length" class="gallery-section" aria-label="娱乐场馆">
      <header class="section-head">
        <div>
          <h2>娱乐场馆</h2>
          <p>全站共用统一蛙币钱包，点击即可入场</p>
        </div>
        <router-link v-if="loggedIn" class="head-action" to="/history">
          <WzIcon name="history" :size="14" />
          <span>查看全部战绩</span>
        </router-link>
      </header>

      <div class="gallery-grid">
        <router-link
          v-for="game in [...openGames, ...soonGames]"
          :key="game.gameCode"
          :to="game.routePath"
          class="gallery-card"
          :class="{ soon: game.comingSoon || !game.enabled }"
        >
          <div class="card-cover">
            <WzGameArt :category="game.category" :code="game.gameCode" />
            <WzBadge
              class="cover-badge"
              :tone="game.enabled && !game.comingSoon ? 'win' : game.comingSoon ? 'gold' : 'neutral'"
              :dot="game.enabled && !game.comingSoon"
            >
              {{ game.comingSoon ? '即将上线' : game.enabled ? '开放中' : '维护中' }}
            </WzBadge>
          </div>

          <div class="card-info">
            <div class="card-title-row">
              <strong>{{ game.name }}</strong>
              <WzIcon name="arrow-right" :size="14" class="card-arrow" />
            </div>
            <p class="card-desc">{{ game.description }}</p>
            <span class="card-limit tabular">限额 {{ game.minBet }}–{{ game.maxBet }} 币</span>
          </div>
        </router-link>
      </div>
    </section>

    <!-- 5. 最近对局 + 排行榜 -->
    <section class="bottom-grid" aria-label="最近对局与排行榜">
      <div class="panel-card">
        <div class="panel-tabs">
          <span class="ptab active">
            <WzIcon name="trophy" :size="14" />
            <span>蛙币榜</span>
          </span>
          <span class="panel-note">按蛙币余额排名</span>
        </div>

        <ol v-if="ranks.length" class="clean-list">
          <li v-for="row in ranks.slice(0, 6)" :key="row.userId">
            <span class="rank-no tabular" :class="medal(row.rank)">{{ String(row.rank).padStart(2, '0') }}</span>
            <span class="row-name">{{ row.nickname }}</span>
            <span v-if="loggedIn && row.userId === authState.user?.userId" class="me-flag">我</span>
            <span class="row-val tabular">{{ row.coin }}</span>
          </li>
        </ol>
        <p v-else class="panel-empty">暂无上榜记录，来开第一局。</p>
      </div>

      <div class="panel-card">
        <div class="panel-tabs">
          <span class="ptab active">
            <WzIcon name="history" :size="14" />
            <span>最近对局</span>
          </span>
          <router-link v-if="loggedIn" class="panel-more" to="/history">全部</router-link>
        </div>

        <ul v-if="recentHands.length" class="clean-list">
          <li v-for="hand in recentHands" :key="hand.handId">
            <span class="hand-flag" :class="hand.won ? 'win' : 'loss'">{{ hand.won ? '胜' : '负' }}</span>
            <span class="row-name tabular">
              {{ hand.role === 'LANDLORD' ? '地主' : '农民' }} · ×{{ hand.multiplier }} · {{ shortTime(hand.endedAt) }}
            </span>
            <span class="row-val tabular" :class="{ minus: (hand.finalScore ?? 0) < 0 }">
              {{ (hand.finalScore ?? 0) > 0 ? '+' : '' }}{{ hand.finalScore ?? 0 }}
            </span>
          </li>
        </ul>
        <p v-else-if="loggedIn" class="panel-empty">还没有对局记录，开一局试试。</p>
        <p v-else class="panel-empty">
          <router-link to="/login" class="inline-link">登录</router-link> 后查看你的对局记录与胜率。
        </p>
      </div>
    </section>

    <!-- 6. Footer -->
    <footer class="lobby-foot">
      <span class="health-pill" :title="healthSummary">
        <i class="health-dot" :class="{ ok: healthState === 'up' }" aria-hidden="true"></i>
        <span>{{ healthLabel }}</span>
      </span>
      <div class="foot-links">
        <router-link to="/rules">公平验证协议</router-link>
      </div>
    </footer>
  </div>
</template>

<style scoped>
.lobby-page {
  display: flex;
  flex-direction: column;
  gap: 28px;
  padding-top: 28px;
  animation: wz-fade-up 220ms var(--ease-snappy);
}

/* 1. Hero Stage */
.hero-stage {
  border-radius: var(--radius-xl);
  border: 1px solid rgba(46, 229, 157, 0.16);
  background:
    radial-gradient(640px 300px at 78% 18%, rgba(245, 196, 105, 0.11), transparent 65%),
    linear-gradient(135deg, var(--felt-mid) 0%, var(--felt-deep) 100%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.07), var(--shadow-lg);
  overflow: hidden;
}

.hero-card {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 240px;
  gap: 20px;
  padding: 34px 36px 30px;
  align-items: center;
}

.hero-eyebrow {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.hero-tag {
  color: rgba(242, 246, 244, 0.65);
  font-size: 12px;
}

.hero-copy h1 {
  margin: 0;
  font-size: clamp(32px, 4.2vw, 44px);
  font-weight: 800;
  letter-spacing: -0.035em;
  line-height: 1.1;
  color: var(--text-primary);
}

.hero-sub {
  margin: 10px 0 22px;
  max-width: 480px;
  color: rgba(242, 246, 244, 0.72);
  font-size: 13.5px;
}

.start-modes {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 16px;
}

.mode-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 30px;
  padding: 0 12px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: transparent;
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition: border-color var(--dur-fast) ease, background var(--dur-fast) ease, color var(--dur-fast) ease;
}

.mode-chip:hover:not(:disabled) {
  border-color: var(--border-gold);
  color: var(--text-primary);
}

.mode-chip.active {
  border-color: var(--border-gold);
  background: rgba(245, 196, 105, 0.12);
  color: var(--accent-gold-hi);
}

.mode-chip:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.mode-hint {
  margin: 12px 0 0;
  color: var(--text-muted);
  font-size: 12px;
  line-height: 1.6;
}

.hero-controls {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
}

.stake-pills {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 6px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(255, 255, 255, 0.12);
  background: rgba(7, 10, 14, 0.35);
}

.stake-caption {
  padding: 0 8px 0 6px;
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
}

.stake-pill {
  min-width: 34px;
  height: 30px;
  padding: 0 10px;
  border-radius: var(--radius-pill);
  border: 0;
  background: transparent;
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 700;
  cursor: pointer;
  transition: background var(--dur-fast) ease, color var(--dur-fast) ease;
}

.stake-pill:hover:not(:disabled) {
  color: var(--text-primary);
}

.stake-pill.active {
  background: var(--accent-gold-hi);
  color: var(--text-ink);
}

.cta {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  height: 44px;
  padding: 0 18px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--accent-gold-hi);
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold));
  color: var(--text-ink);
  font-size: 14px;
  font-weight: 800;
  cursor: pointer;
  box-shadow: var(--shadow-gold);
  transition: transform var(--dur-fast) var(--ease-snappy), filter var(--dur-fast) ease;
}

.cta:hover:not(:disabled) {
  filter: brightness(1.06);
  transform: translateY(-1px);
}

.cta:active:not(:disabled) {
  transform: scale(0.97);
}

.cta:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.cta-meta {
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  background: rgba(26, 18, 7, 0.14);
  font-size: 11.5px;
  font-weight: 700;
}

.hero-art {
  position: relative;
  height: 158px;
  display: grid;
  place-items: center;
}

.art-ring {
  position: absolute;
  width: 190px;
  height: 110px;
  border-radius: 50%;
  border: 1px solid rgba(245, 196, 105, 0.25);
  transform: rotate(-18deg);
}

.fan-card {
  position: absolute;
  width: 66px;
  height: 94px;
  padding: 6px;
  border-radius: 9px;
  border: 1px solid rgba(25, 36, 29, 0.18);
  background: linear-gradient(165deg, #ffffff, #eceee4);
  color: #17201c;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  box-shadow: 0 14px 28px rgba(0, 0, 0, 0.42);
}

.fan-card b { font-size: 16px; line-height: 1; }
.fan-card span { position: absolute; inset: 0; display: grid; place-items: center; font-size: 24px; }
.fan-card small { align-self: flex-end; transform: rotate(180deg); font-size: 10px; }

.fan-card.c1 {
  transform: translateX(-44px) rotate(-16deg);
  background: linear-gradient(145deg, #1b3f30, #0f251d);
  border-color: rgba(245, 196, 105, 0.35);
  color: var(--accent-gold);
}
.fan-card.c2 { z-index: 2; transform: translateY(-6px) rotate(3deg); color: #c42937; }
.fan-card.c3 { transform: translateX(46px) rotate(16deg); }

.room-input {
  width: 112px;
  height: 30px;
  padding: 0 10px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-primary);
  font-size: 12px;
  text-align: center;
}

.room-input::placeholder {
  color: var(--text-muted);
}

.join-alert {
  margin: 0;
  border-radius: 0;
  border-left: 0;
  border-right: 0;
  border-bottom: 0;
}

/* 2. Stats / Guest strip */
.stat-strip,
.guest-strip {
  display: flex;
  align-items: center;
  gap: 28px;
  flex-wrap: wrap;
  padding: 14px 20px;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
}

.stat-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.stat-label {
  color: var(--text-muted);
  font-size: 11.5px;
}

.stat-value {
  font-size: 17px;
  font-weight: 800;
  letter-spacing: -0.01em;
  color: var(--text-primary);
}

.stat-value.plus { color: var(--accent-win); }
.stat-value.minus { color: var(--accent-loss); }

.stat-actions,
.guest-actions {
  display: flex;
  gap: 8px;
  margin-left: auto;
  flex-wrap: wrap;
}

.stat-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 14px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-primary);
  font-size: 12.5px;
  font-weight: 600;
  text-decoration: none;
  white-space: nowrap;
  transition: border-color var(--dur-fast) ease;
}

.stat-link:hover {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.stat-link.primary {
  border-color: var(--accent-gold);
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold));
  color: var(--text-ink);
  font-weight: 700;
}

.guest-copy {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.guest-copy strong {
  font-size: 14.5px;
}

.guest-copy span {
  color: var(--text-secondary);
  font-size: 12.5px;
}

/* 3. Waiting tables */
.resume-strip {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 16px 20px;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
}

.strip-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.strip-head h2 {
  margin: 0;
  font-size: 14px;
  font-weight: 700;
  letter-spacing: -0.01em;
}

.strip-count {
  padding: 1px 7px;
  border-radius: var(--radius-pill);
  background: rgba(245, 196, 105, 0.12);
  color: var(--accent-gold-hi);
  font-size: 11px;
  font-weight: 700;
}

.strip-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 2px 20px;
}

.strip-list li {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 4px;
  border-top: 1px solid var(--border-subtle);
  font-size: 13px;
}

.strip-empty {
  margin: 4px 0 0;
  color: var(--text-muted);
  font-size: 12.5px;
}

/* 4. Gallery Section */
.section-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.section-head h2 {
  margin: 0;
  font-size: 20px;
  font-weight: 700;
  letter-spacing: -0.02em;
}

.section-head p {
  margin: 4px 0 0;
  color: var(--text-muted);
  font-size: 12.5px;
}

.head-action {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--accent-gold);
  font-size: 12.5px;
  font-weight: 600;
  text-decoration: none;
}

.head-action:hover {
  color: var(--accent-gold-hi);
}

.gallery-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.gallery-card {
  display: flex;
  flex-direction: column;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  padding: 8px;
  text-decoration: none;
  transition: transform var(--dur-fast) var(--ease-snappy), border-color var(--dur-fast) ease, background var(--dur-fast) ease;
}

.gallery-card:hover {
  transform: translateY(-3px);
  border-color: var(--border-gold);
  background: var(--bg-elevated);
}

.gallery-card:hover .card-arrow {
  transform: translateX(3px);
  color: var(--accent-gold-hi);
}

.gallery-card.soon {
  opacity: 0.72;
}

.card-cover {
  position: relative;
}

.cover-badge {
  position: absolute;
  top: 8px;
  right: 8px;
}

.card-info {
  padding: 11px 8px 6px;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.card-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.card-title-row strong {
  font-size: 14.5px;
  font-weight: 700;
  color: var(--text-primary);
}

.card-arrow {
  color: var(--text-muted);
  transition: transform var(--dur-fast) ease, color var(--dur-fast) ease;
}

.card-desc {
  margin: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-secondary);
  font-size: 11.5px;
}

.card-limit {
  color: var(--text-muted);
  font-size: 11.5px;
}

/* 5. Bottom Grid */
.bottom-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

.panel-card {
  padding: 18px 20px;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
}

.panel-tabs {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.ptab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 30px;
  padding: 0 12px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-gold);
  background: rgba(245, 196, 105, 0.1);
  color: var(--accent-gold-hi);
  font-size: 12.5px;
  font-weight: 600;
}

.panel-more {
  margin-left: auto;
  color: var(--accent-gold);
  font-size: 12px;
  font-weight: 600;
  text-decoration: none;
}

.panel-more:hover {
  color: var(--accent-gold-hi);
}

.period-toggle {
  display: inline-flex;
  margin-left: auto;
  padding: 2px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
}

.period-toggle button {
  height: 24px;
  padding: 0 10px;
  border: 0;
  border-radius: var(--radius-pill);
  background: transparent;
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
}

.period-toggle button.on {
  background: rgba(245, 196, 105, 0.16);
  color: var(--accent-gold-hi);
}

.clean-list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.clean-list li {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 4px;
  border-top: 1px solid var(--border-subtle);
  font-size: 13px;
}

.rank-no {
  width: 24px;
  font-size: 11.5px;
  font-weight: 700;
  color: var(--text-muted);
}

.rank-no.gold { color: var(--accent-gold-hi); }
.rank-no.silver { color: #d0ddd6; }
.rank-no.bronze { color: #e2a878; }

.w-code {
  color: var(--accent-gold-hi);
  font-weight: 700;
}

.row-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.row-val {
  color: var(--accent-win);
  font-weight: 700;
}

.row-val.minus {
  color: var(--accent-loss);
}

.hand-flag {
  width: 22px;
  height: 22px;
  display: grid;
  place-items: center;
  border-radius: 6px;
  font-size: 11px;
  font-weight: 700;
}

.hand-flag.win {
  background: var(--accent-win-soft);
  color: var(--accent-win);
}

.hand-flag.loss {
  background: rgba(255, 93, 108, 0.12);
  color: var(--accent-loss);
}

.w-join {
  height: 26px;
  padding: 0 11px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
  font-size: 11.5px;
  font-weight: 700;
  cursor: pointer;
}

.panel-empty {
  margin: 14px 0 0;
  color: var(--text-muted);
  font-size: 12.5px;
}

.inline-link {
  color: var(--accent-gold);
  text-decoration: none;
  font-weight: 600;
}

/* 6. Quiet Footer */
.lobby-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-top: 16px;
  border-top: 1px solid var(--border-subtle);
  color: var(--text-muted);
  font-size: 12px;
}

.health-pill {
  display: inline-flex;
  align-items: center;
  gap: 7px;
}

.health-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--accent-warn);
}

.health-dot.ok {
  background: var(--accent-win);
}

.foot-links {
  display: flex;
  gap: 18px;
}

.foot-links a {
  text-decoration: none;
}

.foot-links a:hover {
  color: var(--accent-gold-hi);
}

@media (max-width: 1020px) {
  .gallery-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 820px) {
  .hero-card {
    grid-template-columns: 1fr;
    padding: 24px 20px;
  }
  .hero-art {
    display: none;
  }
  .bottom-grid {
    grid-template-columns: 1fr;
  }
  .stat-actions,
  .guest-actions {
    margin-left: 0;
  }
}

@media (max-width: 560px) {
  .stat-strip {
    gap: 16px 20px;
  }
  .gallery-grid {
    grid-template-columns: 1fr;
  }
}
</style>
