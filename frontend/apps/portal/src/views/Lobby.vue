<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { WzBadge, WzGameArt, WzIcon } from '@wz/ui'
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

const ADMIN_ORIGIN = (
  (import.meta.env.VITE_ADMIN_ORIGIN as string | undefined) ?? 'http://127.0.0.1:5175'
).replace(/\/$/, '')

const router = useRouter()
const health = ref<HealthBody | null>(null)
const ranks = ref<RankRow[]>([])
const myRank = ref<number>(-1)
const joinError = ref('')
const busy = ref(false)
const roomCodeInput = ref('')
const baseScore = ref(1)
const waitingTables = ref<WaitingTable[]>([])
const catalogGames = ref<GameCatalogItem[]>([])
const feedTab = ref<'rank' | 'tables'>('rank')
let tableTimer: number | undefined
let unmounted = false

const loggedIn = computed(() => isLoggedIn() && !!authState.user)
const isUp = computed(() => health.value?.status === 'UP')
const healthSummary = computed(() => {
  if (!health.value) return '连接检查中'
  const deps = Object.entries(health.value.dependencies ?? {})
    .map(([k, v]) => `${k}:${v}`)
    .join(' · ')
  return deps ? `服务 ${health.value.status} (${deps})` : `服务 ${health.value.status}`
})

