import type { ReplayAction, ReplayResult } from '../api'

const SUITS: Record<string, string> = { S: '♠', H: '♥', C: '♣', D: '♦' }

export function formatTime(value?: string | null): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(5, 16)
}

export function shortDate(date: string): string {
  return date.slice(5)
}

export function percent(value: number): string {
  return (value * 100).toFixed(1) + '%'
}

export function toPct(value: number): number {
  return Math.round(value * 1000) / 10
}

export function formatUptime(seconds: number): string {
  if (seconds < 60) return `${seconds} 秒`
  if (seconds < 3600) return `${Math.floor(seconds / 60)} 分钟`
  if (seconds < 86400) return `${Math.floor(seconds / 3600)} 小时 ${Math.floor((seconds % 3600) / 60)} 分`
  return `${Math.floor(seconds / 86400)} 天 ${Math.floor((seconds % 86400) / 3600)} 小时`
}

export function cardText(code: string): string {
  if (code === 'JB') return '小王'
  if (code === 'JR') return '大王'
  const suit = SUITS[code[0]] ?? code[0]
  return `${suit}${code.slice(1)}`
}

export function cardRed(code: string): boolean {
  return code.startsWith('H') || code.startsWith('D') || code === 'JR'
}

export function replaySeatLabel(seatNo: number, replay: ReplayResult | null): string {
  const player = replay?.players?.find((item) => item.seatNo === seatNo)
  return player?.nickname || player?.username || `座位 ${seatNo}`
}

export function actionLabel(action: ReplayAction): string {
  if (action.playType === 'BID') {
    return action.bidScore && action.bidScore > 0 ? `叫 ${action.bidScore} 分` : '不叫'
  }
  return action.isPass ? '不出' : action.cards.map(cardText).join(' ')
}

export function coinSourceLabel(source: string): string {
  switch (source) {
    case 'REGISTER_BONUS': return '注册赠送'
    case 'ENTRY': return '开局底注'
    case 'SETTLE': return '对局结算'
    case 'REFUND': return '底注退回'
    case 'GAME_BET': return '游戏下注'
    case 'GAME_WIN': return '游戏派奖'
    case 'BLACKJACK_BET': return '21点下注'
    case 'BLACKJACK_DOUBLE': return '21点双倍'
    case 'BLACKJACK_WIN': return '21点派奖'
    case 'HOLDEM_ANTE': return '德州盲注'
    case 'HOLDEM_BET': return '德州加注'
    case 'HOLDEM_WIN': return '德州派奖'
    case 'RECHARGE': return '充值到账'
    case 'ADMIN_ADJUST': return '后台调整'
    default: return source
  }
}

export function parseUserIds(raw: string): string[] {
  const seen = new Set<string>()
  const result: string[] = []
  for (const part of raw.split(',')) {
    const id = part.trim()
    if (/^[1-9]\d*$/.test(id) && !seen.has(id)) {
      seen.add(id)
      result.push(id)
    }
  }
  return result
}

export function formatPolicyTarget(
  policy: { targetType: string; targetValue: string },
  cache: Record<string, { nickname: string }> = {}
): string {
  if (policy.targetType === 'NEWBIE') {
    return `新手前 ${policy.targetValue || '?'} 局`
  }
  if (policy.targetType === 'USER') {
    const ids = parseUserIds(policy.targetValue)
    if (!ids.length) return '指定玩家（未选择）'
    const labels = ids.map((id) => cache[id]?.nickname ?? `#${id}`)
    return `指定玩家：${labels.join('、')}`
  }
  if (policy.targetType === 'ALL') return '全部玩家'
  return `${policy.targetType} · ${policy.targetValue}`
}

export function strengthLevelLabel(min: number, max: number): string {
  const avg = (min + max) / 2
  if (avg >= 0.68) return '超强王炸牌'
  if (avg >= 0.58) return '明显好牌'
  if (avg > 0.5) return '小幅好牌'
  return '均衡控牌'
}

export function hitOutOfTenLabel(pct: number): string {
  const safe = Math.max(0, Math.min(100, Math.round(pct)))
  if (safe >= 100) return '满足条件局局给好牌'
  const perTen = (safe / 10).toFixed(safe % 10 === 0 ? 0 : 1)
  return `大约每 10 局有 ${perTen} 局拿到好牌`
}

export function formatFreqText(cooldownWindow: number, cooldownMax: number): string {
  if (cooldownMax >= cooldownWindow) return '不限连发'
  return `每 ${cooldownWindow} 局最多 ${cooldownMax} 次`
}
