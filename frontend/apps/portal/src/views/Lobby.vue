<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { authState, isLoggedIn } from '../lib/auth'
import { ApiError, http } from '../lib/http'
import { openTableWithHandoff } from '../lib/navigation'
import coinIcon from '../assets/coin.png'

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
const error = ref('')
const joinError = ref('')
const busy = ref(false)
const roomCodeInput = ref('')
const baseScore = ref(1)
const waitingTables = ref<WaitingTable[]>([])
const catalogGames = ref<GameCatalogItem[]>([])
let tableTimer: number | undefined
let unmounted = false

const loggedIn = computed(() => isLoggedIn() && !!authState.user)
const isUp = computed(() => health.value?.status === 'UP')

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
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  }

  if (loggedIn.value) {
    try {
      const [me, profile] = await Promise.all([
        http<{ rank: number }>('/api/leaderboard/me?gameCode=global'),
        http<{ coin: number }>('/api/auth/me')
      ])
      myRank.value = me.rank
      if (authState.user) {
        authState.user.coin = profile.coin
      }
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
  if (tableTimer) {
    window.clearInterval(tableTimer)
  }
})
</script>

<template>
  <section class="lobby">
    <main class="main-column">
      <header class="hero">
        <p class="eyebrow"><span class="live-dot"></span> 三人斗地主 · 今晚开桌</p>
        <h1>好牌，<br /><span>从一桌开始。</span></h1>
        <p class="lede">
          和朋友或新牌友来一局。每副牌都能复盘，发牌结果也能自己验证。
        </p>
      </header>

      <section class="table-entry" aria-labelledby="table-entry-title">
        <div class="entry-copy">
          <div class="entry-title-row">
            <div>
              <p class="section-kicker">新开一桌</p>
              <h2 id="table-entry-title">经典斗地主</h2>
            </div>
            <span class="player-count"><span class="player-dots" aria-hidden="true">●●●</span> 3 人桌</span>
          </div>
          <p class="entry-subtitle">选好底分，马上匹配同场玩家</p>

          <div class="stake-picker" aria-label="选择底分">
            <span class="stake-title">底分</span>
            <button
              v-for="score in [1, 2, 5, 10]"
              :key="score"
              class="stake-pill"
              :class="{ active: baseScore === score }"
              type="button"
              :aria-pressed="baseScore === score"
              :disabled="busy"
              @click="baseScore = score"
            >
              {{ score }}
            </button>
            <span class="stake-unit">蛙币 / 底注</span>
          </div>

          <button class="cta" type="button" :disabled="busy" @click="quickStart">
            <span class="cta-icon" aria-hidden="true">♠</span>
            <span class="cta-label">
              <strong>{{ loggedIn ? '开始这一局' : '登录后开始' }}</strong>
              <small>{{ busy ? '正在为你找桌…' : `底分 ${baseScore} · 快速匹配` }}</small>
            </span>
            <span class="cta-arrow" aria-hidden="true">↗</span>
          </button>
          <p class="entry-note">没有合适的桌？你也可以输入房号，或先和人机练一手。</p>
        </div>

        <div class="table-art" aria-hidden="true">
          <div class="felt-orbit orbit-one"></div>
          <div class="felt-orbit orbit-two"></div>
          <div class="felt-stamp">SHIGUANG<br /><span>TABLE No. 3</span></div>
          <div class="playing-card playing-card-back"><span>♠</span></div>
          <div class="playing-card playing-card-front"><b>Q</b><span>♥</span><small>Q</small></div>
          <div class="playing-card playing-card-side"><b>A</b><span>♣</span><small>A</small></div>
          <div class="art-caption"><span>一局三人</span><i></i><span>随时续上</span></div>
        </div>
      </section>

      <section class="quick-actions" aria-label="其他加入方式">
        <div class="room-entry">
          <label class="room-label" for="room-code">好友房</label>
          <div class="room-controls">
            <input
              id="room-code"
              v-model="roomCodeInput"
              class="room-input"
              maxlength="6"
              inputmode="numeric"
              pattern="[0-9]*"
              placeholder="输入 6 位房号"
              aria-label="6 位房间号"
              @keyup.enter="joinByCode"
            />
            <button class="room-submit" type="button" :disabled="busy" @click="joinByCode">加入</button>
          </div>
          <button class="create-room" type="button" :disabled="busy" @click="createFriendRoom">
            没有房号？创建好友房
          </button>
        </div>
        <div class="practice-entry">
          <span class="room-label">练习一局</span>
          <div class="practice-buttons">
            <button class="quiet-btn" type="button" :disabled="busy" @click="practice('EASY')">简单人机</button>
            <button class="quiet-btn" type="button" :disabled="busy" @click="practice('NORMAL')">普通人机</button>
            <button class="quiet-btn" type="button" :disabled="busy" @click="practice('HARD')">困难人机</button>
          </div>
        </div>
      </section>
      <p v-if="joinError" class="join-error" role="alert">{{ joinError }}</p>

      <section v-if="catalogGames.length" class="game-hub" aria-label="平台游戏中心">
        <div class="hub-head">
          <div>
            <p class="section-kicker">统一蛙币 · 多玩法矩阵</p>
            <h3>更多娱乐玩法</h3>
          </div>
          <span class="hub-tip">共用同一钱包与账号</span>
        </div>
        <div class="hub-grid">
          <router-link
            v-for="game in catalogGames"
            :key="game.gameCode"
            :to="game.routePath"
            class="hub-card"
            :class="{ soon: game.comingSoon || !game.enabled }"
          >
            <div class="hub-card-top">
              <span class="hub-badge">{{
                game.category === 'SLOT'
                  ? '🎰'
                  : game.category === 'LOTTERY'
                    ? '🎱'
                    : game.category === 'ROULETTE'
                      ? '🎡'
                      : game.category === 'BLACKJACK'
                        ? '🃏'
                        : game.category === 'BACCARAT'
                          ? '🎴'
                          : game.category === 'HOLDEM'
                            ? '♠️'
                            : '🀄'
              }}</span>
              <span class="hub-status" :class="{ live: game.enabled && !game.comingSoon }">
                {{ game.comingSoon ? '即将上线' : game.enabled ? '立即开玩' : '维护中' }}
              </span>
            </div>
            <strong>{{ game.name }}</strong>
            <p>{{ game.description }}</p>
            <span class="hub-limit">下注 {{ game.minBet }}–{{ game.maxBet }} 蛙币</span>
          </router-link>
        </div>
      </section>

      <nav class="reference-links" aria-label="平台信息">
        <router-link v-if="loggedIn" class="reference-link" to="/history">我的战绩 <span aria-hidden="true">↗</span></router-link>
        <router-link class="reference-link" to="/rules">查看发牌规则与验证方式 <span aria-hidden="true">↗</span></router-link>
        <a class="reference-link" :href="ADMIN_ORIGIN">运营后台 <span aria-hidden="true">↗</span></a>
      </nav>

      <div class="proof-row" aria-label="平台特点">
        <article class="proof-item">
          <span class="proof-symbol">↺</span>
          <div><strong>牌局可复盘</strong><p>留存发牌种子与出牌流水</p></div>
        </article>
        <article class="proof-item">
          <span class="proof-symbol">✓</span>
          <div><strong>发牌可验证</strong><p>结算后可自行核对结果</p></div>
        </article>
        <article class="proof-item">
          <span class="proof-symbol">⌂</span>
          <div><strong>断线可续局</strong><p>回到原来的牌桌与座位</p></div>
        </article>
      </div>
    </main>

    <aside class="side-column" aria-label="牌桌资讯">
      <section class="panel account-panel">
        <header class="panel-head">
          <h3>我的席位</h3>
          <span v-if="loggedIn" class="status-tag"><i></i> 已登录</span>
        </header>
        <div v-if="loggedIn" class="me">
          <span class="me-avatar">{{ (authState.user?.nickname ?? '玩').slice(0, 1) }}</span>
          <div class="me-info">
            <p class="me-name">{{ authState.user?.nickname }}</p>
            <p class="me-mail">{{ authState.user?.email ?? '未绑定邮箱' }}</p>
            <p class="me-coin"><img :src="coinIcon" class="coin-icon" alt="" />蛙币 {{ authState.user?.coin ?? 0 }}</p>
          </div>
          <span class="me-rank">{{ myRank > 0 ? `第 ${myRank} 名` : '暂未上榜' }}</span>
        </div>
        <div v-else class="signed-out">
          <p>登录后进入牌桌，保存你的对局记录。</p>
          <div class="signed-actions">
            <router-link class="mini-btn" to="/login">登录</router-link>
            <router-link class="mini-btn solid" to="/register">创建账号</router-link>
          </div>
        </div>
      </section>

      <section v-if="loggedIn" class="panel waiting-panel">
        <header class="panel-head">
          <h3>正在等人的桌</h3>
          <span class="count-tag">{{ waitingTables.length }} 桌</span>
        </header>
        <ul v-if="waitingTables.length" class="room-list">
          <li v-for="row in waitingTables" :key="row.tableId">
            <span class="room-light" aria-hidden="true"></span>
            <span class="room-code">{{ row.roomCode }}</span>
            <span class="room-meta">{{ row.humans }}/3 人 · {{ row.baseScore }} 蛙币</span>
            <button class="room-join" type="button" :disabled="busy" :aria-label="`加入房间 ${row.roomCode}`" @click="joinTable(row)">加入</button>
          </li>
        </ul>
        <p v-else class="empty">还没有等待中的牌桌。快速开始会自动为你匹配。</p>
      </section>

      <section class="panel ranking-panel">
        <header class="panel-head">
          <h3>本周牌友</h3>
          <span class="count-tag">蛙币榜</span>
        </header>
        <ol v-if="ranks.length" class="rank-list">
          <li v-for="row in ranks" :key="row.userId">
            <span class="rank-no" :class="medal(row.rank)">{{ String(row.rank).padStart(2, '0') }}</span>
            <span class="rank-name">{{ row.nickname }}</span>
            <span class="rank-score" :class="{ minus: row.coin < 0 }">
              {{ row.coin > 0 ? '+' : '' }}{{ row.coin }}
            </span>
          </li>
        </ol>
        <p v-else class="empty">还没有上榜记录，先来打一局。</p>
      </section>

      <section class="service-panel" aria-label="服务状态">
        <div class="service-heading">
          <span class="service-mark" :class="{ ok: isUp }" aria-hidden="true"></span>
          <span>牌桌服务</span>
          <strong :class="{ ok: isUp }">{{ health?.status ?? (error ? '暂不可用' : '连接中') }}</strong>
        </div>
        <div v-for="(value, key) in health?.dependencies ?? {}" :key="key" class="dep">
          <span class="dep-name">{{ key }}</span>
          <span class="dep-value" :class="{ ok: value === 'UP' }">{{ value === 'UP' ? '正常' : '异常' }}</span>
        </div>
        <p v-if="error" class="service-error" role="status">{{ error }}</p>
      </section>
    </aside>
  </section>