function medal(rank: number) {
  return rank === 1 ? 'gold' : rank === 2 ? 'silver' : rank === 3 ? 'bronze' : ''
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

function joinTable(row: WaitingTable) {
  roomCodeInput.value = row.roomCode
  return joinByCode()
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

onMounted(async () => {
  try {
    const [healthData, rankData, gamesData] = await Promise.all([
      http<HealthBody>('/api/health'),
      http<RankRow[]>('/api/leaderboard?gameCode=global&limit=8'),
      http<GameCatalogItem[]>('/api/games').catch(() => [])
    ])
    health.value = healthData
    ranks.value = rankData
    catalogGames.value = gamesData.filter((item) => item.gameCode !== 'ddzz')
  } catch {
    health.value = null
  }

  if (loggedIn.value) {
    try {
      const [me, profile] = await Promise.all([
        http<{ rank: number }>('/api/leaderboard/me?gameCode=global'),
        http<{ coin: number }>('/api/auth/me')
      ])
      myRank.value = me.rank
      updateCoinBalance(profile.coin)
    } catch {
      myRank.value = -1
    }
    if (unmounted) return
    await loadWaitingTables()
    if (unmounted) return
    tableTimer = window.setInterval(loadWaitingTables, 5000)
  }
})

onUnmounted(() => {
  unmounted = true
  if (tableTimer) window.clearInterval(tableTimer)
})
</script>

<template>
  <div class="lobby-page">
    <!-- 1. 电影级主舞台：经典斗地主 + 一体化快捷坞 -->
    <section class="hero-stage" aria-labelledby="table-entry-title">
      <div class="hero-card">
        <div class="hero-copy">
          <div class="hero-eyebrow">
            <WzBadge tone="win" dot pulse>三人斗地主 · 实时开桌</WzBadge>
            <span class="hero-tag">发牌可验算 · 断线秒续</span>
          </div>

          <h1 id="table-entry-title">经典斗地主</h1>
          <p class="hero-sub">选好底分立刻入座，每一副牌都支持客户端本地 SHA-256 核验。</p>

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

            <button class="cta" type="button" :disabled="busy" @click="quickStart">
              <WzIcon name="spade" :size="17" />
              <span class="cta-main">{{ loggedIn ? '立即开始这一局' : '登录后开始' }}</span>
              <span class="cta-meta tabular">底分 {{ baseScore }}</span>
              <WzIcon name="arrow-right" :size="16" class="cta-arrow" />
            </button>
          </div>
        </div>

        <div class="hero-art" aria-hidden="true">
          <div class="art-ring"></div>
          <div class="fan-card c1"><span>♠</span></div>
          <div class="fan-card c2"><b>A</b><span>♥</span><small>A</small></div>
          <div class="fan-card c3"><b>2</b><span>♣</span><small>2</small></div>
        </div>
      </div>

      <div class="hero-dock">
        <div class="dock-group">
          <span class="dock-label"><WzIcon name="bot" :size="14" /> 人机练习</span>
          <div class="dock-bots">
            <button type="button" class="dock-btn" :disabled="busy" @click="practice('EASY')">简单人机</button>
            <button type="button" class="dock-btn" :disabled="busy" @click="practice('NORMAL')">普通人机</button>
            <button type="button" class="dock-btn" :disabled="busy" @click="practice('HARD')">困难人机</button>
          </div>
        </div>

        <div class="dock-divider" aria-hidden="true"></div>

        <div class="dock-group friend">
          <span class="dock-label"><WzIcon name="users" :size="14" /> 好友房</span>
          <div class="dock-room">
            <input
              id="room-code"
              v-model="roomCodeInput"
              class="room-input tabular"
              maxlength="6"
              inputmode="numeric"
              pattern="[0-9]*"
              placeholder="6 位房号"
              aria-label="6 位房间号"
              @keyup.enter="joinByCode"
            />
            <button type="button" class="dock-btn gold" :disabled="busy" @click="joinByCode">加入</button>
            <button type="button" class="dock-btn ghost" :disabled="busy" @click="createFriendRoom">+ 创建</button>
          </div>
        </div>
      </div>

      <p v-if="joinError" class="form-alert join-alert" role="alert">{{ joinError }}</p>
    </section>

    <!-- 2. 娱乐场馆视觉画廊（4 列极简海报卡） -->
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
          v-for="game in catalogGames"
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
            <span class="card-limit tabular">限额 {{ game.minBet }}–{{ game.maxBet }} 币</span>
          </div>
        </router-link>
      </div>
    </section>

    <!-- 3. 精简双列动态与账户底栏 -->
    <section class="bottom-grid" aria-label="排行榜与快捷入口">
      <div class="panel-card">
        <div class="panel-tabs">
          <button
            type="button"
            class="ptab"
            :class="{ active: feedTab === 'rank' }"
            @click="feedTab = 'rank'"
          >
            <WzIcon name="trophy" :size="14" />
            <span>本周蛙币榜</span>
          </button>
          <button
            v-if="loggedIn"
            type="button"
            class="ptab"
            :class="{ active: feedTab === 'tables' }"
            @click="feedTab = 'tables'"
          >
            <WzIcon name="table" :size="14" />
            <span>等待牌桌 ({{ waitingTables.length }})</span>
          </button>
        </div>

        <template v-if="feedTab === 'rank'">
          <ol v-if="ranks.length" class="clean-list">
            <li v-for="row in ranks.slice(0, 6)" :key="row.userId">
              <span class="rank-no tabular" :class="medal(row.rank)">{{ String(row.rank).padStart(2, '0') }}</span>
              <span class="row-name">{{ row.nickname }}</span>
              <span class="row-val tabular" :class="{ minus: row.coin < 0 }">
                {{ row.coin > 0 ? '+' : '' }}{{ row.coin }}
              </span>
            </li>
          </ol>
          <p v-else class="panel-empty">暂无上榜记录，来开第一局。</p>
        </template>

        <template v-else>
          <ul v-if="waitingTables.length" class="clean-list">
            <li v-for="row in waitingTables" :key="row.tableId">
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
          <p v-else class="panel-empty">暂无等待中牌桌，点击上方「立即开始这一局」将自动为你匹配。</p>
        </template>
      </div>

      <div class="panel-card shortcut-card">
        <template v-if="loggedIn">
          <div class="me-header">
            <span class="me-avatar">{{ (authState.user?.nickname ?? '玩').slice(0, 1) }}</span>
            <div>
              <strong>{{ authState.user?.nickname }}</strong>
              <small class="tabular">{{ myRank > 0 ? `本周第 ${myRank} 名` : '暂未上榜' }} · 余额 {{ authState.user?.coin ?? 0 }} 蛙币</small>
            </div>
          </div>
          <div class="quick-links">
            <router-link to="/recharge" class="qlink primary">
              <WzIcon name="wallet" :size="15" />
              <span>蛙币充值</span>
            </router-link>
            <router-link to="/history" class="qlink">
              <WzIcon name="history" :size="15" />
              <span>战绩流水</span>
            </router-link>
            <router-link to="/rules" class="qlink">
              <WzIcon name="shield" :size="15" />
              <span>发牌验牌说明</span>
            </router-link>
          </div>
        </template>

        <template v-else>
          <div class="guest-cta">
            <strong>加入拾光牌桌</strong>
            <p>新用户注册即赠初始蛙币，全站 8 款玩法共用同一账户与余额。</p>
            <div class="guest-btns">
              <router-link to="/register" class="qlink primary">注册领币</router-link>
              <router-link to="/login" class="qlink">立即登录</router-link>
            </div>
          </div>
        </template>
      </div>
    </section>

    <!-- 4. 低调极简 Footer -->
    <footer class="lobby-foot">
      <span class="health-pill" :title="healthSummary">
        <i class="health-dot" :class="{ ok: isUp }" aria-hidden="true"></i>
        <span>{{ isUp ? '全服运行正常' : '服务连接中' }}</span>
      </span>
      <div class="foot-links">
        <router-link to="/rules">公平验证协议</router-link>
        <a :href="ADMIN_ORIGIN">运营后台 ↗</a>
      </div>
    </footer>
  </div>
</template>

<style scoped>
.lobby-page {
  display: flex;
  flex-direction: column;
  gap: 36px;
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
  padding: 34px 36px 28px;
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

.hero-dock {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  padding: 13px 36px;
  border-top: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(7, 10, 14, 0.46);
}

.dock-group {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.dock-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
}

.dock-bots,
.dock-room {
  display: flex;
  align-items: center;
  gap: 6px;
}

.dock-btn {
  height: 30px;
  padding: 0 12px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04);
  color: var(--text-primary);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition: border-color var(--dur-fast) ease, background var(--dur-fast) ease;
}

.dock-btn:hover:not(:disabled) {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.dock-btn.gold {
  border-color: var(--border-gold);
  background: rgba(245, 196, 105, 0.14);
  color: var(--accent-gold-hi);
}

.dock-btn.ghost {
  border-color: transparent;
  background: transparent;
  color: var(--accent-gold);
}

.dock-divider {
  width: 1px;
  height: 20px;
  background: var(--border-subtle);
}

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

/* 2. Gallery Section */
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

.card-limit {
  color: var(--text-muted);
  font-size: 11.5px;
}

/* 3. Bottom Grid */
.bottom-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(0, 0.85fr);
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
  border: 1px solid transparent;
  background: transparent;
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
}

.ptab.active {
  border-color: var(--border-gold);
  background: rgba(245, 196, 105, 0.1);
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

.shortcut-card {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 16px;
}

.me-header {
  display: flex;
  align-items: center;
  gap: 12px;
}

.me-avatar {
  width: 42px;
  height: 42px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1px solid var(--border-win);
  background: var(--felt-mid);
  color: #dcfaec;
  font-size: 16px;
  font-weight: 700;
}

.me-header strong {
  display: block;
  font-size: 15px;
}

.me-header small {
  color: var(--text-secondary);
  font-size: 12px;
}

.quick-links,
.guest-btns {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}

.guest-btns {
  grid-template-columns: repeat(2, minmax(0, 1fr));
  margin-top: 14px;
}

.qlink {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 38px;
  padding: 0 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-primary);
  font-size: 12.5px;
  font-weight: 600;
  text-decoration: none;
  transition: border-color var(--dur-fast) ease;
}

.qlink:hover {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.qlink.primary {
  border-color: var(--accent-gold);
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold));
  color: var(--text-ink);
  font-weight: 700;
}

.guest-cta strong {
  display: block;
  font-size: 16px;
}

.guest-cta p {
  margin: 6px 0 0;
  color: var(--text-secondary);
  font-size: 12.5px;
  line-height: 1.6;
}

/* 4. Quiet Footer */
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
  .hero-dock {
    padding: 12px 20px;
  }
  .dock-divider {
    display: none;
  }
  .bottom-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 560px) {
  .quick-links {
    grid-template-columns: 1fr;
  }
}
</style>
