import { computed, ref } from 'vue'
import type { Component } from 'vue'
import type { IconName } from '@wz/ui'
import { http } from './http'

export interface GameCatalogItem {
  gameCode: string
  name: string
  category: string
  routePath: string
  description: string
  enabled: boolean
  comingSoon: boolean
  minBet: number
  maxBet: number
  maxPayout: number
  sortNo: number
}

const pages = import.meta.glob<{ default: Component }>('../views/*Game.vue')
const art: Record<string, { icon: IconName; badge?: string }> = {
  ddzz: { icon: 'spade', badge: 'hot' },
  mahjong: { icon: 'mahjong', badge: 'new' },
  holdem: { icon: 'holdem' },
  baccarat: { icon: 'baccarat' },
  blackjack: { icon: 'blackjack' },
  roulette: { icon: 'roulette', badge: 'hot' },
  slot: { icon: 'slot' },
  lottery: { icon: 'lottery' }
}

export const catalog = ref<GameCatalogItem[]>([])
export const catalogError = ref(false)
let pending: Promise<void> | undefined
let lastLoadedAt = 0
const CATALOG_TTL_MS = 30_000

export function loadCatalog(force = false) {
  if (!force && catalog.value.length > 0 && !catalogError.value && Date.now() - lastLoadedAt < CATALOG_TTL_MS) {
    return Promise.resolve()
  }
  if (!pending) {
    pending = http<GameCatalogItem[]>('/api/games').then(rows => {
      catalog.value = rows.filter(g => g.gameCode === 'ddzz' || /^\/games\/[\w-]+$/.test(g.routePath))
      catalogError.value = false
      lastLoadedAt = Date.now()
    }).catch(() => {
      catalogError.value = true
    }).finally(() => { pending = undefined })
  }
  return pending
}

export function gamePage(code: string) {
  const file = Object.keys(pages).find(path => path.toLowerCase() === '../views/' + code.toLowerCase() + 'game.vue')
  return file ? pages[file] : undefined
}

export const games = computed(() => catalog.value.map(row => ({
  ...row,
  ...(art[row.gameCode] ?? { icon: 'slot' as IconName }),
  hasArt: Object.hasOwn(art, row.gameCode),
  code: row.gameCode,
  route: row.routePath,
  desc: row.description,
  featured: row.gameCode === 'ddzz',
  status: row.comingSoon ? 'SOON' : row.enabled ? 'ON' : 'OFF'
})))
export type LobbyGame = typeof games.value[number]
