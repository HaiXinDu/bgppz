<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { LOCALES, locale, setLocale, type Locale } from '../i18n'

withDefaults(defineProps<{ align?: 'left' | 'right' }>(), { align: 'right' })

const open = ref(false)
const root = ref<HTMLElement | null>(null)
const current = computed(() => LOCALES.find((item) => item.code === locale.value) ?? LOCALES[0])

function choose(code: Locale) {
  setLocale(code)
  open.value = false
}

function onDocPointer(event: Event) {
  if (!open.value) return
  const target = event.target as Node | null
  if (target && root.value?.contains(target)) return
  open.value = false
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') open.value = false
}

onMounted(() => {
  document.addEventListener('click', onDocPointer)
  document.addEventListener('keydown', onKeydown)
})
onBeforeUnmount(() => {
  document.removeEventListener('click', onDocPointer)
  document.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <div ref="root" class="wz-lang-switch" :class="`align-${align}`" translate="no" data-no-i18n>
    <button
      type="button"
      class="wz-lang-btn"
      :aria-expanded="open"
      aria-haspopup="listbox"
      aria-label="切换语言 / Language"
      title="切换语言 / Language"
      @click.stop="open = !open"
    >
      <svg class="wz-lang-globe" viewBox="0 0 24 24" aria-hidden="true">
        <circle cx="12" cy="12" r="9" />
        <path d="M3 12h18M12 3c2.6 2.7 4 5.7 4 9s-1.4 6.3-4 9c-2.6-2.7-4-5.7-4-9s1.4-6.3 4-9Z" />
      </svg>
      <span class="wz-lang-current">{{ current.short }}</span>
      <span class="wz-lang-short">{{ current.code === 'en' ? 'EN' : current.code === 'zh-TW' ? '繁' : '简' }}</span>
      <svg class="wz-lang-caret" :class="{ open }" viewBox="0 0 24 24" aria-hidden="true">
        <path d="m6 9 6 6 6-6" />
      </svg>
    </button>

    <Transition name="wz-lang-pop">
      <ul v-if="open" class="wz-lang-menu" role="listbox" aria-label="Language">
        <li v-for="item in LOCALES" :key="item.code">
          <button
            type="button"
            role="option"
            :aria-selected="item.code === locale"
            :class="{ active: item.code === locale }"
            @click="choose(item.code)"
          >
            <span>{{ item.label }}</span>
            <svg v-if="item.code === locale" class="wz-lang-check" viewBox="0 0 24 24" aria-hidden="true">
              <path d="m5 12 4.5 4.5L19 7" />
            </svg>
          </button>
        </li>
      </ul>
    </Transition>
  </div>
</template>

<style scoped>
.wz-lang-switch {
  position: relative;
  display: inline-flex;
  flex: none;
  font-family: var(--font-sans, 'Inter', 'PingFang SC', 'Microsoft YaHei', system-ui, sans-serif);
}

.wz-lang-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 10px;
  border-radius: 999px;
  border: 1px solid rgba(232, 194, 122, 0.24);
  background: rgba(8, 22, 20, 0.58);
  color: #ecdcb9;
  font: inherit;
  font-size: 12.5px;
  font-weight: 600;
  line-height: 1;
  white-space: nowrap;
  cursor: pointer;
  transition: border-color 0.18s ease, background 0.18s ease, color 0.18s ease;
}

.wz-lang-btn:hover,
.wz-lang-btn[aria-expanded='true'] {
  border-color: rgba(232, 194, 122, 0.55);
  background: rgba(232, 194, 122, 0.12);
  color: #ffe3a6;
}

.wz-lang-btn:focus-visible {
  outline: 2px solid rgba(232, 194, 122, 0.65);
  outline-offset: 2px;
}

.wz-lang-short {
  display: none;
}

.wz-lang-globe {
  width: 14px;
  height: 14px;
  flex: none;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.7;
  stroke-linecap: round;
  stroke-linejoin: round;
  opacity: 0.82;
}

.wz-lang-caret {
  width: 12px;
  height: 12px;
  flex: none;
  fill: none;
  stroke: currentColor;
  stroke-width: 2;
  stroke-linecap: round;
  stroke-linejoin: round;
  opacity: 0.72;
  transition: transform 0.18s ease;
}

.wz-lang-caret.open {
  transform: rotate(180deg);
}

.wz-lang-menu {
  position: absolute;
  top: calc(100% + 6px);
  right: 0;
  z-index: 1200;
  min-width: 136px;
  margin: 0;
  padding: 4px;
  list-style: none;
  border-radius: 11px;
  border: 1px solid rgba(232, 194, 122, 0.24);
  background: rgba(10, 17, 21, 0.98);
  box-shadow: 0 16px 36px rgba(0, 0, 0, 0.5), inset 0 1px 0 rgba(255, 227, 163, 0.06);
  backdrop-filter: blur(12px);
}

.wz-lang-switch.align-left .wz-lang-menu {
  right: auto;
  left: 0;
}

.wz-lang-menu button {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  padding: 8px 10px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: #a9b8b0;
  font: inherit;
  font-size: 12.5px;
  line-height: 1.2;
  text-align: left;
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease;
}

.wz-lang-menu button:hover {
  background: rgba(255, 255, 255, 0.06);
  color: #eef2ee;
}

.wz-lang-menu button.active {
  background: rgba(232, 194, 122, 0.12);
  color: #ffe3a6;
  font-weight: 700;
}

.wz-lang-check {
  width: 13px;
  height: 13px;
  flex: none;
  fill: none;
  stroke: currentColor;
  stroke-width: 2.2;
  stroke-linecap: round;
  stroke-linejoin: round;
}

@media (max-width: 720px) {
  .wz-lang-btn {
    height: 32px;
    padding: 0 8px;
    gap: 4px;
  }

  .wz-lang-current {
    display: none;
  }

  .wz-lang-short {
    display: inline;
  }

  .wz-lang-globe {
    width: 13px;
    height: 13px;
  }
}

.wz-lang-pop-enter-active,
.wz-lang-pop-leave-active {
  transition: opacity 0.13s ease, transform 0.13s ease;
}

.wz-lang-pop-enter-from,
.wz-lang-pop-leave-to {
  opacity: 0;
  transform: translateY(-4px);
}
</style>
