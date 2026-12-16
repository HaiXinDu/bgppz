<script setup lang="ts">
import { cast } from '../ambience'
import { computed } from 'vue'
import WzNaiwaSticker from '@wz/ui/components/WzNaiwaSticker.vue'
import { game, type SeatView } from '../game'
import { sfxChat, soundMuted } from '../sound'
import { isBotSeat, ringOffset } from '../utils/tableHelpers'

const props = defineProps<{
  seat: SeatView | null
  side: 'left' | 'right' | 'mine'
  acting: boolean
  remaining: number
  role: '地主' | '农民' | ''
  bubble: string
  selfHandCount?: number
  isTrustee?: boolean
  settleDelta?: number | null
}>()

const actor = computed(() => props.role === '地主' ? 3 : props.seat?.seat ?? 0)
const active = computed(() => props.seat?.occupied ? game.stickers[props.seat.seat] : undefined)

function finishSticker() {
  if (props.seat) delete game.stickers[props.seat.seat]
}

const alarmLabel = computed(() => {
  if (props.side === 'mine' || !props.seat?.occupied) return ''
  if (props.seat.handSize === 1) return '报单!'
  if (props.seat.handSize === 2) return '报双!'
  return ''
})

const bubbleTone = computed(() => {
  const b = props.bubble
  if (!b) return ''
  if (b === '不出' || b === '不叫') return 'pass'
  if (b.startsWith('叫 ')) return 'bid'
  if ([...b].length <= 2) return 'emoji'
  return ''
})
</script>

<template>
  <div
    :class="[
      side === 'mine' ? 'self-seat mine' : `player seat opponent ${side}`,
      {
        acting,
        'is-landlord': role === '地主',
        'long-play': (game.view?.lastPlay.length ?? 0) > 4,
        'wide-play': (game.view?.lastPlay.length ?? 0) > 8,
        'low-cards': side !== 'mine' && !!seat?.occupied && seat.handSize > 0 && seat.handSize <= 3
      }
    ]"
  >
    <div class="avatar-wrap" :title="seat?.occupied ? cast[actor] : undefined" :class="{ small: side === 'mine' }">
      <svg v-if="role === '地主'" class="crown-badge" width="30" height="20" viewBox="0 0 30 20" aria-hidden="true">
        <path fill="#ffcf6a" stroke="#79451c" d="M4 16 1 4l8 5 6-8 6 8 8-5-3 12Z"/>
        <path fill="#b4331d" d="m15 6 3 4-3 4-3-4z"/>
        <path stroke="#ffe9b1" stroke-width="2" d="M4 18h22"/>
      </svg>
      <svg class="timer-ring" viewBox="0 0 64 64" aria-hidden="true">
        <circle class="ring-bg" cx="32" cy="32" r="29" />
        <circle
          class="ring-fg"
          :class="{ urgent: remaining <= 5 }"
          cx="32"
          cy="32"
          r="29"
          :style="{ strokeDashoffset: ringOffset(acting, remaining) }"
        />
      </svg>
      <span class="avatar" aria-hidden="true">
        <i v-if="seat?.occupied" class="portrait" :data-actor="actor" :class="{
          cheer: (settleDelta ?? 0) > 0,
          worried: (settleDelta ?? 0) < 0 || (!!alarmLabel && settleDelta == null)
        }"></i>
        <template v-else>空</template>
      </span>
      <span v-if="role" class="role" :class="{ landlord: role === '地主' }">{{ role }}</span>
      <transition name="sticker">
        <WzNaiwaSticker v-if="active" :key="active.sequence" :sticker="active.sticker"
          :muted="soundMuted || !game.stickerSound" @like="sfxChat" @end="finishSticker" />
      </transition>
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
        <span>{{ seat?.handSize ?? 0 }} 张</span>
        <span v-if="alarmLabel" class="alarm-badge">{{ alarmLabel }}</span>
      </div>
    </div>

    <transition name="fade">
      <span
        v-if="bubble"
        class="bubble"
        :class="[{ 'self-bubble': side === 'mine' }, bubbleTone ? `is-${bubbleTone}` : '']"
      >
        {{ bubble }}
      </span>
    </transition>

    <transition name="delta-pop">
      <span
        v-if="settleDelta !== null && settleDelta !== undefined && settleDelta !== 0"
        class="delta-float tabular"
        :class="settleDelta > 0 ? 'plus' : 'minus'"
      >
        {{ settleDelta > 0 ? '+' : '' }}{{ settleDelta }}
      </span>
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
  align-self: center;
  justify-self: center;
  min-width: 0;
  width: 100%;
  max-width: 156px;
  gap: 12px;
  padding: 12px 8px;
  border-radius: 22px;
  border: 1px solid #d3e4c549;
  background: linear-gradient(175deg, #082c2dc9, #051f20f2);
  box-shadow: inset 0 1px #fff0cb26, 0 10px 22px #00131042;
  text-align: center;
  transition: border-color var(--dur-fast) ease, box-shadow var(--dur-fast) ease, background var(--dur-fast) ease;
}

