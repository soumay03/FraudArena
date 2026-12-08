export type Decision = 'ALLOW' | 'CHALLENGE' | 'BLOCK'
export type Verification = 'Pending' | 'Verified' | 'Failed'
export type Bot = {
  id: string
  name: string
  initials: string
  kind: 'Attacker' | 'Legitimate'
  description: string
  enabled: boolean
  difficulty: 'Easy' | 'Normal' | 'Hard'
  activity: number
  signals: string[]
}
export type Rule = { id: string; name: string; description: string; points: number; enabled: boolean }
export type Thresholds = { challenge: number; block: number }
export type Transaction = {
  id: string
  timestamp: number
  sender: string
  receiver: string
  device: string
  channel: string
  amount: number
  botId: string
  fraud: boolean
  decision: Decision
  score: number
  thresholds?: Thresholds
  hits: { id: string; name: string; description: string; points: number }[]
  verification?: Verification
  review?: { outcome: 'Approved' | 'Rejected'; timestamp: number; analyst: string }
}
export type Session = {
  id: string
  name: string
  started: number
  ended?: number
  transactions: Transaction[]
}
export type Workspace = {
  session: Session
  history: Session[]
  bots: Bot[]
  rules: Rule[]
  thresholds: Thresholds
  status: 'Running' | 'Paused' | 'Ended'
  cadence: number
}

export const defaultRules: Rule[] = [
  { id: 'amount', name: 'High transfer amount', description: 'Transfer amount exceeded the simulated high-value limit.', points: 40, enabled: true },
  { id: 'velocity', name: 'Transaction velocity', description: 'Multiple transfers were attempted in a short window.', points: 50, enabled: true },
  { id: 'device', name: 'Unfamiliar device', description: 'This device is unfamiliar to the sender account.', points: 30, enabled: true },
  { id: 'location', name: 'Unfamiliar location', description: 'The transfer location differs from the account baseline.', points: 25, enabled: true },
  { id: 'relationship', name: 'Account relationship', description: 'Several accounts sent payments to the same new recipient.', points: 25, enabled: true },
  { id: 'timing', name: 'Unusual timing', description: 'This transfer occurred outside the sender’s usual hours.', points: 15, enabled: true },
]
export const defaultThresholds: Thresholds = { challenge: 40, block: 70 }

const defaultBots: Bot[] = [
  { id: 'rush', name: 'Rapid Transfer', initials: 'RT', kind: 'Attacker', description: 'Generates bursts of risky synthetic transfers.', enabled: true, difficulty: 'Normal', activity: 3, signals: ['velocity', 'device', 'timing'] },
  { id: 'identity', name: 'Account Takeover', initials: 'AT', kind: 'Attacker', description: 'Exercises unfamiliar-device and location signals.', enabled: true, difficulty: 'Normal', activity: 2, signals: ['device', 'location', 'timing', 'relationship'] },
  { id: 'network', name: 'Coordinated Accounts', initials: 'CA', kind: 'Attacker', description: 'Creates a synthetic group of accounts paying the same recipient.', enabled: false, difficulty: 'Normal', activity: 2, signals: ['relationship', 'device', 'velocity'] },
  { id: 'retail', name: 'Everyday Shopper', initials: 'ES', kind: 'Legitimate', description: 'Generates small, routine retail payments.', enabled: true, difficulty: 'Normal', activity: 5, signals: ['timing', 'device'] },
  { id: 'payroll', name: 'Payroll Operator', initials: 'PO', kind: 'Legitimate', description: 'Generates recurring, higher-value business transfers.', enabled: true, difficulty: 'Normal', activity: 4, signals: ['amount', 'timing'] },
  { id: 'wallet', name: 'Peer-to-Peer User', initials: 'PP', kind: 'Legitimate', description: 'Generates routine transfers between individual accounts.', enabled: true, difficulty: 'Normal', activity: 5, signals: ['device', 'location', 'timing'] },
]

const ordinarySenders = ['Olivia Martin', 'Liam Chen', 'Amara Okafor', 'Noah Patel', 'Maya Singh', 'Harbor Payroll', 'Lucas Silva']
const ordinaryRecipients = ['Atlas Market', 'Northstar Digital', 'Studio Finch', 'Harbor Services', 'Cedar Supply']
const suspiciousSenders = ['Cameron Hayes', 'Morgan Blake', 'Riley Bennett', 'Jordan Ellis']
const suspiciousRecipients = ['Northstar Digital', 'Cedar Supply', 'Silverline Wallet']
const channels = ['Web transfer', 'Mobile transfer', 'Business portal']
const workspaceKey = 'fraud-arena-demo-v1'

