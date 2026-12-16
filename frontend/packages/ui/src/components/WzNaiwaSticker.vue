<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref } from 'vue'
import type { NaiwaSticker } from '../naiwa'
import laughter from '../assets/naiwa/laugh.m4a'

const props = defineProps<{ sticker: NaiwaSticker; muted: boolean }>()
const emit = defineEmits<{ end: []; like: [] }>()
const src = ref(props.sticker.still)
const audio = ref<HTMLAudioElement>()
const abort = new AbortController()
let mounted = true
let url: string | undefined
let timer: number | undefined

onMounted(async () => {
  const { sticker } = props
  if (sticker.src !== sticker.still && !matchMedia('(prefers-reduced-motion: reduce)').matches) {
    // A separate image instance lets two players start the same animation at different times.
    const timeout = window.setTimeout(() => abort.abort(), 4000)
    try {
      const response = await fetch(sticker.src, { signal: abort.signal })
      if (response.ok) {
        const blob = await response.blob()
        if (!abort.signal.aborted) {
          url = URL.createObjectURL(blob)
          src.value = url
        }
      }
    } catch {
      // The thumbnail is also the fallback when the animation is unavailable.
    } finally {
      window.clearTimeout(timeout)
    }
  }
  if (!mounted) return
  timer = window.setTimeout(() => emit('end'), sticker.duration)
  if (sticker.id === 'naiwa_like' && !props.muted) emit('like')
  if (audio.value && !props.muted) {
    audio.value.volume = 0.55
    void audio.value.play().catch(() => {}) // Browsers may require an earlier user gesture.
  }
})

onBeforeUnmount(() => {
  mounted = false
  audio.value?.pause()
  abort.abort()
  window.clearTimeout(timer)
  if (url) URL.revokeObjectURL(url)
})
</script>

<template>
  <span class="naiwa-sticker" :data-sticker="sticker.id">
    <img :src="src" :alt="sticker.label" draggable="false" @error="src = sticker.still" />
    <audio v-if="sticker.id === 'naiwa_laugh'" ref="audio" :src="laughter" :muted="muted" preload="none" />
  </span>
</template>

<style scoped>
.naiwa-sticker {
  display: block;
  pointer-events: none;
  user-select: none;
  filter: drop-shadow(0 4px 5px #00191288);
  transform-origin: center bottom;
  animation: arrive 240ms cubic-bezier(.2, 1.5, .5, 1);
}
img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: contain;
  transform-origin: center bottom;
}
[data-sticker="naiwa_like"] img { animation: bounce 480ms ease-out 2; }
[data-sticker="naiwa_idle"] img { animation: breathe 1.5s ease-in-out infinite; }
@keyframes arrive { from { opacity: 0; transform: scale(.5); } }
@keyframes bounce { 50% { transform: translateY(-8%) rotate(-5deg); } }
@keyframes breathe { 50% { transform: scale(1.02, 1.04); } }
@media (prefers-reduced-motion: reduce) {
  .naiwa-sticker, img { animation: none !important; }
}
</style>
