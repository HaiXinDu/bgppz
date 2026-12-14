import { onUnmounted, ref, watch, type ComputedRef } from 'vue'
import { speak } from '../ambience'
import { game, type TableView } from '../game'
import {
  sfxAlert,
  sfxBid,
  sfxChat,
  sfxDeal,
  sfxLandlord,
  sfxPass,
  sfxPlay,
  sfxSettle,
  sfxSpring,
  sfxTurn,
  sfxUrgentTick
} from '../sound'
import { PLAY_TYPE_LABEL } from '../utils/tableHelpers'

export type TableEffectKind =
  | 'rocket'
  | 'bomb'
  | 'plane'
  | 'straight'
  | 'pair-straight'
  | 'landlord'
  | 'spring'
  | 'victory'

export interface TableEffectEvent {
  id: number
  kind: TableEffectKind
  title: string
  subtitle?: string
}

export function useTableAudio(options: {
  view: ComputedRef<TableView | null>
  phase: ComputedRef<string>
  myTurn: ComputedRef<boolean>
  remaining: ComputedRef<number>
  didWin: ComputedRef<boolean>
  onLeaveSettle: () => void
}) {
  const activeEffect = ref<TableEffectEvent | null>(null)
  const shakeLevel = ref<'' | 'bomb' | 'rocket'>('')
  const dealWave = ref(0)

  let effectSeq = 0
  let effectTimer: number | undefined
  let shakeTimer: number | undefined
  let lastUrgentKey = ''
  let knownBubbleKeys = new Set<string>()
  let alertedSeats = new Set<string>()

  function emitEffect(kind: TableEffectKind, title: string, subtitle?: string, durationMs = 1900) {
    effectSeq += 1
    activeEffect.value = { id: effectSeq, kind, title, subtitle }
    window.clearTimeout(effectTimer)
    effectTimer = window.setTimeout(() => {
      if (activeEffect.value?.id === effectSeq) {
        activeEffect.value = null
      }
    }, durationMs)
  }

  function triggerShake(level: 'bomb' | 'rocket') {
    shakeLevel.value = ''
    requestAnimationFrame(() => {
      shakeLevel.value = level
    })
    window.clearTimeout(shakeTimer)
    shakeTimer = window.setTimeout(() => {
      shakeLevel.value = ''
    }, level === 'rocket' ? 620 : 440)
  }

  watch(options.phase, (value, oldValue) => {
    if (value !== 'SETTLE') {
      options.onLeaveSettle()
    }
    if (value === 'WAITING' || value === 'REDEAL') {
      activeEffect.value = null
      alertedSeats.clear()
    }
    if (value === 'BIDDING' && oldValue !== 'BIDDING') {
      sfxDeal()
      dealWave.value += 1
      alertedSeats.clear()
    }
    if (value === 'PLAYING' && oldValue === 'BIDDING') {
      const landlordSeat = options.view.value?.landlordSeat ?? -1
      const landlordName = options.view.value?.seats[landlordSeat]?.nickname ?? '地主'
      sfxLandlord()
      speak(3, '这局我来当地主')
      emitEffect('landlord', '地主诞生', `${landlordName} 亮出三张底牌`, 1750)
    }
    if (value === 'SETTLE' && oldValue && oldValue !== 'SETTLE') {
      const spring = options.view.value?.spring ?? ''
      if (spring) {
        sfxSpring()
        emitEffect('spring', spring, '全员倍数 ×2', 2400)
      } else if (options.didWin.value) {
        emitEffect('victory', '本局获胜', undefined, 2600)
      }
      sfxSettle(options.didWin.value)
      const role = options.view.value?.landlordSeat === game.seat ? 3 : game.seat
      if (role >= 0) speak(role, options.didWin.value ? ['赢啦', '好开心呀', '承让了', '好牌，好牌'][role] : '下局再来')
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
        if (!latest || options.phase.value === 'SETTLE') return
        const voice = latest.seat === options.view.value?.landlordSeat ? 3 : latest.seat
        if (latest.type === 'BID') {
          sfxBid(latest.score)
          speak(voice, latest.score ? latest.score + '分' : '不叫')
        } else if (latest.type === 'PASS') {
          sfxPass()
          speak(voice, ['过', '不要啦', '让一手', '不出'][voice])
        } else if (latest.type === 'PLAY') {
          const playType = options.view.value?.lastPlayType ?? 0
          const actor = options.view.value?.seats[latest.seat]?.nickname ?? '玩家'
          sfxPlay(playType)
          if (playType >= 5) speak(voice, PLAY_TYPE_LABEL[playType] ?? '出牌')

          if (playType === 13) {
            emitEffect('rocket', '王 炸', `${actor} · 倍数翻倍`, 2100)
            triggerShake('rocket')
          } else if (playType === 12) {
            emitEffect('bomb', '炸 弹', `${actor} · 倍数 ×2`, 1900)
            triggerShake('bomb')
          } else if (playType >= 7 && playType <= 9) {
            emitEffect('plane', PLAY_TYPE_LABEL[playType] ?? '飞机', actor, 1900)
          } else if (playType === 6) {
            emitEffect('pair-straight', '连 对', actor, 1650)
          } else if (playType === 5) {
            emitEffect('straight', '顺 子', actor, 1650)
          }

          // 检查对手是否触发报单/报双警报
          const seatView = options.view.value?.seats[latest.seat]
          if (seatView && latest.seat !== game.seat && seatView.handSize > 0 && seatView.handSize <= 2) {
            const alertKey = `${next.handId}:${latest.seat}:${seatView.handSize}`
            if (!alertedSeats.has(alertKey)) {
              alertedSeats.add(alertKey)
              sfxAlert()
              speak(voice, seatView.handSize === 1 ? '只剩一张了' : '还剩两张')
            }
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
    window.clearTimeout(effectTimer)
    window.clearTimeout(shakeTimer)
  })

  return {
    activeEffect,
    shakeLevel,
    dealWave
  }
}