function randomGenerator(seed: number) {
  let state = seed
  return () => {
    state = (Math.imul(1664525, state) + 1013904223) >>> 0
    return state / 4294967296
  }
}

function pick<T>(items: T[], random: () => number): T {
  return items[Math.floor(random() * items.length)]
}

export function generateTransaction(
  id: string,
  timestamp: number,
  bot: Bot,
  rules: Rule[],
  thresholds: Thresholds,
  random = Math.random,
): Transaction {
  const fraud = bot.kind === 'Attacker'
  const sender = pick(fraud ? suspiciousSenders : ordinarySenders, random)
  const receiver = pick(fraud ? suspiciousRecipients : ordinaryRecipients, random)
  const amount = fraud ? 400 + Math.floor(random() * 18600) : bot.id === 'payroll'
    ? 500 + Math.floor(random() ** 3 * 11400) : 12 + Math.round(random() ** 3 * 230000) / 100
  const signalProbability = fraud
    ? { Easy: 0.97, Normal: 0.87, Hard: 0.65 }[bot.difficulty]
    : { Easy: 0.02, Normal: 0.042, Hard: 0.12 }[bot.difficulty]
  const hits = rules.filter(rule => {
    if (!rule.enabled) return false
    if (rule.id === 'amount') return amount >= 10000
    if (!bot.signals.includes(rule.id)) return false
    return random() < signalProbability
  })
  const score = Math.min(100, hits.reduce((total, hit) => total + hit.points, 0))
  const decision = score >= thresholds.block ? 'BLOCK' : score >= thresholds.challenge ? 'CHALLENGE' : 'ALLOW'
  const verification = decision === 'CHALLENGE' ? pick<Verification>(
    fraud ? ['Pending', 'Pending', 'Failed'] : ['Pending', 'Verified', 'Verified'], random) : undefined
  return {
    id, timestamp, sender, receiver, amount, fraud, decision, score, verification, thresholds,
    botId: bot.id, channel: pick(channels, random),
    device: fraud && hits.some(hit => hit.id === 'device')
      ? 'DEV-00' + (bot.id === 'network' ? '6' : '9')
      : 'DEV-' + (100 + (fraud ? suspiciousSenders : ordinarySenders).indexOf(sender)),
    hits: hits.map(({ id, name, description, points }) => ({ id, name, description, points })),
  }
}

function seedSession(id: string, name: string, end: number, size: number, seed: number, archived = false): Session {
  const random = randomGenerator(seed)
  const start = end - 24 * 3600000
  const transactions: Transaction[] = []
  const hourWeights = [28, 25, 24, 39, 33, 54, 48, 63, 57, 78, 65, 80, 63, 52, 44, 62, 90, 80, 92, 71, 58, 82, 102, 86]
  const cumulative = hourWeights.reduce<number[]>((weights, weight) => [...weights, (weights.at(-1) ?? 0) + weight], [])
  let lastTimestamp = start
  for (let index = 0; index < size; index += 1) {
    const target = index / size * cumulative[cumulative.length - 1]
    const hour = cumulative.findIndex(weight => weight > target)
    const fraction = (target - (cumulative[hour - 1] ?? 0)) / hourWeights[hour]
    const timestamp = Math.max(lastTimestamp + 1, start + Math.floor((hour + fraction) * 3600000 + random() * 6500))
    lastTimestamp = timestamp
    const attackChance = archived ? 0.25 : (index > size - 6 ? 0.5 : 0.24)
    const attackerBots = defaultBots.filter(bot => bot.kind === 'Attacker' && bot.enabled)
    const legitimateBots = defaultBots.filter(bot => bot.kind === 'Legitimate')
    const bot = pick(random() < attackChance ? attackerBots : legitimateBots, random)
    const seededBot = archived && seed % 2 === 0 ? { ...bot, difficulty: 'Hard' as const } : bot
    const tx = generateTransaction(id + '-' + (1001 + index), timestamp, seededBot, defaultRules, defaultThresholds, random)
    if (tx.decision === 'CHALLENGE' && (archived || index < size - 210 || random() < 0.6)) {
      tx.verification = tx.fraud ? 'Failed' : 'Verified'
      tx.review = { outcome: tx.fraud ? 'Rejected' : 'Approved', timestamp: Math.min(end, timestamp + 180000), analyst: 'Demo analyst' }
    }
    transactions.push(tx)
  }
  return { id, name, started: start, ended: archived ? end : undefined, transactions }
}

