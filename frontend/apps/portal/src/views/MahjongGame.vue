<script setup lang="ts">
import { WzBadge, WzButton, WzChipSelector, WzEmpty, WzIcon } from '@wz/ui'
import GameShell from '../components/GameShell.vue'
import MahjongActionDock from '../components/mahjong/MahjongActionDock.vue'
import MahjongHandDock from '../components/mahjong/MahjongHandDock.vue'
import MahjongMeldGroup from '../components/mahjong/MahjongMeldGroup.vue'
import MahjongSeatPlaque from '../components/mahjong/MahjongSeatPlaque.vue'
import MahjongSettleModal from '../components/mahjong/MahjongSettleModal.vue'
import MahjongTile from '../components/mahjong/MahjongTile.vue'
import { useMahjongGame, type MahjongBotLevel } from '../composables/mahjong/useMahjongGame'

const BOT_LEVEL_OPTIONS: { key: MahjongBotLevel; label: string }[] = [
  { key: 'EASY', label: '简单' },
  { key: 'NORMAL', label: '标准' },
  { key: 'HARD', label: '大师' }
]

const {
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
  wsConnected,
  turnRemainSec,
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
} = useMahjongGame()
</script>

<template>
  <GameShell
    title="欢乐麻将 · 推倒胡"
    subtitle="108 张万条筒纯牌型 · 碰杠胡与自摸 · 支持四人房、人机秒开与全盘验牌"
    icon="mahjong"
    :enabled="isEnabled"
    :error="error"
    :ws-connected="wsConnected"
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

        <div class="mj-diff-row" role="group" aria-label="麻将练习难度">
          <span class="mj-diff-label">人机难度</span>
          <div class="mj-diff-pills">
            <button
              v-for="opt in BOT_LEVEL_OPTIONS"
              :key="opt.key"
              type="button"
              class="mj-diff-pill"
              :class="{ 'is-active': botLevel === opt.key }"
              :aria-pressed="botLevel === opt.key"
              :disabled="busy || !isEnabled"
              @click="botLevel = opt.key"
            >
              {{ opt.label }}
            </button>
          </div>
        </div>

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

        <!-- 听牌提示与悬浮碰杠胡操作区 -->
        <MahjongActionDock
          :ting-tiles="table.tingTiles"
          :is-my-turn="isMyTurn"
          :can-zimo="table.canZimo"
          :legal-kongs="table.legalKongs"
          :selected-tile-code="selectedTileCode"
          :pending-actions="table.pendingActions"
          :active-highlight-tile="activeHighlightTile"
          :busy="busy"
          @zimo="doZimo"
          @kong="doKong"
          @discard="doDiscard"
          @claim="doClaim"
          @hover-tile="hoveredTile = $event"
        />

        <!-- 自己信息与直立手牌区 -->
        <MahjongHandDock
          :seat="mySeatView"
          :wind="windForSeat(mySeatView?.seat)"
          :is-dealer="!!mySeatView && table.dealerSeat === mySeatView.seat"
          :active="table.currentSeat === mySeatView?.seat"
          :is-my-turn="isMyTurn"
          :busy="busy"
          :selected-index="selectedIndex"
          :active-highlight-tile="activeHighlightTile"
          :entries="myHandEntries"
          @tile-click="onTileClick"
          @hover-tile="hoveredTile = $event"
        />

        <!-- 居中玻璃态结算弹窗 -->
        <MahjongSettleModal
          v-if="table.phase === 'SETTLED' && !settleCollapsed"
          :table="table"
          :busy="busy"
          @ready="readyNextRound"
          @collapse="settleCollapsed = true"
          @leave="leaveTable"
        />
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

.mj-diff-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
}

.mj-diff-label {
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 600;
}

.mj-diff-pills {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px;
  border-radius: 999px;
  background: rgba(6, 16, 12, 0.64);
  border: 1px solid rgba(245, 196, 105, 0.22);
}

.mj-diff-pill {
  height: 28px;
  padding: 0 14px;
  border-radius: 999px;
  border: 0;
  background: transparent;
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition: background 0.16s, color 0.16s, box-shadow 0.16s;
}

.mj-diff-pill:hover:not(:disabled) {
  color: var(--text-primary);
}

.mj-diff-pill.is-active {
  color: #342104;
  background: linear-gradient(180deg, #f9d98c, #e5b75a);
  box-shadow: 0 2px 8px rgba(229, 183, 90, 0.28);
}

.mj-diff-pill:disabled {
  opacity: 0.5;
  cursor: not-allowed;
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
  background: radial-gradient(circle, #13281e 0%, #08120e 82%);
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
}

@media (max-width: 980px) {
  .corner-hud {
    position: static;
    pointer-events: auto;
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

  .entry-grid {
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
