export interface FanGuideItem {
  name: string
  fan: string
  rule: string
}

export interface MahjongConfigView {
  gameCode: string
  name: string
  enabled: boolean
  minBet: number
  maxBet: number
  maxPayout: number
  basePresets: number[]
  fanGuide: FanGuideItem[]
}

export interface WaitingTableSummary {
  tableId: string
  roomCode: string
  baseScore: number
  seated: number
  humans: number
}

export interface MeldView {
  type: string
  tile: string
  fromSeat: number
}

export interface SeatView {
  seat: number
  occupied: boolean
  nickname: string | null
  robot: boolean
  ready: boolean
  score: number
  handSize: number
  hand: string[]
  melds: MeldView[]
  discards: string[]
  delta: number
}

export interface MahjongTableView {
  tableId: string
  roomCode: string
  status: 'WAITING' | 'PLAYING' | 'SETTLED' | string
  baseScore: number
  practice: boolean
  roundNo: number
  mySeat: number
  dealerSeat: number
  matchId: string | null
  phase: 'WAITING' | 'PLAYING' | 'CLAIMING' | 'SETTLED' | string
  currentSeat: number
  wallRemaining: number
  lastDrawnTile: string | null
  lastDiscardSeat: number | null
  lastDiscardTile: string | null
  canZimo: boolean
  legalKongs: string[]
  pendingActions: string[]
  tingTiles: string[]
  winnerSeat: number | null
  loserSeat: number | null
  winType: string | null
  fanNames: string[]
  multiplier: number
  turnDeadlineMs: number
  serverTimeMs: number
  seedCommit: string | null
  serverSeed: string | null
  myCoin: number | null
  seats: SeatView[]
}

export interface HandEntry {
  code: string
  idx: number
  isDrawn: boolean
}

export const WINDS = ['东', '南', '西', '北'] as const

const CN_NUMS = ['一', '二', '三', '四', '五', '六', '七', '八', '九']
const SUIT_LABEL: Record<string, string> = { W: '万', T: '条', B: '筒' }

export function tileFullLabel(code: string): string {
  const n = Number(code.slice(1))
  const rankText = CN_NUMS[n - 1] ?? code.slice(1)
  return rankText + (SUIT_LABEL[code[0]] ?? code[0])
}

export function claimLabel(action: string): string {
  switch (action) {
    case 'HU':
      return '胡'
    case 'KONG':
      return '明杠'
    case 'PONG':
      return '碰'
    case 'PASS':
      return '过'
    default:
      return action
  }
}
