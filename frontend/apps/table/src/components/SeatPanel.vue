<script setup lang="ts">
import type { SeatView } from '../game'
import { isBotSeat, ringOffset } from '../utils/tableHelpers'

defineProps<{
  seat: SeatView | null
  side: 'left' | 'right' | 'mine'
  acting: boolean
  remaining: number
  role: '地主' | '农民' | ''
  bubble: string
  selfHandCount?: number
  isTrustee?: boolean
}>()
</script>

<template>
  <div
    :class="[
      side === 'mine' ? 'self-seat mine' : `player seat opponent ${side}`,
      { acting, 'low-cards': side !== 'mine' && !!seat?.occupied && seat.handSize > 0 && seat.handSize <= 3 }
    ]"
  >
    <div class="avatar-wrap" :class="{ small: side === 'mine' }">
      <svg class="timer-ring" viewBox="0 0 64 64" aria-hidden="true">
        <circle class="ring-bg" cx="32" cy="32" r="29" />
        <circle
          class="ring-fg"
          :class="{ urgent: remaining <= 3 }"
          cx="32"
          cy="32"
          r="29"
          :style="{ strokeDashoffset: ringOffset(acting, remaining) }"
        />
      </svg>
      <span class="avatar">
        {{ side === 'mine' ? (seat?.nickname ?? '我').slice(0, 1) : seat?.occupied ? (seat.nickname ?? '?').slice(0, 1) : '空' }}
      </span>
      <span v-if="role" class="role" :class="{ landlord: role === '地主' }">{{ role }}</span>
    </div>

    <div class="p-meta">
      <p class="p-name name">
        <template v-if="side === 'mine'">
          {{ seat?.nickname ?? '我' }}
          <span v-if="isTrustee" class="tiny">托管中</span>
        </template>
        <template v-else>
          {{ seat?.occupied ? seat.nickname : '等待入座' }}
          <span v-if="seat?.robot && seat?.occupied && !isBotSeat(seat)" class="tiny">托管</span>
          <span v-else-if="seat?.occupied && !seat.online" class="tiny">离线</span>
        </template>
      </p>
      <p class="p-score tabular">{{ seat?.score ?? 0 }} <em>分</em></p>
      <div v-if="side === 'mine'" class="p-count tabular">剩 {{ selfHandCount ?? 0 }} 张</div>
      <div v-else class="p-count tabular">
        <span class="back-stack"><i v-for="n in Math.min(seat?.handSize ?? 0, 3)" :key="n"></i></span>
        {{ seat?.handSize ?? 0 }} 张
      </div>
    </div>

    <transition name="fade">
      <span v-if="bubble" class="bubble" :class="{ 'self-bubble': side === 'mine' }">{{ bubble }}</span>
    </transition>
  </div>
</template>

<style scoped>
.player,
.self-seat {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 9px;
  padding: 16px 12px;
  border-radius: 22px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: radial-gradient(circle at 50% 0%, rgba(255, 255, 255, 0.04), rgba(5, 14, 10, 0.42));
  backdrop-filter: blur(6px);
  text-align: center;
  transition: border-color var(--dur-fast) ease, box-shadow var(--dur-fast) ease, background var(--dur-fast) ease;
}

.player.left { grid-area: left; }
.player.right { grid-area: right; }
.self-seat {
  grid-area: self;
  flex-direction: row;
  text-align: left;
  padding: 12px 14px;
}

.acting {
  border-color: rgba(245, 196, 105, 0.65);
  background: radial-gradient(circle at 50% 25%, rgba(245, 196, 105, 0.14), rgba(14, 34, 24, 0.72));
  box-shadow: 0 0 32px rgba(245, 196, 105, 0.25);
}

.low-cards:not(.acting) {
  border-color: rgba(255, 93, 108, 0.45);
  animation: wz-urgent-pulse 1.8s infinite;
}

.low-cards .p-count {
  color: #ff9ba4;
  font-weight: 700;
}

.avatar-wrap {
  position: relative;
  width: 64px;
  height: 64px;
  display: grid;
  place-items: center;
  flex: none;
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
}

.ring-bg {
  fill: none;
  stroke: rgba(255, 255, 255, 0.1);
  stroke-width: 3;
}

.ring-fg {
  fill: none;
  stroke: var(--accent-gold);
  stroke-width: 3;
  stroke-linecap: round;
  stroke-dasharray: 182.2;
  transition: stroke-dashoffset 450ms linear, stroke 150ms ease;
}

.ring-fg.urgent {
  stroke: var(--accent-loss);
}

.avatar {
  width: 44px;
  height: 44px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1px solid rgba(255, 255, 255, 0.16);
  background: linear-gradient(145deg, var(--bg-elevated), var(--bg-canvas));
  color: var(--text-primary);
  font-size: 16px;
  font-weight: 700;
}

.role {
  position: absolute;
  bottom: -4px;
  padding: 1px 7px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-win);
  background: #143d2f;
  color: var(--accent-win);
  font-size: 10px;
  font-weight: 700;
}

.role.landlord {
  border-color: var(--accent-gold);
  background: var(--accent-gold);
  color: var(--text-ink);
}

.p-meta {
  min-width: 0;
}

.p-name {
  margin: 0;
  font-size: 13px;
  font-weight: 700;
  color: var(--text-primary);
}

.tiny {
  margin-left: 4px;
  padding: 1px 5px;
  border-radius: 4px;
  background: rgba(255, 180, 84, 0.18);
  color: var(--accent-warn);
  font-size: 10px;
}

.p-score {
  margin: 2px 0;
  color: var(--accent-gold-hi);
  font-size: 12.5px;
  font-weight: 700;
}

.p-score em {
  font-style: normal;
  font-size: 10.5px;
  color: var(--text-muted);
}

.p-count {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  margin: 0;
  color: var(--text-secondary);
  font-size: 11.5px;
}

.back-stack {
  display: inline-flex;
  gap: 2px;
}

.back-stack i {
  width: 7px;
  height: 11px;
  border-radius: 2px;
  background: var(--accent-gold-hi);
  opacity: 0.7;
}

.bubble {
  position: absolute;
  top: -12px;
  z-index: 4;
  max-width: 170px;
  padding: 5px 10px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-gold);
  background: rgba(17, 24, 32, 0.96);
  color: var(--accent-gold-hi);
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  box-shadow: var(--shadow-sm);
}

.self-bubble {
  top: -28px;
  left: 14px;
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 180ms ease, transform 180ms ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
  transform: translateY(4px);
}

@media (max-width: 860px) {
  .self-seat {
    display: none;
  }
}
</style>
