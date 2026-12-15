<script setup lang="ts">
import { computed, ref } from 'vue'
import type { TrendPoint } from '../../api'
import { formatNumber, shortDate } from '../../utils/format'

const props = withDefaults(
  defineProps<{
    points: TrendPoint[]
    days: number
    loading?: boolean
  }>(),
  {
    loading: false
  }
)

const emit = defineEmits<{
  'update:days': [days: number]
}>()

const ranges = [7, 14, 30]
const hoveredIdx = ref<number | null>(null)

const W = 720
const H = 220
const PAD_L = 44
const PAD_R = 40
const PAD_T = 18
const PAD_B = 30
const PLOT_W = W - PAD_L - PAD_R
const PLOT_H = H - PAD_T - PAD_B

const maxHands = computed(() => {
  const m = Math.max(0, ...props.points.map((p) => p.hands))
  if (m <= 4) return 4
  const step = Math.pow(10, Math.floor(Math.log10(m)))
  return Math.ceil(m / step) * step
})

function hitRate(p: TrendPoint): number {
  if (!p.sessions) return 0
  return Math.min(100, (p.synthetic / p.sessions) * 100)
}

const yTicks = computed(() => {
  const max = maxHands.value
  return [0, 0.25, 0.5, 0.75, 1].map((ratio) => ({
    y: PAD_T + PLOT_H * (1 - ratio),
    hands: Math.round(max * ratio),
    pct: `${Math.round(ratio * 100)}%`
  }))
})

const bars = computed(() => {
  const n = props.points.length
  if (!n) return []
  const slot = PLOT_W / n
  const barW = Math.max(6, Math.min(34, slot * 0.54))
  return props.points.map((point, idx) => {
    const cx = PAD_L + slot * (idx + 0.5)
    const h = point.hands > 0 ? Math.max(3, (point.hands / maxHands.value) * PLOT_H) : 0
    const rate = hitRate(point)
    const lineY = PAD_T + PLOT_H * (1 - rate / 100)
    return {
      point,
      idx,
      cx,
      x: cx - barW / 2,
      slotX: PAD_L + slot * idx,
      slotW: slot,
      barW,
      y: PAD_T + PLOT_H - h,
      h,
      rate,
      lineY,
      showLabel: n <= 10 || idx === 0 || idx === n - 1 || idx % Math.ceil(n / 7) === 0
    }
  })
})

const linePath = computed(() => {
  if (!bars.value.length) return ''
  return bars.value
    .map((b, i) => `${i === 0 ? 'M' : 'L'} ${b.cx.toFixed(1)} ${b.lineY.toFixed(1)}`)
    .join(' ')
})

const hovered = computed(() => (hoveredIdx.value !== null ? bars.value[hoveredIdx.value] ?? null : null))
</script>

