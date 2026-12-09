<script setup lang="ts">
export type IconName =
  | 'spade'
  | 'slot'
  | 'lottery'
  | 'roulette'
  | 'mahjong'
  | 'blackjack'
  | 'baccarat'
  | 'holdem'
  | 'coin'
  | 'trophy'
  | 'history'
  | 'wallet'
  | 'shield'
  | 'users'
  | 'table'
  | 'sliders'
  | 'eye'
  | 'eye-off'
  | 'play'
  | 'refresh'
  | 'copy'
  | 'check'
  | 'x'
  | 'chevron-down'
  | 'arrow-left'
  | 'arrow-right'
  | 'volume'
  | 'volume-x'
  | 'chat'
  | 'cards'
  | 'bot'
  | 'logout'
  | 'menu'
  | 'bell'
  | 'settings'
  | 'sparkle'
  | 'plus'
  | 'zap'
  | 'book'
  | 'lock'
  | 'activity'

withDefaults(
  defineProps<{
    name: IconName
    size?: number | string
    strokeWidth?: number | string
  }>(),
  {
    size: 16,
    strokeWidth: 1.75
  }
)
</script>

<template>
  <svg
    class="wz-icon"
    :width="size"
    :height="size"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    :stroke-width="strokeWidth"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
  >
    <template v-if="name === 'spade'">
      <path d="M12 3c-4.5 4.2-7 7.1-7 10.1a4 4 0 0 0 7 2.6 4 4 0 0 0 7-2.6C19 10.1 16.5 7.2 12 3Z" />
      <path d="M12 15.5V21M9 21h6" />
    </template>
    <template v-else-if="name === 'slot'">
      <rect x="3" y="5" width="18" height="14" rx="3" />
      <path d="M9 5v14M15 5v14" />
      <path d="M5.5 12h1.5M11.2 12h1.6M17 12h1.5" />
    </template>
    <template v-else-if="name === 'lottery'">
      <circle cx="9.5" cy="13.5" r="5.5" />
      <circle cx="16.5" cy="9.5" r="4.5" />
      <path d="M8 13.5h3M9.5 12v3" />
    </template>
    <template v-else-if="name === 'roulette'">
      <circle cx="12" cy="12" r="9" />
      <circle cx="12" cy="12" r="3" />
      <path d="M12 3v6M12 15v6M3 12h6M15 12h6" />
    </template>
    <template v-else-if="name === 'mahjong'">
      <rect x="5" y="3" width="14" height="18" rx="2.5" />
      <path d="M9 9h6M12 7v10M9 14h6" />
    </template>
    <template v-else-if="name === 'blackjack'">
      <rect x="4" y="5" width="11" height="15" rx="2" />
      <path d="M15 7h3a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-7" />
      <path d="M7.5 10.5h4M9.5 8.5v4" />
    </template>
    <template v-else-if="name === 'baccarat'">
      <rect x="3" y="5" width="8" height="14" rx="2" />
      <rect x="13" y="5" width="8" height="14" rx="2" />
      <path d="M7 10v4M17 10v4" />
    </template>
    <template v-else-if="name === 'holdem'">
      <path d="M12 3 4 12l8 9 8-9-8-9Z" />
      <circle cx="12" cy="12" r="2.2" />
    </template>
    <template v-else-if="name === 'coin'">
      <circle cx="12" cy="12" r="9" />
      <path d="M12 7v10M9.5 10a2.5 2 0 0 1 5 0c0 1.4-2.5 1.8-2.5 1.8s-2.5.4-2.5 1.8a2.5 2 0 0 0 5 0" />
    </template>
    <template v-else-if="name === 'trophy'">
      <path d="M6 9H4.5a2.5 2.5 0 0 1 0-5H6M18 9h1.5a2.5 2.5 0 0 0 0-5H18" />
      <path d="M6 4h12v6a6 6 0 0 1-12 0V4Z" />
      <path d="M12 16v4M8 20h8" />
    </template>
    <template v-else-if="name === 'history'">
      <path d="M3 12a9 9 0 1 0 3-6.7L3 8" />
      <path d="M3 3v5h5M12 7v5l3 2" />
    </template>
    <template v-else-if="name === 'wallet'">
      <path d="M19 7V5a2 2 0 0 0-2-2H5a2 2 0 0 0 0 4h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5" />
      <circle cx="16.5" cy="13.5" r="1.2" />
    </template>
    <template v-else-if="name === 'shield'">
      <path d="M12 3 4.5 6.5v5.5c0 4.5 3.2 8.2 7.5 9.5 4.3-1.3 7.5-5 7.5-9.5V6.5L12 3Z" />
      <path d="m9 12 2 2 4-4" />
    </template>
    <template v-else-if="name === 'users'">
      <path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2" />
      <circle cx="9" cy="7" r="4" />
      <path d="M22 21v-2a4 4 0 0 0-3-3.87M16 3.13a4 4 0 0 1 0 7.75" />
    </template>
    <template v-else-if="name === 'table'">
      <rect x="3" y="6" width="18" height="12" rx="6" />
      <circle cx="8" cy="12" r="1.2" />
      <circle cx="16" cy="12" r="1.2" />
      <circle cx="12" cy="12" r="1.2" />
    </template>
    <template v-else-if="name === 'sliders'">
      <path d="M4 21v-7M4 10V3M12 21v-9M12 8V3M20 21v-5M20 12V3M1 14h6M9 8h6M17 16h6" />
    </template>
    <template v-else-if="name === 'eye'">
      <path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7Z" />
      <circle cx="12" cy="12" r="3" />
    </template>
    <template v-else-if="name === 'eye-off'">
      <path d="M9.88 9.88a3 3 0 1 0 4.24 4.24" />
      <path d="M10.73 5.08A10.43 10.43 0 0 1 12 5c6.5 0 10 7 10 7a13.16 13.16 0 0 1-1.67 2.68" />
      <path d="M6.61 6.61A13.53 13.53 0 0 0 2 12s3.5 7 10 7a9.74 9.74 0 0 0 5.39-1.61M2 2l20 20" />
    </template>
    <template v-else-if="name === 'play'">
      <polygon points="6 4 20 12 6 20 6 4" />
    </template>
    <template v-else-if="name === 'refresh'">
      <path d="M21 12a9 9 0 0 0-9-9 9.75 9.75 0 0 0-6.74 2.74L3 8" />
      <path d="M3 3v5h5M3 12a9 9 0 0 0 9 9 9.75 9.75 0 0 0 6.74-2.74L21 16" />
      <path d="M16 16h5v5" />
    </template>
    <template v-else-if="name === 'copy'">
      <rect x="9" y="9" width="12" height="12" rx="2" />
      <path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1" />
    </template>
    <template v-else-if="name === 'check'">
      <path d="M20 6 9 17l-5-5" />
    </template>
    <template v-else-if="name === 'x'">
      <path d="M18 6 6 18M6 6l12 12" />
    </template>
    <template v-else-if="name === 'chevron-down'">
      <path d="m6 9 6 6 6-6" />
    </template>
    <template v-else-if="name === 'arrow-left'">
      <path d="M19 12H5M12 19l-7-7 7-7" />
    </template>
    <template v-else-if="name === 'arrow-right'">
      <path d="M5 12h14M12 5l7 7-7 7" />
    </template>
    <template v-else-if="name === 'volume'">
      <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" />
      <path d="M15.54 8.46a5 5 0 0 1 0 7.07M19.07 4.93a10 10 0 0 1 0 14.14" />
    </template>
    <template v-else-if="name === 'volume-x'">
      <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" />
      <path d="m22 9-6 6M16 9l6 6" />
    </template>
    <template v-else-if="name === 'chat'">
      <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z" />
    </template>
    <template v-else-if="name === 'cards'">
      <rect x="4" y="4" width="11" height="15" rx="2" />
      <path d="M15 7h3a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-7" />
    </template>
    <template v-else-if="name === 'bot'">
      <rect x="4" y="8" width="16" height="12" rx="3" />
      <path d="M12 2v6M9 13v2M15 13v2M2 14h2M20 14h2" />
    </template>
    <template v-else-if="name === 'logout'">
      <path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9" />
    </template>
    <template v-else-if="name === 'menu'">
      <path d="M4 6h16M4 12h16M4 18h16" />
    </template>
    <template v-else-if="name === 'bell'">
      <path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9M13.73 21a2 2 0 0 1-3.46 0" />
    </template>
    <template v-else-if="name === 'settings'">
      <circle cx="12" cy="12" r="3" />
      <path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9c.26.6.85 1 1.51 1H21a2 2 0 0 1 0 4h-.09c-.66 0-1.25.4-1.51 1Z" />
    </template>
    <template v-else-if="name === 'sparkle'">
      <path d="m12 3 1.9 5.1L19 10l-5.1 1.9L12 17l-1.9-5.1L5 10l5.1-1.9L12 3Z" />
      <path d="M5 3v3M3.5 4.5h3M19 17v3M17.5 18.5h3" />
    </template>
    <template v-else-if="name === 'plus'">
      <path d="M12 5v14M5 12h14" />
    </template>
    <template v-else-if="name === 'zap'">
      <polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2" />
    </template>
    <template v-else-if="name === 'book'">
      <path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20" />
      <path d="M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2Z" />
    </template>
    <template v-else-if="name === 'lock'">
      <rect x="4" y="11" width="16" height="10" rx="2" />
      <path d="M8 11V7a4 4 0 0 1 8 0v4" />
    </template>
    <template v-else-if="name === 'activity'">
      <path d="M22 12h-4l-3 9L9 3l-3 9H2" />
    </template>
  </svg>
</template>

<style scoped>
.wz-icon {
  display: inline-block;
  flex: none;
  vertical-align: middle;
}
</style>
