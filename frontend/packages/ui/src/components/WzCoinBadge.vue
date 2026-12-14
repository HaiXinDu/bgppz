<script setup lang="ts">
import { onUnmounted, ref, watch } from 'vue'
import WzIcon from './WzIcon.vue'
import wabiCoin from '../assets/wabi.png'

const props = withDefaults(
  defineProps<{
    value: number
    label?: string
    showPlus?: boolean
    compact?: boolean
  }>(),
  {
    label: '蛙币',
    showPlus: false,
    compact: false
  }
)

const emit = defineEmits<{
  recharge: []
}>()

const displayValue = ref(props.value)
const pulsing = ref(false)
const deltaLabel = ref('')
let rafId: number | undefined
let pulseTimer: number | undefined

watch(
  () => props.value,
  (next, prev) => {
    const start = typeof prev === 'number' && Number.isFinite(prev) ? prev : next
    const diff = next - start
    if (diff > 0) {
      pulsing.value = true
      deltaLabel.value = `+${diff}`
      if (pulseTimer) window.clearTimeout(pulseTimer)
      pulseTimer = window.setTimeout(() => {
        pulsing.value = false
        deltaLabel.value = ''
      }, 1400)
    }
    if (rafId) cancelAnimationFrame(rafId)
    const duration = 360
    const begin = performance.now()
    const step = (now: number) => {
      const progress = Math.min(1, (now - begin) / duration)
      const eased = 1 - Math.pow(1 - progress, 3)
      displayValue.value = Math.round(start + diff * eased)
      if (progress < 1) {
        rafId = requestAnimationFrame(step)
      } else {
        displayValue.value = next
      }
    }
    rafId = requestAnimationFrame(step)
  },
  { immediate: true }
)

onUnmounted(() => {
  if (rafId) cancelAnimationFrame(rafId)
  if (pulseTimer) window.clearTimeout(pulseTimer)
})
</script>

<template>
  <div class="wz-coin-badge" :class="{ 'is-pulsing': pulsing, 'is-compact': compact }">
    <img :src="wabiCoin" alt="" class="wz-coin-img" :class="{ compact }" />
    <span v-if="label && !compact" class="wz-coin-label">{{ label }}</span>
    <strong class="wz-coin-value tabular">{{ displayValue }}</strong>
    <button
      v-if="showPlus"
      type="button"
      class="wz-coin-plus"
      aria-label="前往充值"
      title="前往充值"
      @click.stop="emit('recharge')"
    >
      <WzIcon name="plus" :size="12" :stroke-width="2.2" />
    </button>
    <span v-if="deltaLabel" class="wz-coin-delta tabular" aria-hidden="true">{{ deltaLabel }}</span>
  </div>
</template>

<style scoped>
.wz-coin-badge {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 10px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-gold);
  background: rgba(245, 196, 105, 0.08);
  color: var(--accent-gold-hi);
  font-size: 12.5px;
  white-space: nowrap;
  transition: border-color var(--dur-fast) ease, background var(--dur-fast) ease;
}

.wz-coin-badge.is-compact {
  height: 28px;
  padding: 0 8px;
  font-size: 12px;
}

.wz-coin-badge.is-pulsing {
  animation: wz-coin-pulse 1.1s ease-out;
}

.wz-coin-img {
  width: 18px;
  height: 18px;
  border-radius: 50%;
  object-fit: cover;
  flex-shrink: 0;
  box-shadow: 0 0 0 1px rgba(122, 84, 24, 0.45), 0 2px 6px rgba(232, 194, 122, 0.35);
}

.wz-coin-img.compact {
  width: 16px;
  height: 16px;
}

.wz-coin-label {
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 500;
}

.wz-coin-value {
  font-weight: 700;
  letter-spacing: 0.01em;
}

.wz-coin-plus {
  width: 20px;
  height: 20px;
  margin-left: 2px;
  margin-right: -4px;
  display: grid;
  place-items: center;
  border: 1px solid var(--border-gold);
  border-radius: 50%;
  background: rgba(245, 196, 105, 0.16);
  color: var(--accent-gold-hi);
  cursor: pointer;
  transition: transform var(--dur-fast) var(--ease-snappy), background var(--dur-fast) ease;
}

.wz-coin-plus:hover {
  background: var(--accent-gold);
  color: var(--text-ink);
}

.wz-coin-plus:active {
  transform: scale(0.9);
}

.wz-coin-delta {
  position: absolute;
  top: -12px;
  right: 8px;
  color: var(--accent-win);
  font-size: 11px;
  font-weight: 700;
  pointer-events: none;
  animation: wz-float-up 1.3s ease-out forwards;
}
</style>