<template>
  <section class="card trend-card">
    <header class="card-head">
      <div>
        <h3>对局规模与策略命中率趋势</h3>
        <p class="card-sub">柱状为每日总对局数，折线为策略命中席次占比</p>
      </div>
      <div class="trend-controls">
        <div class="legend">
          <span><i class="swatch gold"></i>对局数</span>
          <span><i class="swatch win"></i>命中率 %</span>
        </div>
        <div class="seg-tabs" role="tablist" aria-label="时间跨度">
          <button
            v-for="r in ranges"
            :key="r"
            type="button"
            class="seg-tab"
            :class="{ on: days === r }"
            @click="emit('update:days', r)"
          >
            {{ r }} 天
          </button>
        </div>
      </div>
    </header>

    <div v-if="loading && !points.length" class="skeleton chart-skeleton"></div>

    <div v-else-if="points.length" class="chart-wrap" @mouseleave="hoveredIdx = null">
      <svg :viewBox="`0 0 ${W} ${H}`" class="chart-svg" role="img" aria-label="对局趋势图">
        <defs>
          <linearGradient id="wzBarGold" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stop-color="#f6dc9e" />
            <stop offset="55%" stop-color="#e2b566" />
            <stop offset="100%" stop-color="#9e7232" stop-opacity="0.82" />
          </linearGradient>
        </defs>

        <!-- Horizontal grid + dual axis labels -->
        <g v-for="t in yTicks" :key="t.y">
          <line
            :x1="PAD_L"
            :x2="W - PAD_R"
            :y1="t.y"
            :y2="t.y"
            stroke="rgba(255,255,255,0.06)"
            stroke-dasharray="3 3"
          />
          <text :x="PAD_L - 8" :y="t.y + 3.5" text-anchor="end" class="axis-txt">
            {{ formatNumber(t.hands) }}
          </text>
          <text :x="W - PAD_R + 8" :y="t.y + 3.5" text-anchor="start" class="axis-txt right">
            {{ t.pct }}
          </text>
        </g>

        <!-- Hover column band -->
        <rect
          v-if="hovered"
          :x="hovered.slotX"
          :y="PAD_T"
          :width="hovered.slotW"
          :height="PLOT_H"
          fill="rgba(226, 181, 102, 0.06)"
          rx="4"
        />

        <!-- Hands bars -->
        <g v-for="b in bars" :key="b.point.date">
          <rect
            v-if="b.h > 0"
            :x="b.x"
            :y="b.y"
            :width="b.barW"
            :height="b.h"
            rx="4"
            fill="url(#wzBarGold)"
            :opacity="hoveredIdx === null || hoveredIdx === b.idx ? 0.94 : 0.45"
          />
          <text v-if="b.showLabel" :x="b.cx" :y="H - 8" text-anchor="middle" class="axis-txt">
            {{ shortDate(b.point.date) }}
          </text>
        </g>

        <!-- Hit rate polyline -->
        <path
          v-if="linePath"
          :d="linePath"
          fill="none"
          stroke="#34d399"
          stroke-width="2"
          stroke-linecap="round"
          stroke-linejoin="round"
        />

        <!-- Hit rate dots -->
        <circle
          v-for="b in bars"
          :key="`dot-${b.point.date}`"
          :cx="b.cx"
          :cy="b.lineY"
          :r="hoveredIdx === b.idx ? 4.5 : 2.8"
          fill="#0d1015"
          stroke="#34d399"
          stroke-width="2"
        />

        <!-- Invisible hover hitboxes -->
        <rect
          v-for="b in bars"
          :key="`hit-${b.point.date}`"
          :x="b.slotX"
          :y="PAD_T"
          :width="b.slotW"
          :height="PLOT_H + PAD_B"
          fill="transparent"
          class="hit-zone"
          @mouseenter="hoveredIdx = b.idx"
        />
      </svg>

      <div
        v-if="hovered"
        class="chart-tooltip tabular"
        :style="{
          left: `${Math.min(72, Math.max(8, (hovered.cx / W) * 100 - 12))}%`
        }"
      >
        <div class="tt-date">{{ hovered.point.date }}</div>
        <div class="tt-row"><span>对局数</span><strong>{{ formatNumber(hovered.point.hands) }}</strong></div>
        <div class="tt-row"><span>策略命中</span><strong class="txt-win">{{ formatNumber(hovered.point.synthetic) }} 席 ({{ hovered.rate.toFixed(1) }}%)</strong></div>
        <div class="tt-row"><span>总席次 / 出牌</span><strong>{{ formatNumber(hovered.point.sessions) }} / {{ formatNumber(hovered.point.plays) }}</strong></div>
      </div>
    </div>

    <p v-else class="empty">暂无趋势数据</p>
  </section>
</template>

<style scoped>
.trend-controls {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
}

.legend {
  display: inline-flex;
  align-items: center;
  gap: 12px;
  font-size: 11.5px;
  color: var(--text-muted);
}

.legend span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.swatch {
  width: 8px;
  height: 8px;
  border-radius: 999px;
  display: inline-block;
}

.swatch.gold { background: var(--accent-gold); }
.swatch.win { background: var(--accent-win); }

.chart-skeleton {
  height: 220px;
}

.chart-wrap {
  position: relative;
  width: 100%;
}

.chart-svg {
  width: 100%;
  height: auto;
  display: block;
  overflow: visible;
}

.axis-txt {
  fill: var(--text-muted);
  font-size: 10px;
  font-variant-numeric: tabular-nums;
}

.axis-txt.right {
  fill: rgba(52, 211, 153, 0.72);
}

.hit-zone {
  cursor: crosshair;
}

.chart-tooltip {
  position: absolute;
  top: 6px;
  pointer-events: none;
  min-width: 190px;
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: rgba(13, 16, 21, 0.95);
  box-shadow: var(--shadow-md);
  backdrop-filter: blur(10px);
  display: flex;
  flex-direction: column;
  gap: 5px;
  font-size: 11.5px;
}

.tt-date {
  font-weight: 700;
  color: var(--accent-gold-hi);
  margin-bottom: 2px;
}

.tt-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  color: var(--text-secondary);
}

.tt-row strong {
  color: var(--text-primary);
  font-weight: 700;
}
</style>
