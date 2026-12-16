import type { ReplayAction, ReplayResult } from '../api'

const SUITS: Record<string, string> = { S: '♠', H: '♥', C: '♣', D: '♦' }

export function formatTime(value?: string | null): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(5, 16)
}

export function shortDate(date: string): string {
  return date.slice(5)
}

export function formatNumber(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return '—'
  return value.toLocaleString('zh-CN')
}

export function ddzzModeLabel(mode?: string | null): string {
  return mode === 'NO_SHUFFLE' ? '不洗牌模式' : '经典模式'
}

export function policyModeLabel(mode?: string | null): string {
  if (mode === 'CLASSIC') return '经典模式'
  if (mode === 'NO_SHUFFLE') return '不洗牌模式'
  return '全部模式'
}

export function statusLabel(status?: string | null): string {
  switch (status) {
    case 'ACTIVE': return '正常'
    case 'BANNED': return '已封禁'
    case 'WAITING': return '等待中'
    case 'PLAYING': return '对局中'
    case 'SETTLING':
    case 'SETTLE': return '结算中'
    case 'SETTLED': return '已结算'
    case 'OPEN': return '待开奖'
    case 'DRAWING': return '开奖中'
    case 'BETTING': return '投注中'
    case 'PAUSED': return '已停用'
    case 'DRAW': return '流局'
    default: return status || '—'
  }
}

export function auditActionLabel(action: string): string {
  switch (action) {
    case 'CREATE': return '创建策略'
    case 'UPDATE': return '更新策略'
    case 'ACTIVE': return '启用策略'
    case 'PAUSED': return '停用策略'
    case 'KILL_SWITCH': return '干预总开关'
    case 'GAME_CONFIG': return '调整游戏配置'
    case 'GAME_RULE': return '规则变更'
    case 'LOTTERY_DRAW_NOW': return '双色球立即开奖'
    case 'MAHJONG_DISSOLVE': return '解散麻将房'
    case 'ROULETTE_SETTLE_NOW': return '轮盘立即结算'
    case 'RECHARGE_APPROVE': return '通过充值申请'
    case 'RECHARGE_REJECT': return '拒绝充值申请'
    case 'USER_ACTIVE': return '解除封禁'
    case 'USER_BANNED': return '封禁用户'
    case 'USER_COIN': return '调整蛙币'
    case 'USER_ROLES': return '调整角色'
    case 'USER_RESET_PASSWORD': return '发送重置邮件'
    case 'TABLE_DISSOLVE': return '解散牌桌'
    case 'ROLE_CREATE': return '创建角色'
    case 'ROLE_UPDATE': return '更新角色'
    case 'ROLE_DELETE': return '删除角色'
    default: return action
  }
}

export function playSourceLabel(source: string): string {
  switch (source) {
    case 'HUMAN': return '玩家'
    case 'BOT': return '机器人'
    case 'TIMEOUT': return '超时'
    default: return source
  }
}

export function mahjongWinTypeLabel(value: string): string {
  switch (value) {
    case 'ZIMO': return '自摸'
    case 'DISCARD': return '点炮'
    case 'DRAW': return '流局'
    default: return value
  }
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
  if (seconds < 86400) return `${Math.floor(seconds / 3600)} 小时 ${Math.floor((seconds % 3600) / 60)} 分钟`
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
  if (policy.targetType === 'USER_GROUP') return `用户分组：${policy.targetValue || '未填写'}`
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
