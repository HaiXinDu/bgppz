import type { SeatView, SwapView } from '../game'

export const CHAT_PHRASES = [
  '快点吧，我等的花儿都谢了',
  '你是 GG 还是 MM',
  '和你合作真是太愉快了',
  '不好意思，我要离开一会',
  '不要吵了，专心玩吧',
  '你的牌打得也太好了',
  '大家好，很高兴见到各位',
  '倒茶'
]

export const CHAT_EMOJIS = ['👍', '😂', '👏', '💣', '☕', '🌹']

export const PLAY_TYPE_LABEL: Record<number, string> = {
  0: '单张',
  1: '对子',
  2: '三张',
  3: '三带一',
  4: '三带二',
  5: '顺子',
  6: '连对',
  7: '飞机',
  8: '飞机带单',
  9: '飞机带对',
  10: '四带二',
  11: '四带两对',
  12: '炸弹',
  13: '王炸'
}

export const RANK_ROWS = [
  { key: '3', label: '3', max: 4 },
  { key: '4', label: '4', max: 4 },
  { key: '5', label: '5', max: 4 },
  { key: '6', label: '6', max: 4 },
  { key: '7', label: '7', max: 4 },
  { key: '8', label: '8', max: 4 },
  { key: '9', label: '9', max: 4 },
  { key: '10', label: '10', max: 4 },
  { key: 'J', label: 'J', max: 4 },
  { key: 'Q', label: 'Q', max: 4 },
  { key: 'K', label: 'K', max: 4 },
  { key: 'A', label: 'A', max: 4 },
  { key: '2', label: '2', max: 4 },
  { key: 'SJ', label: '小王', max: 1 },
  { key: 'BJ', label: '大王', max: 1 }
]

export function cardValue(code: string): number {
  if (code === 'JB') return 16
  if (code === 'JR') return 17
  const rank = code.slice(1)
  const values: Record<string, number> = { J: 11, Q: 12, K: 13, A: 14, '2': 15 }
  return values[rank] ?? Number(rank)
}

export function sortHand(hand: string[]): string[] {
  return [...hand].sort((a, b) => cardValue(b) - cardValue(a))
}

export function cardFanStyle(index: number, total: number): Record<string, string> {
  const middle = (total - 1) / 2
  const step = total > 17 ? 0.72 : 1.15
  const rot = (index - middle) * step
  return {
    '--rot': `${rot.toFixed(2)}deg`,
    '--z': String(index + 1),
    '--overlap': total > 17 ? '44px' : total > 12 ? '36px' : '28px'
  }
}

export function ringOffset(acting: boolean, remaining: number): number {
  const circumference = 182.2
  if (!acting) return circumference
  const left = Math.min(20, Math.max(0, remaining))
  return circumference * (1 - left / 20)
}

export function swapLabel(swap: SwapView): string {
  const donor = swap.donorSeat >= 0 ? `座位 ${swap.donorSeat + 1}` : '底牌'
  return `座位 ${swap.targetSeat + 1} ${swap.targetOut} ⇄ ${donor} ${swap.donorIn}`
}

export function isBotSeat(seat: SeatView | null | undefined): boolean {
  if (!seat) return false
  if (typeof seat.aiBot === 'boolean') return seat.aiBot
  return (seat.nickname ?? '').startsWith('机器人')
}

export function detectSmartCombo(selectedCount: number, rangeCodes: string[]): string[] | null {
  if (selectedCount !== 0 || rangeCodes.length < 5) return null
  const byRank = new Map<number, string[]>()
  let minR = 99
  let maxR = 0
  for (const code of rangeCodes) {
    const val = cardValue(code)
    if (val < 3 || val > 14) return null
    minR = Math.min(minR, val)
    maxR = Math.max(maxR, val)
    const list = byRank.get(val) ?? []
    list.push(code)
    byRank.set(val, list)
  }
  const span = maxR - minR + 1
  if (rangeCodes.length <= span) return null
  for (let r = minR; r <= maxR; r++) {
    if (!byRank.has(r)) return null
  }
  const allAtLeastTwo = Array.from({ length: span }, (_, i) => byRank.get(minR + i)!.length >= 2).every(Boolean)
  if (span >= 3 && allAtLeastTwo) {
    const picked: string[] = []
    for (let r = maxR; r >= minR; r--) {
      picked.push(...byRank.get(r)!.slice(0, 2))
    }
    return picked
  }
  if (span >= 5) {
    const picked: string[] = []
    for (let r = maxR; r >= minR; r--) {
      picked.push(byRank.get(r)![0])
    }
    return picked
  }
  return null
}
