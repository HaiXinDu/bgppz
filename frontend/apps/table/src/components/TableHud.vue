<script setup lang="ts">
import { WzCoinBadge, WzIcon } from '@wz/ui'

defineProps<{
  roomCode: string
  connected: boolean
  baseScore: number
  coin: number
  practice: boolean
  phase: string
  resultHidden: boolean
  hasServerSeed: boolean
  soundMuted: boolean
}>()

const emit = defineEmits<{
  copyInvite: []
  showResult: []
  showVerify: []
  toggleSound: []
  toggleCounter: []
  leave: []
}>()
</script>

<template>
  <header class="hud">
    <div class="hud-left">
      <div class="brand">
        <span class="brand-mark"><WzIcon name="spade" :size="15" :stroke-width="2.2" /></span>
        <div class="brand-text">
          <b>拾光牌桌</b>
          <small>欢乐经典场</small>
        </div>
      </div>

      <span class="room-chip">
        <span class="room-label">房号</span>
        <b class="code tabular">{{ roomCode }}</b>
      </span>

      <button v-if="roomCode" class="hud-btn" type="button" @click="emit('copyInvite')">
        <WzIcon name="copy" :size="13" />
        <span>邀请</span>
      </button>
    </div>

    <div class="hud-right">
      <span class="conn" :class="{ live: connected }">
        <i aria-hidden="true"></i>
        {{ connected ? '已连接' : '重连中' }}
      </span>

      <span class="field-chip tabular">底注 {{ baseScore }}</span>
      <WzCoinBadge :value="coin" compact />
      <span v-if="practice" class="field-chip practice">练习桌 · 不消耗蛙币</span>

      <button
        v-if="phase === 'SETTLE' && resultHidden"
        class="hud-btn accent"
        type="button"
        @click="emit('showResult')"
      >
        查看结算
      </button>
      <button
        v-if="phase === 'SETTLE' && hasServerSeed"
        class="hud-btn accent"
        type="button"
        @click="emit('showVerify')"
      >
        一键验牌
      </button>
      <button class="hud-btn" type="button" @click="emit('toggleSound')">
        <WzIcon :name="soundMuted ? 'volume-x' : 'volume'" :size="14" />
        <span>{{ soundMuted ? '静音' : '音效' }}</span>
      </button>
      <button class="hud-btn" type="button" @click="emit('toggleCounter')">
        <WzIcon name="cards" :size="14" />
        <span>记牌器</span>
      </button>
      <button class="hud-btn danger" type="button" @click="emit('leave')">
        <WzIcon name="logout" :size="14" />
        <span>离开</span>
      </button>
    </div>
  </header>
</template>

<style scoped>
.hud {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 10px 18px;
  border-radius: 18px;
  border: 1px solid rgba(245, 196, 105, 0.14);
  background: linear-gradient(180deg, rgba(22, 16, 14, 0.86), rgba(11, 15, 21, 0.88));
  backdrop-filter: blur(16px);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.05), 0 8px 24px rgba(0, 0, 0, 0.35);
}

.hud-left,
.hud-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.brand {
  display: flex;
  align-items: center;
  gap: 9px;
}

.brand-mark {
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  border-radius: 8px;
  border: 1px solid var(--border-gold);
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold-deep));
  color: var(--text-ink);
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.15;
}

.brand-text b {
  font-size: 13.5px;
  font-weight: 700;
}

.brand-text small {
  color: var(--text-muted);
  font-size: 10.5px;
}

.room-chip,
.field-chip,
.conn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 28px;
  padding: 0 10px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-secondary);
  font-size: 12px;
  white-space: nowrap;
}

.room-label {
  color: var(--text-muted);
}

.code {
  color: var(--accent-gold-hi);
  letter-spacing: 0.08em;
}

.conn i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--accent-warn);
}

.conn.live {
  border-color: var(--border-win);
  color: var(--accent-win);
}

.conn.live i {
  background: var(--accent-win);
}

.field-chip.practice {
  border-color: rgba(91, 184, 255, 0.35);
  color: #9dd4ff;
}

.hud-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 28px;
  padding: 0 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: border-color var(--dur-fast) ease, color var(--dur-fast) ease, background var(--dur-fast) ease;
}

.hud-btn:hover {
  border-color: var(--border-strong);
  color: var(--text-primary);
}

.hud-btn.accent {
  border-color: var(--border-gold);
  background: rgba(245, 196, 105, 0.14);
  color: var(--accent-gold-hi);
}

.hud-btn.danger:hover {
  border-color: var(--border-loss);
  color: #ff9ba4;
  background: var(--accent-loss-soft);
}
</style>
