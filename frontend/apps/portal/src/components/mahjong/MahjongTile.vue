<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{
    code: string
    size?: 'hand' | 'river' | 'meld' | 'tiny'
    interactive?: boolean
    selected?: boolean
    drawn?: boolean
    highlighted?: boolean
    latest?: boolean
    disabled?: boolean
  }>(),
  {
    size: 'hand',
    interactive: false,
    selected: false,
    drawn: false,
    highlighted: false,
    latest: false,
    disabled: false
  }
)

const emit = defineEmits<{
  click: []
  hover: [code: string | null]
}>()

const CN_NUMS = ['一', '二', '三', '四', '五', '六', '七', '八', '九']
const SUIT_NAME: Record<string, string> = { W: '万', T: '条', B: '筒' }

const GREEN = '#146d47'
const BLUE = '#1a5ca3'
const RED = '#c82333'

const suit = computed(() => (props.code === 'BACK' ? 'BACK' : props.code.charAt(0)))
const rank = computed(() => (props.code === 'BACK' ? 0 : Number(props.code.slice(1))))
const isBack = computed(() => props.code === 'BACK')
const ariaTitle = computed(() => {
  if (isBack.value) return '暗牌'
  const r = CN_NUMS[rank.value - 1] ?? String(rank.value)
  return r + (SUIT_NAME[suit.value] ?? suit.value)
})

interface CirclePip {
  cx: number
  cy: number
  r: number
  color: string
}

interface BambooPip {
  x: number
  y: number
  w: number
  h: number
  color: string
  rot?: number
}

const circlePips = computed<CirclePip[]>(() => {
  if (suit.value !== 'B') return []
  switch (rank.value) {
    case 2:
      return [
        { cx: 30, cy: 23, r: 11.5, color: GREEN },
        { cx: 30, cy: 57, r: 11.5, color: BLUE }
      ]
    case 3:
      return [
        { cx: 17, cy: 19, r: 9.5, color: GREEN },
        { cx: 30, cy: 40, r: 9.5, color: RED },
        { cx: 43, cy: 61, r: 9.5, color: BLUE }
      ]
    case 4:
      return [
        { cx: 18, cy: 23, r: 10, color: BLUE },
        { cx: 42, cy: 23, r: 10, color: GREEN },
        { cx: 18, cy: 57, r: 10, color: GREEN },
        { cx: 42, cy: 57, r: 10, color: BLUE }
      ]
    case 5:
      return [
        { cx: 16, cy: 19, r: 8.5, color: BLUE },
        { cx: 44, cy: 19, r: 8.5, color: GREEN },
        { cx: 30, cy: 40, r: 8.5, color: RED },
        { cx: 16, cy: 61, r: 8.5, color: GREEN },
        { cx: 44, cy: 61, r: 8.5, color: BLUE }
      ]
    case 6:
      return [
        { cx: 19, cy: 17, r: 8.5, color: GREEN },
        { cx: 41, cy: 17, r: 8.5, color: GREEN },
        { cx: 19, cy: 41, r: 8.5, color: RED },
        { cx: 41, cy: 41, r: 8.5, color: RED },
        { cx: 19, cy: 62, r: 8.5, color: RED },
        { cx: 41, cy: 62, r: 8.5, color: RED }
      ]
    case 7:
      return [
        { cx: 15, cy: 15, r: 7.2, color: GREEN },
        { cx: 30, cy: 21, r: 7.2, color: GREEN },
        { cx: 45, cy: 27, r: 7.2, color: GREEN },
        { cx: 19, cy: 45, r: 7.5, color: RED },
        { cx: 41, cy: 45, r: 7.5, color: RED },
        { cx: 19, cy: 64, r: 7.5, color: RED },
        { cx: 41, cy: 64, r: 7.5, color: RED }
      ]
    case 8:
      return [
        { cx: 19, cy: 14, r: 7.4, color: BLUE },
        { cx: 41, cy: 14, r: 7.4, color: BLUE },
        { cx: 19, cy: 31, r: 7.4, color: BLUE },
        { cx: 41, cy: 31, r: 7.4, color: BLUE },
        { cx: 19, cy: 49, r: 7.4, color: BLUE },
        { cx: 41, cy: 49, r: 7.4, color: BLUE },
        { cx: 19, cy: 66, r: 7.4, color: BLUE },
        { cx: 41, cy: 66, r: 7.4, color: BLUE }
      ]
    case 9:
      return [
        { cx: 14, cy: 16, r: 6.8, color: GREEN },
        { cx: 30, cy: 16, r: 6.8, color: GREEN },
        { cx: 46, cy: 16, r: 6.8, color: GREEN },
        { cx: 14, cy: 40, r: 6.8, color: RED },
        { cx: 30, cy: 40, r: 6.8, color: RED },
        { cx: 46, cy: 40, r: 6.8, color: RED },
        { cx: 14, cy: 64, r: 6.8, color: BLUE },
        { cx: 30, cy: 64, r: 6.8, color: BLUE },
        { cx: 46, cy: 64, r: 6.8, color: BLUE }
      ]
    default:
      return []
  }
})

