export interface GameRuleVersion {
  id: string
  version: number
  rules: Record<string, unknown>
  rulesHash: string
  createdBy: string
  createdAt: string
  reason: string
}

export interface GameRuleState {
  gameCode: string
  runtimeIntegrated: boolean
  draft: { revision: number; rules: Record<string, unknown> } | null
  activeRevision: number
  active: GameRuleVersion | null
  defaults: Record<string, unknown>
}

export interface GameRuleValidation {
  rulesHash: string
  rules: Record<string, unknown>
}

export interface RulePreview extends GameRuleValidation {
  gameCode: string
  strategy: string
  seed: string | null
  rounds: number
  betAmount: number
  payoutLimit: number
  totalBet: number
  totalPayout: number
  rtp: number | null
  winRate: number | null
  maxPayout: number
  capReached: boolean
  elapsedMs: number
}

export interface RuleVersionReport {
  gameCode: string
  strategy: string
  referenceMethod: string
  betAmount: number | null
  payoutLimit: number
  versions: Array<{
    version: number
    rounds: number
    totalBet: number
    totalPayout: number
    actualRtp: number | null
    expectedRtp: number | null
  }>
}

export const formatRtp = (value: number | null) => value == null ? '—' : value.toFixed(2) + '%'