</template>

<style scoped>
.lobby {
  display: grid;
  grid-template-columns: minmax(0, 1.55fr) minmax(270px, 0.78fr);
  gap: clamp(28px, 5vw, 70px);
  align-items: start;
  padding: 54px 0 26px;
}
.main-column { min-width: 0; }
.hero { margin-bottom: 31px; }
.eyebrow, .section-kicker, .room-label { color: var(--muted); font-size: 12px; }
.eyebrow { display: flex; align-items: center; gap: 9px; margin: 0 0 19px; }
.live-dot, .room-light, .service-mark { width: 7px; height: 7px; flex: none; border-radius: 50%; background: var(--mint); box-shadow: 0 0 0 3px rgba(130, 213, 170, 0.1); }
h1 {
  margin: 0; color: var(--text); font-size: clamp(44px, 6.2vw, 71px); font-weight: 680;
  letter-spacing: -0.055em; line-height: 1.12;
}
h1 span { color: var(--gold-hi); }
.lede { max-width: 420px; margin: 18px 0 0; color: #9eaea8; font-size: 14px; line-height: 1.85; }

.table-entry {
  position: relative; display: grid; grid-template-columns: minmax(0, 1fr) 200px; gap: 12px;
  min-height: 246px; overflow: hidden; padding: 25px 25px 22px;
  border: 1px solid rgba(190, 218, 204, 0.17); border-radius: 15px;
  background: linear-gradient(112deg, #14291f 0%, #173c2d 53%, #17352a 100%);
  box-shadow: 0 20px 46px rgba(0, 0, 0, 0.2);
  isolation: isolate;
}
.table-entry::before {
  content: ''; position: absolute; inset: 0; z-index: -1; opacity: 0.19; pointer-events: none;
  background-image: repeating-linear-gradient(118deg, transparent 0 4px, rgba(217, 242, 225, 0.08) 5px, transparent 6px 10px);
  mask-image: linear-gradient(90deg, #000, transparent 72%);
}
.entry-copy { position: relative; z-index: 2; min-width: 0; }
.entry-title-row { display: flex; align-items: flex-start; justify-content: space-between; gap: 10px; }
.section-kicker { margin: 0 0 6px; color: #b6c9bc; font-size: 11px; }
.entry-title-row h2 { margin: 0; color: #f0f5ef; font-size: 20px; font-weight: 620; letter-spacing: -0.025em; }
.player-count { flex: none; padding-top: 5px; color: #c7d8ce; font-size: 11px; }
.player-dots { margin-right: 4px; color: var(--gold); font-size: 8px; letter-spacing: 2px; }
.entry-subtitle { margin: 8px 0 16px; color: #b0c0b5; font-size: 12px; }
.stake-picker { display: flex; align-items: center; gap: 7px; margin-bottom: 14px; }
.stake-title { margin-right: 3px; color: #c2d1c7; font-size: 11px; }
.stake-pill {
  min-width: 36px; height: 32px; padding: 0 10px; border: 1px solid rgba(211, 232, 218, 0.19); border-radius: 7px;
  background: rgba(4, 19, 13, 0.18); color: #d4e1d8; font-size: 12px; font-variant-numeric: tabular-nums; cursor: pointer;
  transition: border-color 140ms ease, background 140ms ease, color 140ms ease;
}
.stake-pill:hover:not(:disabled) { border-color: rgba(242, 212, 154, 0.64); }
.stake-pill.active { border-color: var(--gold-hi); background: var(--gold-hi); color: #2a1d0e; font-weight: 700; }
.stake-pill:disabled, button:disabled { opacity: 0.55; cursor: not-allowed; }
.stake-unit { margin-left: 1px; color: #9eb2a5; font-size: 10.5px; white-space: nowrap; }
.cta {
  display: flex; align-items: center; gap: 12px; width: min(100%, 350px); min-height: 56px; padding: 9px 13px;
  border: 1px solid var(--gold-hi); border-radius: 9px; background: var(--gold-hi); color: #282014; text-align: left; cursor: pointer;
  transition: background 140ms ease, transform 140ms ease;
}
.cta:hover:not(:disabled) { background: #f8e1b1; transform: translateY(-1px); }
.cta-icon { width: 32px; height: 32px; display: grid; place-items: center; border-radius: 7px; background: rgba(45, 35, 20, 0.1); font-size: 19px; }
.cta-label { display: flex; flex: 1; flex-direction: column; gap: 3px; }
.cta-label strong { font-size: 13px; }
.cta-label small { color: rgba(40, 32, 20, 0.68); font-size: 10.5px; }
.cta-arrow { font-size: 17px; }
.entry-note { max-width: 360px; margin: 10px 0 0; color: #93aa9a; font-size: 10.5px; line-height: 1.55; }

.table-art { position: relative; min-height: 198px; align-self: stretch; }
.felt-orbit { position: absolute; border: 1px solid rgba(216, 236, 222, 0.14); border-radius: 50%; transform: rotate(-26deg); }
.orbit-one { width: 220px; height: 106px; top: 45px; right: -28px; }
.orbit-two { width: 185px; height: 82px; top: 57px; right: -10px; border-color: rgba(232, 189, 112, 0.2); }
.felt-stamp { position: absolute; top: 20px; right: 0; color: rgba(232, 189, 112, 0.72); font-size: 8px; letter-spacing: 0.16em; line-height: 1.55; text-align: right; }
.felt-stamp span { color: rgba(216, 236, 222, 0.6); font-size: 7px; }
.playing-card {
  position: absolute; width: 63px; height: 90px; display: flex; flex-direction: column; justify-content: space-between;
  padding: 7px; border: 1px solid rgba(25, 36, 29, 0.14); border-radius: 6px;
  background: #eef0e7; box-shadow: 0 8px 22px rgba(0, 0, 0, 0.25); color: #23372d;
}
.playing-card b { font-size: 17px; line-height: 1; }
.playing-card span { position: absolute; inset: 0; display: grid; place-items: center; font-size: 23px; }
.playing-card small { align-self: flex-end; transform: rotate(180deg); font-size: 10px; }
.playing-card-back { top: 71px; left: 41px; transform: rotate(-18deg); background: repeating-linear-gradient(45deg, #d7c397 0 2px, #eee6d1 2px 4px); }
.playing-card-back span { color: #355843; font-size: 28px; }
.playing-card-front { z-index: 2; top: 57px; left: 87px; transform: rotate(5deg); color: #a53934; }
.playing-card-side { top: 72px; left: 131px; transform: rotate(18deg); }
.playing-card-side span { color: #23372d; }
.art-caption { position: absolute; right: -3px; bottom: 1px; display: flex; align-items: center; gap: 7px; color: #b1c4b6; font-size: 9px; }
.art-caption i { width: 17px; height: 1px; background: rgba(232, 189, 112, 0.72); }

.quick-actions { display: grid; grid-template-columns: minmax(0, 1.25fr) minmax(0, 1fr); gap: 20px; margin-top: 22px; }
.room-label { display: block; margin: 0 0 8px; font-size: 11px; }
.room-controls { display: flex; gap: 7px; }
.room-input {
  width: 100%; min-width: 0; height: 39px; padding: 0 12px; border: 1px solid var(--line-strong); border-radius: 8px;
  background: rgba(14, 22, 27, 0.78); color: var(--text); font-size: 12px; letter-spacing: 0.09em; font-variant-numeric: tabular-nums;
}
.room-input::placeholder { color: #71827d; letter-spacing: 0; }
.room-input:focus { border-color: var(--gold); outline: none; box-shadow: 0 0 0 3px rgba(232, 189, 112, 0.11); }
.room-submit { flex: none; min-width: 60px; border: 1px solid rgba(232, 189, 112, 0.56); border-radius: 8px; background: rgba(232, 189, 112, 0.11); color: var(--gold-hi); font-size: 12px; cursor: pointer; }
.room-submit:hover:not(:disabled) { background: rgba(232, 189, 112, 0.2); }
.create-room {
  margin-top: 7px; padding: 0; border: 0; background: none; color: #93a49d;
  font-size: 10.5px; cursor: pointer; font-family: inherit; text-align: left;
}
.create-room:hover:not(:disabled) { color: var(--gold-hi); }
.practice-buttons { display: flex; flex-wrap: wrap; gap: 7px; }
.quiet-btn { flex: 1; min-width: 58px; height: 39px; padding: 0 7px; border: 1px solid var(--line); border-radius: 8px; background: rgba(255, 255, 255, 0.025); color: #b6c4bd; font-size: 11px; white-space: nowrap; cursor: pointer; }
.quiet-btn:hover:not(:disabled) { border-color: rgba(205, 222, 214, 0.3); background: rgba(255, 255, 255, 0.06); }
.join-error { margin: 12px 0 0; color: #f0857c; font-size: 12px; }
.game-hub { margin-top: 26px; padding-top: 20px; border-top: 1px solid var(--line); }
.hub-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 12px; margin-bottom: 12px; }
.hub-head h3 { margin: 0; font-size: 16px; color: var(--text); }
.hub-tip { color: var(--faint); font-size: 11px; }
.hub-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 11px; }
.hub-card {
  display: flex; flex-direction: column; gap: 6px; padding: 14px 15px;
  border: 1px solid var(--line); border-radius: 12px; background: rgba(17, 26, 32, 0.78);
  color: var(--text); text-decoration: none; transition: border-color 140ms ease, transform 140ms ease;
}
.hub-card:hover { border-color: rgba(232, 189, 112, 0.52); transform: translateY(-1px); }
.hub-card.soon { opacity: 0.78; }
.hub-card-top { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.hub-badge { font-size: 20px; line-height: 1; }
.hub-status {
  padding: 2px 8px; border: 1px solid var(--line-strong); border-radius: 999px;
  color: var(--muted); font-size: 10px;
}
.hub-status.live { border-color: rgba(130, 213, 170, 0.4); background: rgba(130, 213, 170, 0.12); color: var(--mint); }
.hub-card strong { font-size: 14px; color: var(--gold-hi); }
.hub-card p { margin: 0; color: var(--muted); font-size: 11.5px; line-height: 1.5; }
.hub-limit { margin-top: auto; padding-top: 4px; color: var(--faint); font-size: 10.5px; font-variant-numeric: tabular-nums; }
.reference-links { display: flex; flex-wrap: wrap; gap: 18px; margin-top: 20px; }
.reference-link { color: #93a49d; font-size: 11px; text-decoration: none; }
.reference-link:hover { color: var(--gold-hi); }
.reference-link span { margin-left: 3px; color: var(--gold); }
.proof-row { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 13px; margin-top: 26px; padding-top: 17px; border-top: 1px solid var(--line); }
.proof-item { display: flex; align-items: flex-start; gap: 9px; min-width: 0; }
.proof-symbol { width: 22px; height: 22px; display: grid; place-items: center; flex: none; border: 1px solid rgba(232, 189, 112, 0.22); border-radius: 6px; color: var(--gold); font-size: 13px; }
.proof-item strong { display: block; margin: 1px 0 4px; color: #cbd7d0; font-size: 11px; font-weight: 600; }
.proof-item p { margin: 0; color: var(--faint); font-size: 10px; line-height: 1.55; }

.side-column { display: flex; flex-direction: column; gap: 12px; padding-top: 5px; }
.panel { padding: 16px 17px; border: 1px solid var(--line); border-radius: 11px; background: rgba(17, 26, 32, 0.82); }
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 13px; }
.panel-head h3 { margin: 0; color: #d3ded8; font-size: 12px; font-weight: 580; }
.status-tag, .count-tag { display: inline-flex; align-items: center; gap: 6px; color: #9fb3a8; font-size: 10px; }
.status-tag i { width: 6px; height: 6px; border-radius: 50%; background: var(--mint); }
.count-tag { color: var(--faint); }
.me { display: flex; align-items: center; gap: 10px; }
.me-avatar { width: 37px; height: 37px; display: grid; place-items: center; flex: none; border: 1px solid rgba(130, 213, 170, 0.22); border-radius: 9px; background: var(--felt); color: #dbf2e3; font-size: 14px; }
.me-info { flex: 1; min-width: 0; }
.me-name { margin: 0; color: #e4ebe6; font-size: 13px; }
.me-mail { margin: 4px 0 0; overflow: hidden; color: var(--faint); font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }
.me-coin { margin: 4px 0 0; color: var(--gold-hi); font-size: 10px; font-variant-numeric: tabular-nums; }
.me-rank { flex: none; color: var(--gold); font-size: 10px; }
.signed-out p { margin: 0 0 12px; color: #a0b0a9; font-size: 11.5px; line-height: 1.6; }
.signed-actions { display: flex; gap: 8px; }
.mini-btn { flex: 1; padding: 8px; border: 1px solid var(--line-strong); border-radius: 7px; color: #d0dad4; text-align: center; font-size: 11px; text-decoration: none; }
.mini-btn:hover { border-color: var(--gold); }
.mini-btn.solid { border-color: var(--gold); background: var(--gold); color: var(--ink); font-weight: 650; }
.room-list, .rank-list { display: flex; flex-direction: column; gap: 2px; margin: 0; padding: 0; list-style: none; }
.room-list li { display: flex; align-items: center; gap: 8px; min-width: 0; padding: 8px 5px; border-top: 1px solid rgba(205, 222, 214, 0.06); }
.room-light { width: 5px; height: 5px; box-shadow: none; }
.room-code { color: var(--gold-hi); font-size: 11px; font-weight: 650; letter-spacing: 0.08em; font-variant-numeric: tabular-nums; }
.room-meta { flex: 1; min-width: 0; color: var(--faint); font-size: 10px; white-space: nowrap; }
.room-join { padding: 5px 9px; border: 1px solid rgba(130, 213, 170, 0.22); border-radius: 6px; background: rgba(130, 213, 170, 0.07); color: var(--mint); font-size: 10px; cursor: pointer; }
.room-join:hover:not(:disabled) { background: rgba(130, 213, 170, 0.14); }
.rank-list li { display: flex; align-items: center; gap: 10px; min-height: 33px; padding: 4px 5px; border-top: 1px solid rgba(205, 222, 214, 0.055); }
.rank-no { width: 22px; color: #71827d; font-size: 10px; font-variant-numeric: tabular-nums; }
.rank-no.gold { color: var(--gold-hi); }
.rank-no.silver { color: #c3d1ca; }
.rank-no.bronze { color: #d8a77b; }
.rank-name { flex: 1; min-width: 0; overflow: hidden; color: #c8d3cd; font-size: 11px; text-overflow: ellipsis; white-space: nowrap; }
.rank-score { color: var(--mint); font-size: 11px; font-variant-numeric: tabular-nums; }
.rank-score.minus { color: #f0857c; }
.empty { margin: 0; color: var(--faint); font-size: 11px; line-height: 1.65; }
.service-panel { padding: 13px 16px; border: 1px solid rgba(205, 222, 214, 0.08); border-radius: 10px; background: rgba(17, 26, 32, 0.45); }
.service-heading { display: flex; align-items: center; gap: 8px; margin-bottom: 9px; color: #aebdb5; font-size: 11px; }
.service-heading strong { margin-left: auto; color: #f0857c; font-size: 10px; font-weight: 500; }
.service-heading strong.ok { color: var(--mint); }
.service-mark { width: 6px; height: 6px; background: #d07a70; box-shadow: 0 0 0 3px rgba(208, 122, 112, 0.1); }
.service-mark.ok { background: var(--mint); box-shadow: 0 0 0 3px rgba(130, 213, 170, 0.1); }
.dep { display: flex; justify-content: space-between; padding: 4px 0 0 14px; color: #71827d; font-size: 10px; }
.dep-value { color: #e0857c; }
.dep-value.ok { color: #8dbda0; }
.service-error { margin: 8px 0 0; color: #f0857c; font-size: 10px; overflow-wrap: anywhere; }

@media (max-width: 980px) {
  .lobby { grid-template-columns: minmax(0, 1fr) minmax(250px, 0.75fr); gap: 27px; padding-top: 42px; }
  .table-entry { grid-template-columns: minmax(0, 1fr) 145px; padding: 21px; }
  .playing-card-back { left: 4px; }
  .playing-card-front { left: 49px; }
  .playing-card-side { left: 92px; }
  .felt-orbit { right: -65px; }
  .quick-actions { grid-template-columns: 1fr; gap: 12px; }
  .practice-entry { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
  .practice-entry .room-label { margin: 0; }
  .practice-buttons { width: min(70%, 240px); }
}
@media (max-width: 760px) {
  .lobby { grid-template-columns: 1fr; gap: 25px; padding: 35px 0 20px; }
  .hero { margin-bottom: 24px; }
  .side-column { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); align-items: start; padding-top: 0; }
  .service-panel { grid-column: 1 / -1; }
}
@media (max-width: 540px) {
  .lobby { padding-top: 28px; }
  .hero { margin-bottom: 21px; }
  .eyebrow { margin-bottom: 15px; }
  h1 { font-size: clamp(43px, 12vw, 60px); }
  .lede { max-width: 360px; margin-top: 13px; font-size: 13px; }
  .table-entry { display: block; min-height: unset; padding: 19px 18px 17px; }
  .entry-title-row h2 { font-size: 18px; }
  .entry-subtitle { margin: 7px 0 14px; }
  .table-art { position: absolute; top: 0; right: 0; width: 152px; height: 142px; min-height: 0; opacity: 0.78; pointer-events: none; }
  .table-art::after { content: ''; position: absolute; inset: 0 auto 0 -20px; width: 65px; background: linear-gradient(90deg, #173c2d, transparent); }
  .felt-stamp, .art-caption, .felt-orbit { display: none; }
  .playing-card { width: 49px; height: 72px; }
  .playing-card-back { top: 39px; left: 24px; }
  .playing-card-front { top: 30px; left: 59px; }
  .playing-card-side { top: 40px; left: 92px; }
  .playing-card b { font-size: 14px; }
  .playing-card span { font-size: 19px; }
  .stake-picker { position: relative; z-index: 1; gap: 6px; }
  .stake-pill { min-width: 34px; height: 30px; padding: 0 8px; }
  .stake-unit { font-size: 9.5px; }
  .cta { position: relative; z-index: 1; width: 100%; min-height: 52px; }
  .entry-note { max-width: 100%; }
  .quick-actions { gap: 14px; margin-top: 18px; }
  .hub-grid { grid-template-columns: 1fr; }
  .practice-entry { display: block; }
  .practice-entry .room-label { margin-bottom: 8px; }
  .practice-buttons { width: 100%; }
  .quiet-btn { min-width: 0; }
  .proof-row { grid-template-columns: 1fr; gap: 12px; margin-top: 22px; }
  .proof-item { align-items: center; }
  .proof-item p { font-size: 10.5px; }
  .side-column { grid-template-columns: 1fr; }
  .service-panel { grid-column: auto; }
  .panel { padding: 15px; }
}

@media (prefers-reduced-motion: reduce) {
  .cta, .stake-pill, .room-submit, .quiet-btn { transition: none; }
}
</style>
