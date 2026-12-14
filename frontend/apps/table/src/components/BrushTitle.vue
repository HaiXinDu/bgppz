<script setup lang="ts">
defineProps<{ kind: string; label: string }>()
</script>

<template>
  <span class="brush" :data-kind="kind">{{ label }}</span>
</template>

<style scoped>
.brush {
  display: inline-block;
  width: var(--brush-width, 128px);
  aspect-ratio: 1.54;
  vertical-align: middle;
  overflow: hidden;
  white-space: nowrap;
  text-indent: 110%;
  --x: 0%;
  --y: 7%;
  --brush: url('../assets/brush.png') var(--x) var(--y) / 300% 462% no-repeat;
  background: var(--brush);
  mask: var(--brush);
  mask-mode: luminance;
  animation: ink-in .36s ease-out both;
}
[data-kind="pair-straight"] { --x:50%; }
[data-kind="plane"] { --x:100%; }
[data-kind="bomb"] { --y:50%; }
[data-kind="rocket"] { --x:50%; --y:50%; }
[data-kind="landlord"] { --x:100%; --y:50%; }
[data-kind="spring"] { --y:91%; }
[data-kind="reverse"] { --x:50%; --y:91%; }
[data-kind="victory"] { --x:100%; --y:91%; }
@keyframes ink-in { from { clip-path:inset(0 100% 0 0); } to { clip-path:inset(0); } }
</style>
