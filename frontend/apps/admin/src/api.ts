export interface ApiEnvelope<T> {
  code: number
  message: string
  data: T
}

export class ApiError extends Error {
  constructor(
    public readonly code: number,
    message: string,
    public readonly status?: number
  ) {
    super(message)
  }
}

const TOKEN_KEY = 'wz_admin_token'
let onUnauthorized: ((message: string) => void) | null = null

export function setUnauthorizedHandler(handler: ((message: string) => void) | null): void {
  onUnauthorized = handler
}

export function getToken(): string {
  return localStorage.getItem(TOKEN_KEY) ?? ''
}

export function setToken(token: string): void {
  localStorage.setItem(TOKEN_KEY, token)
}

export function clearToken(): void {
  localStorage.removeItem(TOKEN_KEY)
}

export async function api<T>(path: string, init?: RequestInit): Promise<T> {
  const token = getToken()
  const response = await fetch(path, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...((init?.headers as Record<string, string>) ?? {})
    }
  })
  let payload: ApiEnvelope<T>
  try {
    payload = (await response.json()) as ApiEnvelope<T>
  } catch {
    if (response.status === 401) {
      onUnauthorized?.('登录已过期，请重新登录')
    }
    throw new ApiError(-1, '服务暂时不可用，请稍后重试', response.status)
  }
  if (response.status === 401 || payload.code === 40100) {
    onUnauthorized?.(payload.message || '登录已过期，请重新登录')
  }
  if (payload.code !== 0) {
    throw new ApiError(payload.code, payload.message || '请求失败', response.status)
  }
  return payload.data
}

export interface Policy {
  id: number
  name: string
  gameCode: string
  gameMode?: string
  targetType: string
  targetValue: string
  targetWinrateMin: number
  targetWinrateMax: number
  hitRate?: number
  maxSwaps: number
  cooldownWindow: number
  cooldownMax: number
  dailyQuota: number
  priority: number
  active: boolean
}

export interface PolicyHitStats {
  policyId: number
  todayHits: number
  sevenDayHits: number
  settledHits: number
  targetWins: number
  actualWinrate: number | null
}

export interface PolicyPlayerOption {
  id: string
  username: string
  nickname: string
  status: string
  coin: number
}

export interface Stats {
  hands: number
  sessions: number
  syntheticSessions: number
  plays: number
  activePolicies: number
  killSwitchEnabled: boolean
}

export interface PreviewResult {
  killSwitchEnabled: boolean
  userId: number
  totalGames: number
  gameMode?: string
  hit: boolean
  policyId?: number
  policyName?: string
  policyGameMode?: string
  targetWinrate?: number[]
  hitRate?: number
  maxSwaps?: number
}

export interface ReplayPlayer {
  seatNo: number
  userId: number | null
  username: string | null
  nickname: string | null
}

export interface ReplayAction {
  seq: number
  seatNo: number
  playType: string
  cards: string[]
  isPass: boolean
  bidScore: number | null
  source: string
  createdAt: string | null
}

export interface ReplayResult {
  handId: string
  tableId: number
  roundNo: number
  gameMode?: string
  status: string
  landlordSeat: number
  seed: string
  commit: string
  swaps: Array<{ targetSeat: number; targetOut: string; donorSeat: number; donorIn: string }>
  hands: string[][]
  bottom: string[]
  players: ReplayPlayer[]
  actions: ReplayAction[]
}

export interface AuditRecord {
  id: string
  action: string
  policy_id: number | null
  hand_id: string | null
  user_id: number | null
  actor: string
  detail: string | null
  created_at: string
}

export interface AuditPage {
  items: AuditRecord[]
  total: number
  actions: string[]
}

export interface AlertRecord {
  id: string
  user_id: string
  nickname: string | null
  sample_count: number
  ks_statistic: number
  p_value: number
  preliminary?: boolean
  created_at: string
}

export interface TrendPoint {
  date: string
  hands: number
  sessions: number
  synthetic: number
  plays: number
}

export interface HandRow {
  id: string
  table_id: string
  round_no: number
  game_mode?: string
  status: string
  landlord_seat: number | null
  multiplier: number
  base_score: number
  started_at: string
  ended_at: string | null
  player_count: number
  synthetic_count: number
  players: string | null
}

export interface HandPage {
  items: HandRow[]
  total: number
}

export interface SysUser {
  id: string
  username: string
  nickname: string
  email: string | null
  role: string
  roles: string[]
  status: string
  coin: number
  createdAt: string | null
  lastLoginAt: string | null
}