.player.left {
  grid-area: left;
}
.player.right {
  grid-area: right;
}
.self-seat {
  grid-area: self;
  flex-direction: row;
  text-align: left;
  max-width: none;
  padding: 12px 8px;
}

.is-landlord {
  border-color: rgba(245, 196, 105, 0.34);
  background: radial-gradient(circle at 50% 0%, rgba(245, 196, 105, 0.12), rgba(14, 24, 18, 0.62));
}

.acting {
  border-color: rgba(245, 196, 105, 0.78);
  background: radial-gradient(circle at 50% 25%, rgba(245, 196, 105, 0.18), rgba(14, 34, 24, 0.78));
  box-shadow: 0 0 34px rgba(245, 196, 105, 0.3), inset 0 0 18px rgba(245, 196, 105, 0.1);
}

.low-cards:not(.acting) {
  border-color: rgba(255, 93, 108, 0.58);
  animation: wz-urgent-pulse 1.5s infinite;
}

.low-cards .p-count {
  color: #ff9ba4;
  font-weight: 700;
}

.avatar-wrap {
  position: relative;
  width: 90px;
  height: 90px;
  display: grid;
  place-items: center;
  flex: none;
}

.avatar-wrap.small {
  width: 64px;
  height: 64px;
}

.crown-badge {
  position: absolute;
  top: -12px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 3;
  font-size: 16px;
  line-height: 1;
  filter: drop-shadow(0 2px 6px rgba(245, 196, 105, 0.65));
  animation: crown-drop 420ms cubic-bezier(0.18, 0.89, 0.32, 1.28) both;
}

@keyframes crown-drop {
  0% {
    opacity: 0;
    transform: translate(-50%, -14px) scale(1.4);
  }
  100% {
    opacity: 1;
    transform: translate(-50%, 0) scale(1);
  }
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
  stroke-width: 3.2;
  stroke-linecap: round;
  stroke-dasharray: 182.2;
  filter: drop-shadow(0 0 6px rgba(245, 196, 105, 0.55));
  transition: stroke-dashoffset 450ms linear, stroke 150ms ease;
}

.ring-fg.urgent {
  stroke: var(--accent-loss);
  filter: drop-shadow(0 0 8px rgba(255, 93, 108, 0.7));
}

.avatar {
  width: 83%;
  height: 83%;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1.5px solid rgba(255, 255, 255, 0.18);
  background: linear-gradient(145deg, #1b382c, #0a1712);
  color: var(--text-primary);
  font-size: 16px;
  font-weight: 800;
}

.avatar { overflow:hidden; }
.acting .portrait { filter:brightness(1.12); }
@media (min-width: 861px) and (min-height: 761px) {
  .player .avatar-wrap { width:122px; height:122px; }
  .player .avatar { border-radius: 42% 42% 36% 36%; }
  .player .p-count { font-size:17px; }
}
.role {
  position: absolute;
  bottom: -4px;
  padding: 1px 8px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-win);
  background: #115544;
  color: #c7ffdf;
  font-size: 12px;
  font-weight: 800;
}