export function loadWorkspace(): Workspace {
  try {
    const saved = localStorage.getItem(workspaceKey)
    if (saved) return JSON.parse(saved) as Workspace
  } catch {
    // A fresh demo can run when browser storage is unavailable.
  }
  const now = Date.now()
  return {
    session: seedSession('SIM-104', 'Baseline monitoring', now, 1284, 90),
    history: [
      seedSession('SIM-103', 'High-volume payments', now - 86400000, 840, 9, true),
      seedSession('SIM-102', 'Account behavior exercise', now - 2 * 86400000, 610, 18, true),
      seedSession('SIM-101', 'Retail baseline', now - 3 * 86400000, 492, 31, true),
    ],
    bots: defaultBots,
    rules: defaultRules,
    thresholds: defaultThresholds,
    status: 'Running',
    cadence: 4000,
  }
}

export function saveWorkspace(workspace: Workspace) {
  try {
    localStorage.setItem(workspaceKey, JSON.stringify(workspace))
  } catch {
    // State remains available for this browser tab.
  }
}

export function addTransaction(workspace: Workspace, timestamp: number): Workspace {
  const active = workspace.bots.filter(bot => bot.enabled)
  if (workspace.status === 'Ended' || active.length === 0) return workspace
  const weighted = active.flatMap(bot => Array<Bot>(bot.activity).fill(bot))
  const bot = pick(weighted, Math.random)
  const session = workspace.session
  const tx = generateTransaction(session.id + '-' + (1001 + session.transactions.length), timestamp, bot, workspace.rules, workspace.thresholds)
  return { ...workspace, session: { ...session, transactions: [...session.transactions, tx] } }
}

export function summarize(transactions: Transaction[]) {
  let allowed = 0, challenged = 0, blocked = 0, fraud = 0, detected = 0, falsePositives = 0, losses = 0, prevented = 0
  for (const tx of transactions) {
    if (tx.decision === 'ALLOW') allowed += 1
    if (tx.decision === 'CHALLENGE') challenged += 1
    if (tx.decision === 'BLOCK') blocked += 1

    if (tx.fraud) {
      fraud += 1
      if (tx.decision !== 'ALLOW') detected += 1
      if (tx.decision === 'ALLOW' || tx.review?.outcome === 'Approved') losses += tx.amount
      if (tx.decision === 'BLOCK' || tx.review?.outcome === 'Rejected') prevented += tx.amount
    } else if (tx.decision !== 'ALLOW') {
      falsePositives += 1
    }
  }
  const total = transactions.length
  return {
    total, allowed, challenged, blocked, fraud, detected, falsePositives, losses, prevented,
    detectionRate: fraud ? detected / fraud : null,
    falsePositiveRate: total > fraud ? falsePositives / (total - fraud) : null,
  }
}

const dollars = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', maximumFractionDigits: 0 })
const cents = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' })
const numbers = new Intl.NumberFormat('en-US')
export const money = (value: number, exact = false) => (exact ? cents : dollars).format(value)
export const count = (value: number) => numbers.format(value)
export const percent = (value: number | null, precision = 1) => value === null ? '—' : (100 * value).toFixed(precision) + '%'
export const time = (value: number) => new Date(value).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
export const date = (value: number) => new Date(value).toLocaleDateString([], { month: 'short', day: 'numeric', year: 'numeric' })
export const initials = (name: string) => name.split(' ').map(word => word[0]).slice(0, 2).join('')

export function downloadReport(session: Session) {
  const columns = ['transaction_id', 'timestamp', 'sender', 'recipient', 'amount_usd', 'decision', 'risk_score', 'synthetic_fraud', 'review_outcome', 'verification_status', 'triggered_rules']
  const rows = session.transactions.map(tx => [
    tx.id, new Date(tx.timestamp).toISOString(), tx.sender, tx.receiver, tx.amount.toFixed(2),
    tx.decision, tx.score, tx.fraud, tx.review?.outcome ?? '', tx.verification ?? '', tx.hits.map(hit => hit.name).join('; '),
  ])
  const csv = [columns, ...rows].map(row => row.map(cell => '"' + String(cell).replaceAll('"', '""') + '"').join(',')).join('\r\n')
  const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = url
  link.download = session.id.toLowerCase() + '-fraud-arena.csv'
  link.click()
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}