export interface CoinLedgerEntry {
  id: string
  userId: number
  delta: number
  balanceAfter: number
  source: string
  gameCode?: string | null
  bizId?: string | null
  tableId: number | null
  handId: number | null
  roundNo: number | null
  operator: string | null
  remark: string | null
  createdAt: string | null
}

export interface RechargeApplicationRow {
  id: string
  applyNo: string
  userId: string
  username: string | null
  nickname: string | null
  packageCode: string
  packageName: string
  amountFen: number
  coin: number
  status: string
  agreementVersion: string
  agreedAt: string | null
  remark: string | null
  reviewRemark: string | null
  reviewer: string | null
  reviewedAt: string | null
  createdAt: string | null
}

export interface RechargeSummary {
  pending: number
  approvedToday: number
  rejectedToday: number
  coinToday: number
  total: number
}

export interface RechargeApplicationPage {
  items: RechargeApplicationRow[]
  total: number
  summary: RechargeSummary
}

export interface AdminGameItem {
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
  rounds: number
  uniquePlayers: number
  totalBet: number
  totalPayout: number
  houseNet: number
  actualRtp: number
}

export interface LotteryAdminIssue {
  issueId: string
  issueNo: string
  status: string
  closeAt: string | null
  drawAt: string | null
  settledAt: string | null
  redBalls: number[]
  blueBall: number | null
  ticketCount: number
  totalBet: number
  totalPayout: number
  winnerCount: number
}

export interface MahjongAdminTable {
  tableId: string
  roomCode: string
  status: string
  roundNo: number
  baseScore: number
  practice: boolean
  humans: number
  occupied: number
}

export interface MahjongAdminMatch {
  id: number
  roomCode: string
  roundNo: number
  practice: boolean
  baseScore: number
  winType: string
  fanSummary: string | null
  multiplier: number
  endedAt: string | null
}

export interface RouletteAdminRound {
  roundId: string
  roundNo: string
  status: string
  settledAt: string | null
  winningNumber: number | null
  winningColor: string | null
  betCount: number
  totalBet: number
  totalPayout: number
  winnerCount: number
}

export interface RoleOption {
  code: string
  name: string
  builtIn: boolean
}

export interface RbacRole extends RoleOption {
  description: string | null
  adminRole: boolean
  permissions: string[]
}

export interface RbacPermission {
  code: string
  name: string
  groupCode: string
  sensitive: boolean
  description: string | null
}

export interface AdminSession {
  token?: string
  userId: number
  nickname: string
  role: string
  roles: string[]
  permissions: string[]
  admin: boolean
  email?: string | null
}

export interface UserPage {
  items: SysUser[]
  total: number
  superAdmins: number
}

export interface UserHandRow {
  id: string
  table_id: string
  round_no: number
  game_mode?: string
  status: string
  multiplier: number
  started_at: string
  is_synthetic: number
  deal_policy_id: number | null
}

export interface UserDetail {
  user: SysUser
  permissions?: string[]
  sessions: number
  alerts: number
  recentHands: UserHandRow[]
  coinLedger: CoinLedgerEntry[]
}

export interface OnlineTable {
  id: string
  roomCode: string
  status: string
  roundNo: number
  baseScore: number
  gameMode?: string
  seats: Array<{
    seat: number
    occupied: boolean
    userId: number | null
    nickname: string | null
    online: boolean
    ready: boolean
    score: number
  }>
}

export interface SystemInfo {
  uptimeSeconds: number
  heapUsedMb: number
  heapMaxMb: number
  threads: number
  tablesOnline: number
  superAdmins: number
  javaVersion: string
}

export interface AiBotConfig {
  enabled: boolean
  disguiseTables: boolean
  targetOnline: number
  activityLevel: 'LOW' | 'NORMAL' | 'HIGH'
  enabledGames: string[]
  updatedBy?: string
  updatedAt?: string
}

export interface AiBotRow {
  userId: string
  username: string
  nickname: string
  style: 'CONSERVATIVE' | 'NORMAL' | 'BOLD'
  preferredGames: string[]
  active: boolean
  online: boolean
  currentGame: string | null
  pendingGame?: string | null
  coin: number
  roundsPlayed: number
  lastGame: string | null
  lastActionAt: string | null
}

export interface AiBotsStatus {
  config: AiBotConfig
  schedulerEnabled?: boolean
  pendingHands?: number
  totalBots: number
  activeBots: number
  onlineBots: number
  totalSimulatedRounds: number
  onlineByGame: Record<string, number>
  roundsByGame: Record<string, number>
  bots: AiBotRow[]
}

export interface AiBurstResult {
  executedActions: number
  byGame: Record<string, number>
  skippedByGame?: Record<string, string>
  status?: 'DONE' | 'BUSY' | 'PAUSED' | 'TABLES_ONLY'
}