const bambooPips = computed<BambooPip[]>(() => {
  if (suit.value !== 'T') return []
  switch (rank.value) {
    case 2:
      return [
        { x: 26, y: 12, w: 8, h: 25, color: GREEN },
        { x: 26, y: 43, w: 8, h: 25, color: BLUE }
      ]
    case 3:
      return [
        { x: 26, y: 12, w: 7.5, h: 24, color: GREEN },
        { x: 14, y: 43, w: 7.5, h: 24, color: GREEN },
        { x: 38.5, y: 43, w: 7.5, h: 24, color: GREEN }
      ]
    case 4:
      return [
        { x: 14, y: 12, w: 7.5, h: 24, color: BLUE },
        { x: 38.5, y: 12, w: 7.5, h: 24, color: GREEN },
        { x: 14, y: 43, w: 7.5, h: 24, color: GREEN },
        { x: 38.5, y: 43, w: 7.5, h: 24, color: BLUE }
      ]
    case 5:
      return [
        { x: 11, y: 12, w: 7, h: 23, color: GREEN },
        { x: 42, y: 12, w: 7, h: 23, color: BLUE },
        { x: 26.5, y: 28.5, w: 7, h: 23, color: RED },
        { x: 11, y: 44, w: 7, h: 23, color: BLUE },
        { x: 42, y: 44, w: 7, h: 23, color: GREEN }
      ]
    case 6:
      return [
        { x: 11, y: 12, w: 7, h: 24, color: GREEN },
        { x: 26.5, y: 12, w: 7, h: 24, color: GREEN },
        { x: 42, y: 12, w: 7, h: 24, color: GREEN },
        { x: 11, y: 44, w: 7, h: 24, color: GREEN },
        { x: 26.5, y: 44, w: 7, h: 24, color: GREEN },
        { x: 42, y: 44, w: 7, h: 24, color: GREEN }
      ]
    case 7:
      return [
        { x: 26.5, y: 8, w: 6.8, h: 19, color: RED },
        { x: 11, y: 31, w: 6.8, h: 19, color: GREEN },
        { x: 26.5, y: 31, w: 6.8, h: 19, color: GREEN },
        { x: 42, y: 31, w: 6.8, h: 19, color: GREEN },
        { x: 11, y: 53, w: 6.8, h: 19, color: GREEN },
        { x: 26.5, y: 53, w: 6.8, h: 19, color: GREEN },
        { x: 42, y: 53, w: 6.8, h: 19, color: GREEN }
      ]
    case 8:
      return [
        { x: 10, y: 11, w: 6.6, h: 22, color: GREEN },
        { x: 21, y: 13, w: 6.6, h: 21, color: GREEN, rot: -26 },
        { x: 32.5, y: 13, w: 6.6, h: 21, color: GREEN, rot: 26 },
        { x: 43.4, y: 11, w: 6.6, h: 22, color: GREEN },
        { x: 10, y: 46, w: 6.6, h: 22, color: GREEN },
        { x: 21, y: 45, w: 6.6, h: 21, color: GREEN, rot: 26 },
        { x: 32.5, y: 45, w: 6.6, h: 21, color: GREEN, rot: -26 },
        { x: 43.4, y: 46, w: 6.6, h: 22, color: GREEN }
      ]
    case 9:
      return [
        { x: 11, y: 9, w: 6.5, h: 18, color: RED },
        { x: 26.7, y: 9, w: 6.5, h: 18, color: BLUE },
        { x: 42.5, y: 9, w: 6.5, h: 18, color: GREEN },
        { x: 11, y: 31, w: 6.5, h: 18, color: RED },
        { x: 26.7, y: 31, w: 6.5, h: 18, color: BLUE },
        { x: 42.5, y: 31, w: 6.5, h: 18, color: GREEN },
        { x: 11, y: 53, w: 6.5, h: 18, color: RED },
        { x: 26.7, y: 53, w: 6.5, h: 18, color: BLUE },
        { x: 42.5, y: 53, w: 6.5, h: 18, color: GREEN }
      ]
    default:
      return []
  }
})
</script>

