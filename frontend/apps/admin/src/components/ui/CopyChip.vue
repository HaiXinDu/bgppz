<script setup lang="ts">
import { ref } from 'vue'
import { WzIcon } from '@wz/ui'
import { useUiStore } from '../../stores/ui'

const props = withDefaults(
  defineProps<{
    value: string
    label?: string
    truncate?: boolean
  }>(),
  {
    label: '',
    truncate: false
  }
)

const ui = useUiStore()
const copied = ref(false)
let timer: number | undefined

async function copy() {
  if (!props.value) return
  try {
    await navigator.clipboard.writeText(props.value)
    copied.value = true
    ui.notify(`已复制 ${props.label || '内容'}`)
    if (timer) window.clearTimeout(timer)
    timer = window.setTimeout(() => {
      copied.value = false
    }, 1600)
  } catch {
    ui.notify('复制失败，请手动选中复制', 'error')
  }
}
</script>

<template>
  <button
    type="button"
    class="copy-chip mono"
    :class="{ truncate, copied }"
    :title="`点击复制${label ? ' ' + label : ''}: ${value}`"
    @click.stop="copy"
  >
    <span class="copy-text"><slot>{{ value }}</slot></span>
    <WzIcon :name="copied ? 'check' : 'copy'" :size="12" />
  </button>
</template>

<style scoped>
.copy-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  max-width: 100%;
  padding: 2px 7px;
  border-radius: 6px;
  border: 1px solid var(--border-subtle);
  background: rgba(255, 255, 255, 0.03);
  color: var(--text-primary);
  font-size: 11.5px;
  cursor: pointer;
  transition: border-color var(--dur-fast) ease, background var(--dur-fast) ease, color var(--dur-fast) ease;
}

.copy-chip:hover {
  border-color: var(--border-gold);
  background: rgba(226, 181, 102, 0.08);
  color: var(--accent-gold-hi);
}

.copy-chip.copied {
  border-color: var(--border-win);
  color: var(--accent-win);
}

.copy-chip.truncate .copy-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
