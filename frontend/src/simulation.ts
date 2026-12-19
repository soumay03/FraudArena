export type Decision = 'ALLOW' | 'CHALLENGE' | 'BLOCK'
export type Settlement = 'COMPLETED' | 'PENDING' | 'BLOCKED' | 'FAILED' | 'REJECTED' | 'EXPIRED'
export type Difficulty = 'EASY' | 'NORMAL' | 'HARD'
export const MAX_TICKS_PER_SECOND = 20
export type Status = 'READY' | 'RUNNING' | 'PAUSED' | 'STOPPED' | 'COMPLETED'
export type Session = {
  id: string; name: string; difficulty: Difficulty; currentTick: number
  maxTicks: number; ticksPerSecond: number; status: Status; createdAt: string; resetFrom: string | null
}
export type Page = { page: number; size: number; totalElements: number; totalPages: number }
export type SessionPage = Page & { simulations: Session[] }
export type Account = { id: number; ownerName: string; balance: number }
export type Hit = { ruleId: string; points: number; explanation: string }
export type Transaction = {
  id: number; senderId: number; receiverId: number; amount: number; createdAt: string
  status: Settlement; fraudDecision: { outcome: Decision; score: number; triggeredRules: Hit[] }
  verifiedAt: string | null; challengeExpiresAt: string | null; failureReason: string | null
  deviceId: string | null; locationCode: string | null; decisionLatencyNanos: number | null
  challengeThreshold: number | null; blockThreshold: number | null
}
export type TransferPage = Page & { transactions: Transaction[] }
export type Audit = { action: string; actor: string; fromStatus: Settlement | null; toStatus: Settlement; occurredAt: string; detail: string | null }
export type Bot = { slot: number; profile: string; accountId: number; attacker: boolean; enabled: boolean; difficulty: Difficulty; frequency: number; intensity: number }
export type Policy = { challengeThreshold: number; blockThreshold: number; weights: Record<string, number> }
export type BotUpdate = Pick<Bot, 'enabled' | 'frequency' | 'intensity' | 'difficulty'>
export type Settings = { policy: Policy; defaults: Policy; bots: Bot[]; botDefaults: Record<number, BotUpdate> }
export type Metrics = {
  attempts: number; pendingChallenges: number; truePositives: number; trueNegatives: number; falsePositives: number; falseNegatives: number
  precision: number | null; recall: number | null; f1Score: number | null; detectionAccuracy: number | null
  falsePositiveRate: number | null; balancedScore: number | null; averageDecisionLatencyMs: number | null; latencySamples: number
  attemptedAmount: number; settledAmount: number; fraudLossAmount: number; preventedFraudAmount: number
  decisions: Partial<Record<Decision, number>>; settlementStatuses: Partial<Record<Settlement, number>>
}
export type Report = {
  simulationId: string; overall: Metrics; bots: { slot: number; metrics: Metrics }[]
  rules: { ruleId: string; hits: number; precision: number | null }[]
  volume: { at: string; attempts: number; flagged: number; allowed?: number; challenged?: number; blocked?: number }[]
}

export const money = (value: number) => new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' }).format(value)
export const count = (value: number) => value.toLocaleString()
export const percent = (value: number | null) => value === null ? '—' : (100 * value).toFixed(1) + '%'
export const time = (value: string | number) => new Date(value).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' })
export const date = (value: string | number) => new Date(value).toLocaleDateString([], { month: 'short', day: 'numeric', year: 'numeric' })
export const title = (value: string) => value.toLowerCase().replaceAll('_', ' ').replace(/^./, letter => letter.toUpperCase())
export const initials = (name: string) => name.split(' ').map(word => word[0]).slice(0, 2).join('')
export const finished = (session: Session) => session.status === 'STOPPED' || session.status === 'COMPLETED'
export const accountName = (accounts: Account[], id: number) => accounts.find(account => account.id === id)?.ownerName ?? 'Account ' + id
