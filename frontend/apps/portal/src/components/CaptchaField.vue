<script setup lang="ts">
import { WzIcon } from '@wz/ui'

withDefaults(
  defineProps<{
    question: string
    modelValue: string
    loading?: boolean
    error?: string
    inputId?: string
  }>(),
  {
    loading: false,
    error: '',
    inputId: 'captcha'
  }
)

const emit = defineEmits<{
  'update:modelValue': [value: string]
  refresh: []
}>()
</script>

<template>
  <div class="field" :class="{ invalid: !!error }">
    <label :for="inputId">验证码</label>
    <div class="captcha-row">
      <span class="captcha-question tabular">{{ question || '加载中…' }}</span>
      <input
        :id="inputId"
        :value="modelValue"
        inputmode="numeric"
        placeholder="答案"
        autocomplete="off"
        @input="emit('update:modelValue', ($event.target as HTMLInputElement).value)"
      />
      <button
        class="captcha-refresh"
        type="button"
        title="换一题"
        aria-label="换一题"
        :disabled="loading"
        @click="emit('refresh')"
      >
        <WzIcon name="refresh" :size="15" :class="{ 'is-spinning': loading }" />
      </button>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
  </div>
</template>

<style scoped>
.captcha-row {
  display: flex;
  align-items: stretch;
  gap: 8px;
}

.captcha-question {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px dashed var(--border-gold);
  background: rgba(245, 196, 105, 0.08);
  color: var(--accent-gold-hi);
  font-size: 15px;
  font-weight: 700;
  user-select: none;
}

.captcha-row input {
  width: 96px;
  flex: none;
  text-align: center;
}

.captcha-refresh {
  width: 42px;
  display: grid;
  place-items: center;
  flex: none;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04);
  color: var(--text-secondary);
  cursor: pointer;
  transition: border-color var(--dur-fast) ease, color var(--dur-fast) ease, background var(--dur-fast) ease;
}

.captcha-refresh:hover:not(:disabled) {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
  background: rgba(245, 196, 105, 0.08);
}

.captcha-refresh:disabled {
  opacity: 0.55;
  cursor: wait;
}

.is-spinning {
  animation: wz-spin 700ms linear infinite;
}
</style>