<template>
  <button
    type="button"
    class="mj-tcard"
    :class="[
      `sz-${size}`,
      {
        back: isBack,
        interactive,
        selected,
        drawn,
        highlighted,
        latest
      }
    ]"
    :disabled="interactive ? disabled : false"
    :aria-label="ariaTitle"
    @click="interactive && !disabled && emit('click')"
    @mouseenter="!isBack && emit('hover', code)"
    @mouseleave="!isBack && emit('hover', null)"
  >
    <span v-if="latest" class="latest-arrow" aria-hidden="true">▼</span>
    <span v-if="drawn" class="drawn-pill" aria-hidden="true">新</span>

    <span v-if="isBack" class="tile-back-inner" aria-hidden="true"></span>

    <svg v-else class="tile-art" viewBox="0 0 60 80" aria-hidden="true">
      <!-- 万子 -->
      <template v-if="suit === 'W'">
        <text
          x="30"
          y="31"
          text-anchor="middle"
          font-size="24"
          font-weight="900"
          font-family="'KaiTi', 'STKaiti', 'Noto Serif SC', serif"
          fill="#151b22"
        >
          {{ CN_NUMS[rank - 1] ?? rank }}
        </text>
        <text
          x="30"
          y="64"
          text-anchor="middle"
          font-size="25"
          font-weight="900"
          font-family="'KaiTi', 'STKaiti', 'Noto Serif SC', serif"
          :fill="RED"
        >
          萬
        </text>
      </template>

      <!-- 一筒大饼图案 -->
      <template v-else-if="suit === 'B' && rank === 1">
        <circle cx="30" cy="40" r="22" :fill="GREEN" opacity="0.16" :stroke="GREEN" stroke-width="2.5" />
        <circle cx="30" cy="40" r="17" fill="none" :stroke="BLUE" stroke-width="2" stroke-dasharray="4 2.5" />
        <circle cx="30" cy="40" r="11" :fill="RED" />
        <circle cx="30" cy="40" r="6" fill="none" stroke="#fff6d6" stroke-width="2" />
        <circle cx="30" cy="40" r="2.6" fill="#fff6d6" />
      </template>

      <!-- 2-9 筒子 -->
      <template v-else-if="suit === 'B'">
        <g v-for="(p, idx) in circlePips" :key="idx">
          <circle :cx="p.cx" :cy="p.cy" :r="p.r" :fill="p.color" />
          <circle :cx="p.cx" :cy="p.cy" :r="p.r * 0.62" fill="none" stroke="#fffdf7" stroke-width="1.4" />
          <circle :cx="p.cx" :cy="p.cy" :r="p.r * 0.24" fill="#fffdf7" />
        </g>
      </template>

      <!-- 一条（幺鸡） -->
      <template v-else-if="suit === 'T' && rank === 1">
        <path d="M 16 60 Q 30 56 44 62" fill="none" :stroke="GREEN" stroke-width="3" stroke-linecap="round" />
        <ellipse cx="32" cy="42" rx="11" ry="13" :fill="GREEN" />
        <circle cx="25" cy="24" r="7" :fill="GREEN" />
        <polygon points="18,22 11,25 18,27" :fill="RED" />
        <circle cx="23.5" cy="23" r="1.6" fill="#fff" />
        <path d="M 38 40 L 49 28 L 43 44 L 49 48 L 36 52 Z" :fill="RED" opacity="0.88" />
        <path d="M 27 38 Q 34 39 36 48" fill="none" stroke="#f5f8ee" stroke-width="2" stroke-linecap="round" />
      </template>

      <!-- 2-9 条子 -->
      <template v-else-if="suit === 'T'">
        <g
          v-for="(b, idx) in bambooPips"
          :key="idx"
          :transform="b.rot ? `rotate(${b.rot}, ${b.x + b.w / 2}, ${b.y + b.h / 2})` : undefined"
        >
          <rect :x="b.x" :y="b.y" :width="b.w" :height="b.h" :rx="b.w * 0.45" :fill="b.color" />
          <rect :x="b.x + b.w * 0.34" :y="b.y + 2" :width="b.w * 0.32" :height="b.h - 4" rx="1" fill="#f7f9ef" opacity="0.5" />
          <line
            :x1="b.x - 1"
            :y1="b.y + b.h / 2"
            :x2="b.x + b.w + 1"
            :y2="b.y + b.h / 2"
            stroke="#fffff8"
            stroke-width="1.8"
          />
        </g>
      </template>
    </svg>
  </button>
</template>

