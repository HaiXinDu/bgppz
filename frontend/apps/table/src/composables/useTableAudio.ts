import { onUnmounted, ref, watch, type ComputedRef } from 'vue'
import { game, type TableView } from '../game'
import { sfxBid, sfxChat, sfxDeal, sfxPass, sfxPlay, sfxSettle, sfxTurn, sfxUrgentTick } from '../sound'
import { PLAY_TYPE_LABEL } from '../utils/tableHelpers'

export function useTableAudio(options: {
  view: ComputedRef<TableView | null>
  phase: ComputedRef<string>
  myTurn: ComputedRef<boolean>
  remaining: ComputedRef<number>
  didWin: ComputedRef<boolean>
  onLeaveSettle: () => void
}) {
  const announce = ref('')
  const bombShake = ref(false)
  let announceTimer: number | undefined
  let shakeTimer: number | undefined
  let lastUrgentKey = ''
  let knownBubbleKeys = new Set<string>()

  function triggerBombShake() {
    bombShake.value = true
    window.clearTimeout(shakeTimer)
    shakeTimer = window.setTimeout(() => {
      bombShake.value = false
    }, 400)
  }

  watch(options.phase, (value, oldValue) => {
    if (value !== 'SETTLE') {
      options.onLeaveSettle()
    }
    if (value !== 'PLAYING') {
      announce.value = ''
    }
    if (value === 'BIDDING' && oldValue !== 'BIDDING') {
      sfxDeal()
    }
    if (value === 'SETTLE' && oldValue && oldValue !== 'SETTLE') {
      sfxSettle(options.didWin.value)
    }
  })

  watch(
    () => ({
      handId: options.view.value?.handId ?? '',
      count: options.view.value?.actions?.length ?? 0
    }),
    (next, prev) => {
      if (!next.handId || next.count === 0) return
      if (next.handId !== prev.handId && next.count > 1) return
      if (next.count > prev.count || (next.handId !== prev.handId && next.count === 1)) {
        const latest = options.view.value?.actions?.[next.count - 1]
        if (!latest) return
        if (latest.type === 'BID') {
          sfxBid(latest.score)
        } else if (latest.type === 'PASS') {
          sfxPass()
        } else if (latest.type === 'PLAY') {
          const playType = options.view.value?.lastPlayType ?? 0
          sfxPlay(playType)
          if (playType >= 5) {
            announce.value = PLAY_TYPE_LABEL[playType] ?? ''
            window.clearTimeout(announceTimer)
            announceTimer = window.setTimeout(() => {
              announce.value = ''
            }, 1800)
          }
          if (playType === 12 || playType === 13) {
            triggerBombShake()
          }
        }
      }
    }
  )

  watch(options.myTurn, (val, prev) => {
    if (val && !prev && (options.phase.value === 'BIDDING' || options.phase.value === 'PLAYING')) {
      sfxTurn()
    }
  })

  watch(options.remaining, (val) => {
    if (!options.myTurn.value || (options.phase.value !== 'BIDDING' && options.phase.value !== 'PLAYING')) return
    if (val > 0 && val <= 3) {
      const key = `${options.view.value?.handId ?? ''}:${options.view.value?.actions?.length ?? 0}:${val}`
      if (key !== lastUrgentKey) {
        lastUrgentKey = key
        sfxUrgentTick()
      }
    }
  })

  watch(
    () => Object.entries(game.bubbles).map(([seat, item]) => `${seat}:${item.until}`),
    (keys) => {
      const hasNew = keys.some((k) => !knownBubbleKeys.has(k))
      knownBubbleKeys = new Set(keys)
      if (hasNew && keys.length > 0) {
        sfxChat()
      }
    }
  )

  onUnmounted(() => {
    window.clearTimeout(announceTimer)
    window.clearTimeout(shakeTimer)
  })

  return {
    announce,
    bombShake
  }
}
