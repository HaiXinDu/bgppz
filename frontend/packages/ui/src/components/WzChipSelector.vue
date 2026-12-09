<script setup lang="ts">
withDefaults(
  defineProps<{
    options: number[]
    modelValue: number
    label?: string
    unit?: string
    disabled?: boolean
    chipStyle?: boolean
  }>(),
  {
    label: '',
    unit: '',
    disabled: false,
    chipStyle: false
  }
)

const emit = defineEmits<{
  'update:modelValue': [value: number]
}>()

function chipTone(index: number) {
  const tones = ['emerald', 'info', 'gold', 'coral', 'violet', 'rose', 'pearl']
  return tones[index % tones.length]
}
</script>

<template>
  <div class="wz-chip-bar">
    <span v-if="label" class="wz-chip-label">{{ label }}</span>
    <div class="wz-chip-list">
      <button
        v-for="(val, idx) in options"
        :key="val"
        type="button"
        class="wz-chip-btn tabular"
        :class="[
          { active: modelValue === val, 'is-chip': chipStyle },
          chipStyle ? `tone-${chipTone(idx)}` : ''
        ]"
        :aria-pressed="modelValue === val"
        :disabled="disabled"
        @click="emit('update:modelValue', val)"
      >
        <span class="wz-chip-face">
          {{ val }}<span v-if="unit" class="wz-chip-unit">{{ unit }}</span>
        </span>
      </button>
    </div>
    <div v-if="$slots.actions" class="wz-chip-actions">
      <slot name="actions" />
    </div>
  </div>
</template>

<style scoped>
.wz-chip-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

.wz-chip-label {
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  margin-right: 2px;
}

.wz-chip-list {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.wz-chip-btn {
  position: relative;
  min-width: 46px;
  height: 36px;
  padding: 0 13px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.045);
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 700;
  cursor: pointer;
  transition:
    transform var(--dur-fast) var(--ease-snappy),
    border-color var(--dur-fast) ease,
    background var(--dur-fast) ease,
    color var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease;
}

.wz-chip-btn:hover:not(:disabled) {
  border-color: var(--border-gold);
  color: var(--text-primary);
}

.wz-chip-btn:active:not(:disabled) {
  transform: scale(0.95);
}

.wz-chip-btn.active:not(.is-chip) {
  border-color: var(--accent-gold);
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold));
  color: var(--text-ink);
  font-weight: 800;
  box-shadow: 0 3px 0 #8a6016, 0 8px 18px rgba(245, 196, 105, 0.25);
}

/* 圆形实体赌场粘土筹码 */
.wz-chip-btn.is-chip {
  --chip-color: #168459;
  --chip-deep: #0b4a31;
  width: 48px;
  min-width: 48px;
  height: 48px;
  padding: 0;
  border-radius: 50%;
  border: 2px solid rgba(255, 255, 255, 0.85);
  background:
    repeating-conic-gradient(
      from 0deg,
      rgba(255, 255, 255, 0.88) 0deg 16deg,
      var(--chip-color) 16deg 45deg
    );
  color: #fff;
  font-size: 11.5px;
  font-weight: 800;
  display: grid;
  place-items: center;
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.4),
    0 4px 0 var(--chip-deep),
    0 8px 16px rgba(0, 0, 0, 0.52);
}

.wz-chip-btn.is-chip .wz-chip-face {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  border: 1.5px dashed rgba(255, 255, 255, 0.55);
  background: radial-gradient(circle at 35% 30%, var(--chip-color), var(--chip-deep) 88%);
  display: grid;
  place-items: center;
  line-height: 1;
  letter-spacing: -0.03em;
  text-shadow: 0 1px 2px rgba(0, 0, 0, 0.6);
}

.wz-chip-btn.is-chip.tone-emerald { --chip-color: #179060; --chip-deep: #0a462d; }
.wz-chip-btn.is-chip.tone-info { --chip-color: #1f6bc2; --chip-deep: #0f386a; }
.wz-chip-btn.is-chip.tone-gold { --chip-color: #c98e22; --chip-deep: #6c4909; }
.wz-chip-btn.is-chip.tone-coral { --chip-color: #ce522e; --chip-deep: #702610; }
.wz-chip-btn.is-chip.tone-violet { --chip-color: #7747b3; --chip-deep: #3d2163; }
.wz-chip-btn.is-chip.tone-rose { --chip-color: #c42b44; --chip-deep: #6a1020; }
.wz-chip-btn.is-chip.tone-pearl { --chip-color: #465362; --chip-deep: #222a33; }

.wz-chip-btn.is-chip:hover:not(:disabled) {
  transform: translateY(-3px);
}

.wz-chip-btn.is-chip.active {
  border-color: var(--accent-gold-hi);
  transform: translateY(-6px) scale(1.08);
  box-shadow:
    0 0 0 2.5px rgba(245, 196, 105, 0.82),
    0 5px 0 var(--chip-deep),
    0 12px 24px rgba(245, 196, 105, 0.36);
}

.wz-chip-btn.is-chip.active .wz-chip-face {
  border-color: rgba(255, 232, 168, 0.85);
}

.wz-chip-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.wz-chip-unit {
  margin-left: 1px;
  font-size: 10px;
  opacity: 0.85;
}

.wz-chip-actions {
  display: flex;
  align-items: center;
  gap: 7px;
  margin-left: auto;
}
</style>
