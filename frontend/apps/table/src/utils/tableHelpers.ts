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
  const step = total > 17 ? 0.38 : 0.55
  const rot = (index - middle) * step
  return {
    '--rot': `${rot.toFixed(2)}deg`,
    '--z': String(index + 1)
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

export interface DetectedCombo {
  type: number
  mainRank: number
  length: number
  label: string
  special: 'rocket' | 'bomb' | 'plane' | 'straight' | 'normal'
}

/**
 * 本地精准识别斗地主合法牌型（逻辑与后端 PlayParser 保持一致）。
 */
export function evaluateSelection(codes: string[]): DetectedCombo | null {
  const n = codes.length
  if (n === 0) return null

  const seen = new Set<string>()
  const counts = new Array<number>(18).fill(0)
  for (const code of codes) {
    if (seen.has(code)) return null
    seen.add(code)
    const v = cardValue(code)
    if (v < 3 || v > 17) return null
    counts[v] += 1
  }

  let distinct = 0
  for (let r = 3; r <= 17; r++) {
    if (counts[r] > 0) distinct += 1
  }
  const rankWithCount = (target: number) => {
    for (let r = 3; r <= 17; r++) {
      if (counts[r] === target) return r
    }
    return -1
  }
  const ranksWithCount = (arr: number[], target: number) => {
    let total = 0
    for (let r = 3; r <= 17; r++) {
      if (arr[r] === target) total += 1
    }
    return total
  }
  const distinctIn = (arr: number[]) => {
    let total = 0
    for (let r = 3; r <= 17; r++) {
      if (arr[r] > 0) total += 1
    }
    return total
  }

  // 王炸
  if (n === 2 && counts[16] === 1 && counts[17] === 1) {
    return { type: 13, mainRank: 17, length: 2, label: '王炸', special: 'rocket' }
  }
  // 炸弹
  if (n === 4 && distinct === 1) {
    return { type: 12, mainRank: rankWithCount(4), length: 4, label: '炸弹', special: 'bomb' }
  }
  // 单张
  if (n === 1) {
    return { type: 0, mainRank: rankWithCount(1), length: 1, label: '单张', special: 'normal' }
  }
  // 对子
  if (n === 2 && distinct === 1) {
    return { type: 1, mainRank: rankWithCount(2), length: 2, label: '对子', special: 'normal' }
  }
  // 三张
  if (n === 3 && distinct === 1) {
    return { type: 2, mainRank: rankWithCount(3), length: 3, label: '三张', special: 'normal' }
  }

  // 三带一 / 三带二
  const tripleRank = rankWithCount(3)
  if (n === 4 && tripleRank > 0) {
    return { type: 3, mainRank: tripleRank, length: 4, label: '三带一', special: 'normal' }
  }
  if (n === 5 && tripleRank > 0 && rankWithCount(2) > 0) {
    return { type: 4, mainRank: tripleRank, length: 5, label: '三带二', special: 'normal' }
  }

  // 顺子 (5+ 连续单张，3~A)
  if (n >= 5 && distinct === n) {
    let min = 0
    let max = 0
    let ok = true
    for (let r = 3; r <= 17; r++) {
      if (counts[r] === 0) continue
      if (r > 14) {
        ok = false
        break
      }
      if (min === 0) min = r
      max = r
    }
    if (ok && max - min + 1 === n) {
      return { type: 5, mainRank: max, length: n, label: `${n}张顺子`, special: 'straight' }
    }
  }

  // 连对 (3+ 连续对子，3~A)
  if (n >= 6 && n % 2 === 0 && distinct * 2 === n && distinct >= 3) {
    let min = 0
    let max = 0
    let ok = true
    for (let r = 3; r <= 17; r++) {
      if (counts[r] === 0) continue
      if (r > 14 || counts[r] !== 2) {
        ok = false
        break
      }
      if (min === 0) min = r
      max = r
    }
    if (ok && max - min + 1 === distinct) {
      return { type: 6, mainRank: max, length: n, label: `${distinct}连对`, special: 'straight' }
    }
  }

  // 四带二 / 四带两对
  const fourRank = rankWithCount(4)
  if (n === 6 && fourRank > 0) {
    return { type: 10, mainRank: fourRank, length: 6, label: '四带二', special: 'normal' }
  }
  if (n === 8 && fourRank > 0) {
    const left = counts.slice()
    left[fourRank] -= 4
    if (distinctIn(left) === 2 && ranksWithCount(left, 2) === 2) {
      return { type: 11, mainRank: fourRank, length: 8, label: '四带两对', special: 'normal' }
    }
  }

  // 飞机（不带 / 带单 / 带对，禁止翅膀与机身点数重叠）
  const triples: number[] = []
  for (let r = 3; r <= 14; r++) {
    if (counts[r] >= 3) triples.push(r)
  }
  if (triples.length >= 2) {
    for (let start = triples.length - 2; start >= 0; start--) {
      for (let end = triples.length - 1; end > start; end--) {
        const bodySize = end - start + 1
        if (bodySize < 2) continue
        if (triples[end] - triples[start] + 1 !== bodySize) continue

        const left = counts.slice()
        for (let idx = start; idx <= end; idx++) {
          left[triples[idx]] -= 3
        }
        let wingOverlapsBody = false
        for (let idx = start; idx <= end; idx++) {
          if (left[triples[idx]] > 0) {
            wingOverlapsBody = true
            break
          }
        }
        if (wingOverlapsBody) continue

        let leftSize = 0
        for (let r = 3; r <= 17; r++) leftSize += left[r]
        const mainRank = triples[end]
        if (leftSize === 0) {
          return { type: 7, mainRank, length: n, label: '飞机', special: 'plane' }
        }
        if (leftSize === bodySize) {
          return { type: 8, mainRank, length: n, label: '飞机带单', special: 'plane' }
        }
        if (leftSize === bodySize * 2 && ranksWithCount(left, 2) === bodySize) {
          return { type: 9, mainRank, length: n, label: '飞机带对', special: 'plane' }
        }
      }
    }
  }

  return null
}

/**
 * 判断候选牌型能否压过上家出牌（与后端 PlayRules.canBeat 一致）。
 */
export function canBeatPlay(selectedCodes: string[], lastPlayCodes: string[]): boolean {
  const candidate = evaluateSelection(selectedCodes)
  if (!candidate) return false
  if (!lastPlayCodes.length) return true

  const previous = evaluateSelection(lastPlayCodes)
  if (!previous) return true

  if (candidate.type === 13) return previous.type !== 13
  if (previous.type === 13) return false
  if (candidate.type === 12 && previous.type !== 12) return true
  if (previous.type === 12 && candidate.type !== 12) return false
  if (candidate.type !== previous.type) return false
  if (candidate.length !== previous.length) return false
  return candidate.mainRank > previous.mainRank
}