.role.landlord {
  border-color: var(--accent-gold-hi);
  background: linear-gradient(180deg, #cd4420, #972411);
  color: #fff0b9;
  box-shadow: 0 2px 8px rgba(245, 196, 105, 0.4);
}

.p-meta {
  max-width: 100%;
  min-width: 0;
}

.p-name {
  margin: 0;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  font-size: 15px;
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
  white-space: nowrap;
  font-weight: 700;
  gap: 5px;
  margin: 0;
  color: var(--text-secondary);
  font-size: 14px;
}

.alarm-badge {
  padding: 1px 6px;
  border-radius: 999px;
  background: linear-gradient(90deg, #ff4d5e, #d92638);
  color: #fff;
  font-size: 10px;
  font-weight: 800;
  box-shadow: 0 0 10px rgba(255, 77, 94, 0.65);
  animation: wz-pulse-dot 1s infinite;
}

.back-stack {
  display: inline-flex;
  gap: 2px;
}

.back-stack i {
  width: 7px;
  height: 11px;
  border-radius: 2px;
  background: linear-gradient(160deg, #ffe3a3, #c8913a);
  opacity: 0.8;
}

.naiwa-sticker {
  position: absolute;
  z-index: 4;
  aspect-ratio: 1;
}
.mine .naiwa-sticker {
  left: var(--seat-width);
  bottom: calc(100% + 24px);
  width: clamp(72px, 12vh, 112px);
}
.sticker-leave-active { transition: opacity 150ms ease, transform 150ms ease; }
.sticker-leave-to { opacity: 0; transform: scale(.8); }

/* 牌桌两侧空间不足时，在头像内播放，保留倒计时环和身份标签。 */
.opponent:has(.naiwa-sticker) .portrait { visibility: var(--portrait-visibility, hidden); }
.opponent .role { z-index: 1; }
.opponent .naiwa-sticker {
  inset: var(--sticker-inset, 9%);
  width: var(--sticker-width, 82%);
  z-index: 0;
  border-radius: var(--sticker-radius, 50%);
  overflow: hidden;
}
.left { --beside: 0 auto auto calc(50% + 84px); }
.right { --beside: 0 calc(50% + 84px) auto auto; }
@media (min-width: 861px) and (max-width: 1149px) and (min-height: 561px) {
  .opponent:not(.long-play) {
    --portrait-visibility: visible;
    --sticker-radius: 0;
    --sticker-inset: var(--beside);
    --sticker-width: clamp(84px, 9vw, 134px);
  }
}
@media (min-width: 1150px) and (min-height: 561px) {
  .opponent:not(.wide-play) {
    --portrait-visibility: visible;
    --sticker-radius: 0;
    --sticker-inset: var(--beside);
    --sticker-width: clamp(84px, 9vw, 134px);
  }
}
@media (max-width: 860px) {
  .mine .naiwa-sticker { left: -36px; bottom: calc(100% + 3px); width: clamp(48px, 15vw, 76px); }
}
@media (max-width: 860px) and (min-height: 830px) {
  .left { --below: calc(100% + 10px) auto auto -6px; }
  .right { --below: calc(100% + 10px) -48px auto auto; }
  .opponent:not(.long-play) {
    --portrait-visibility: visible;
    --sticker-radius: 0;
    --sticker-inset: var(--below);
    --sticker-width: clamp(56px, 16vw, 96px);
  }
}
@media (min-width: 620px) and (max-height: 560px) {
  .mine .naiwa-sticker { left: 46px; bottom: calc(100% + 4px); width: min(11vh, 54px); }
}

.bubble {
  position: absolute;
  top: -14px;
  z-index: 6;
  max-width: 176px;
  padding: 5px 12px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-gold);
  background: rgba(17, 26, 22, 0.96);
  color: var(--accent-gold-hi);
  font-size: 12px;
  font-weight: 700;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  box-shadow: 0 6px 18px rgba(0, 0, 0, 0.45);
}

.bubble.is-pass {
  border-color: rgba(255, 255, 255, 0.16);
  background: rgba(15, 22, 26, 0.9);
  color: var(--text-secondary);
}

.bubble.is-bid {
  border-color: var(--accent-gold-hi);
  background: linear-gradient(180deg, rgba(64, 42, 12, 0.96), rgba(30, 20, 8, 0.96));
  color: #fff0c2;
  box-shadow: 0 0 18px rgba(245, 196, 105, 0.35);
}

.bubble.is-emoji {
  padding: 4px 10px;
  font-size: 20px;
  line-height: 1.1;
}

.self-bubble {
  top: -28px;
  left: 14px;
}

.delta-float {
  position: absolute;
  right: 12px;
  top: 10px;
  z-index: 8;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 13px;
  font-weight: 900;
  pointer-events: none;
  animation: delta-rise 500ms cubic-bezier(0.2, 0.85, 0.25, 1.2) both;
}

.delta-float.plus {
  background: rgba(46, 229, 157, 0.18);
  border: 1px solid rgba(46, 229, 157, 0.55);
  color: #7ef0b4;
}

.delta-float.minus {
  background: rgba(255, 93, 108, 0.18);
  border: 1px solid rgba(255, 93, 108, 0.55);
  color: #ff9ba4;
}

@keyframes delta-rise {
  0% {
    opacity: 0;
    transform: translateY(10px) scale(0.8);
  }
  100% {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 180ms ease, transform 180ms ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
  transform: translateY(4px) scale(0.94);
}

.delta-pop-enter-active,
.delta-pop-leave-active {
  transition: opacity 220ms ease;
}
.delta-pop-enter-from,
.delta-pop-leave-to {
  opacity: 0;
}

@media (min-width: 861px) and (max-height: 760px) {
  .player { padding: 7px; gap: 7px; }
  .avatar-wrap { width: 76px; height: 76px; }
}
@media (max-width: 860px) {
  .player, .self-seat {
    flex-direction: row;
    justify-content: center;
    gap: 7px;
    padding: 8px 5px;
    max-width: 242px;
    border-radius: 14px;
    text-align: left;
  }
  .avatar-wrap { width: clamp(48px, 14vw, 64px); height: auto; aspect-ratio: 1; }
  .crown-badge { width: 20px; top: -9px; }
  .role { font-size: 10px; padding: 0 5px; }
  .p-name, .p-count { font-size: 12px; }
  .p-score { margin: 0; font-size: 11px; }
  .back-stack { display: none; }
  .self-seat { max-width: 290px; padding: 2px 8px; }
  .self-seat .avatar-wrap { display: flex; width: auto; height: 30px; aspect-ratio: auto; gap: 4px; }
  .self-seat .crown-badge { display: none; }
  .self-seat .role { position: static; white-space: nowrap; font-size: 11px; }
  .self-seat .avatar { flex: none; width: 26px; height: 26px; }
  .self-seat .timer-ring { width: 30px; left: -2px; }
  .self-seat .p-meta { display: flex; gap: 7px; align-items: center; }
  .self-seat .p-name { max-width: 90px; }
  .self-seat .p-score { white-space: nowrap; }
}
@media (max-width: 375px) {
  .player { gap: 4px; }
  .alarm-badge { padding: 0 3px; }
}
@media (max-width: 540px) and (max-height: 740px) {
  .player { padding: 5px; }
  .player .p-meta { line-height: 1.18; }
  .player .avatar-wrap { width: 44px; }
  .self-seat { padding: 0 6px; }
  .bubble { top: 1px; max-width: 100%; }
}
</style>