<style scoped>
.mj-tcard {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 2px;
  border-radius: 8px;
  border: 1px solid rgba(28, 42, 34, 0.24);
  border-top: 4px solid #1d7851;
  background: linear-gradient(180deg, #fffffa 0%, #f5f5e9 68%, #e4e6d2 100%);
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.96),
    0 5px 0 #165b3d,
    0 8px 16px rgba(0, 0, 0, 0.44);
  user-select: none;
  cursor: default;
  flex: none;
  transition:
    transform 150ms cubic-bezier(0.2, 0.8, 0.2, 1),
    box-shadow 150ms ease,
    border-color 150ms ease;
}

.mj-tcard.sz-hand {
  width: 54px;
  height: 76px;
  border-radius: 9px;
}

.mj-tcard.sz-river {
  width: 34px;
  height: 46px;
  border-radius: 6px;
  border-top-width: 3px;
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.92),
    0 3px 0 #165b3d,
    0 4px 10px rgba(0, 0, 0, 0.36);
}

.mj-tcard.sz-meld {
  width: 32px;
  height: 44px;
  border-radius: 6px;
  border-top-width: 3px;
  box-shadow: 0 3px 0 #165b3d, 0 4px 8px rgba(0, 0, 0, 0.32);
}

.mj-tcard.sz-tiny {
  width: 28px;
  height: 38px;
  border-radius: 5px;
  border-top-width: 2px;
  box-shadow: 0 2px 0 #165b3d, 0 3px 6px rgba(0, 0, 0, 0.3);
}

.mj-tcard.back {
  border-color: rgba(245, 196, 105, 0.28);
  border-top-color: #299465;
  background: linear-gradient(180deg, #1b7d53 0%, #115236 100%);
  box-shadow: 0 3px 0 #093020, 0 4px 8px rgba(0, 0, 0, 0.38);
}

.tile-back-inner {
  width: 74%;
  height: 74%;
  border-radius: 3px;
  border: 1px solid rgba(255, 255, 255, 0.22);
  background: radial-gradient(circle, rgba(255, 255, 255, 0.12), transparent 72%);
}

.tile-art {
  width: 100%;
  height: 100%;
  display: block;
}

.mj-tcard.interactive {
  cursor: pointer;
}

.mj-tcard.interactive:hover:not(:disabled) {
  transform: translateY(-10px);
  box-shadow:
    inset 0 1px 0 #fff,
    0 6px 0 #165b3d,
    0 14px 24px rgba(0, 0, 0, 0.52),
    0 0 14px rgba(245, 196, 105, 0.32);
}

.mj-tcard.selected {
  transform: translateY(-20px);
  border-color: var(--accent-gold-hi);
  box-shadow:
    0 0 0 2.5px var(--accent-gold-hi),
    0 6px 0 #165b3d,
    0 18px 28px rgba(245, 196, 105, 0.48);
  z-index: 4;
}

.mj-tcard.drawn {
  margin-left: 14px;
  border-color: rgba(245, 196, 105, 0.72);
}

.mj-tcard.highlighted:not(.selected) {
  box-shadow:
    0 0 0 2.5px #4be8ff,
    0 4px 0 #165b3d,
    0 0 16px rgba(75, 232, 255, 0.55);
  z-index: 2;
}

.drawn-pill {
  position: absolute;
  top: -10px;
  right: -5px;
  z-index: 3;
  padding: 1px 5px;
  border-radius: 99px;
  background: var(--accent-gold-hi);
  color: var(--text-ink);
  font-size: 9px;
  font-weight: 800;
  box-shadow: 0 2px 6px rgba(0, 0, 0, 0.45);
}

.latest-arrow {
  position: absolute;
  top: -14px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 5;
  color: var(--accent-gold-hi);
  font-size: 11px;
  line-height: 1;
  text-shadow: 0 2px 6px rgba(0, 0, 0, 0.9), 0 0 8px rgba(245, 196, 105, 0.8);
  animation: mj-bounce 900ms ease-in-out infinite;
  pointer-events: none;
}

@keyframes mj-bounce {
  0%, 100% { transform: translate(-50%, 0); }
  50% { transform: translate(-50%, -3px); }
}

@media (max-height: 820px) and (min-width: 721px) {
  .mj-tcard.sz-hand {
    width: 48px;
    height: 68px;
  }

  .mj-tcard.sz-river {
    width: 30px;
    height: 40px;
  }

  .mj-tcard.sz-meld {
    width: 28px;
    height: 38px;
  }
}

@media (max-width: 720px) {
  .mj-tcard.sz-hand {
    width: 42px;
    height: 58px;
  }

  .mj-tcard.sz-river {
    width: 27px;
    height: 36px;
  }

  .mj-tcard.sz-meld {
    width: 26px;
    height: 35px;
  }
}
</style>
