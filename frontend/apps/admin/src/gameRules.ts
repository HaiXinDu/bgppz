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
