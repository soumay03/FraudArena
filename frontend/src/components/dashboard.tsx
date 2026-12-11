import { ArrowDownLeft, ArrowRight, ArrowUpRight, ArrowLeftRight, CircleAlert, SearchX } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import type { ReactNode } from 'react'
import { Card } from './ui/card'
import { cn } from '@/lib/utils'
import { accountName, initials, money, time, title, type Account, type Decision, type Page, type Transaction } from '@/simulation'

import { Button } from './ui/button'

export const decisionNames: Record<Decision, string> = { ALLOW: 'Allowed', CHALLENGE: 'Challenged', BLOCK: 'Blocked' }
export const decisionTones: Record<Decision, string> = { ALLOW: 'teal', CHALLENGE: 'amber', BLOCK: 'rose' }

export function Badge({ children, tone = 'neutral', dot = false }: { children: ReactNode; tone?: string; dot?: boolean }) {
  return <span className={cn('badge', 'tone-' + tone)}>{dot && <i />}{children}</span>
}
export function DecisionBadge({ decision }: { decision: Decision }) {
  return <Badge tone={decisionTones[decision]} dot>{decisionNames[decision]}</Badge>
}
export function Risk({ tx }: { tx: Transaction }) {
  return <span className={'risk tone-' + decisionTones[tx.fraudDecision.outcome]}><span aria-hidden="true"><i style={{ width: tx.fraudDecision.score + '%' }} /></span>{tx.fraudDecision.score}</span>
}
export function StatusBadge({ status }: { status: string }) {
  const label = title(status)
  const tone = ['Completed', 'Verified', 'Approved', 'Running', 'Enabled'].includes(label) ? 'teal'
    : ['Expired', 'Blocked', 'Failed', 'Rejected'].includes(label) ? 'rose' : ['Paused', 'Pending'].includes(label) ? 'amber' : 'neutral'
  return <Badge tone={tone} dot>{label}</Badge>
}

export function PageHeading({ title, description, actions }: { title: string; description: string; actions?: ReactNode }) {
  const accentStart = title.lastIndexOf(' ') + 1
  return <div className="page-heading">
    <div><h1 tabIndex={-1}>{title.slice(0, accentStart)}<span>{title.slice(accentStart)}</span></h1><p>{description}</p></div>
    {actions && <div className="heading-actions">{actions}</div>}
  </div>
}
export function PanelHeader({ title, description, action }: { title: string; description?: string; action?: ReactNode }) {
  return <div className="panel-header">
    <div><h2>{title}</h2>{description && <p>{description}</p>}</div>{action && <div className="panel-action">{action}</div>}
  </div>
}
export function Metric({ label, value, note, tone, icon: Icon, change }: {
  label: string; value: string; note: string; tone: string; icon: LucideIcon; change?: number;
}) {
  return <Card className={'metric-card tone-' + tone}>
    <div className="metric-top"><div className="metric-icon"><Icon size={18} /></div><h2>{label}</h2></div>
    <div className="metric-main">{value}</div>
    <div className="metric-note">{change !== undefined && <span className="metric-change">
      {change >= 0 ? <ArrowUpRight size={13} /> : <ArrowDownLeft size={13} />}{Math.abs(change).toFixed(1)}%
    </span>}{note}</div>
  </Card>
}
export function Empty({ title, detail }: { title: string; detail?: string }) {
  return <div className="empty"><SearchX size={21} /><strong>{title}</strong>{detail && <p>{detail}</p>}</div>
}

export function TransactionTable({ transactions, accounts, onOpen, showVerification = false, actionLabel = 'Investigate' }: {
  transactions: Transaction[]; accounts: Account[]; onOpen: (tx: Transaction) => void; showVerification?: boolean; actionLabel?: string;
}) {
  if (!transactions.length) return <Empty title="No transactions found" detail="Transactions matching this view will appear here." />
  return <div className="table-wrap"><table>
    <thead><tr><th scope="col">Transaction</th><th scope="col">Account</th><th scope="col">Amount</th><th scope="col">Risk score</th>
      <th scope="col">{showVerification ? 'Verification' : 'Decision'}</th><th scope="col">Settlement</th><th scope="col">Virtual time</th><th scope="col"><span className="sr-only">Open transaction</span></th></tr></thead>
    <tbody>{transactions.map(tx => <tr key={tx.id}>
      <td><button className="transaction-link" onClick={() => onOpen(tx)}>
        <span className="transaction-icon"><ArrowLeftRight size={15} /></span><span className="mono">{tx.id}</span>
      </button></td>
      <td><span className="account-cell"><span className="small-avatar">{initials(accountName(accounts, tx.senderId))}</span>{accountName(accounts, tx.senderId)}</span></td>
      <td className="amount">{money(tx.amount)}</td><td><Risk tx={tx} /></td>
      <td>{showVerification ? <StatusBadge status={tx.verifiedAt ? 'Verified' : 'Pending'} /> : <DecisionBadge decision={tx.fraudDecision.outcome} />}</td>
      <td><StatusBadge status={tx.status} /></td><td className="muted no-wrap">{time(tx.createdAt)}</td>
      <td><button className="icon-link" aria-label={actionLabel + ' ' + tx.id} onClick={() => onOpen(tx)}><ArrowRight size={16} /></button></td>
    </tr>)}</tbody>
  </table></div>
}
export function AlertItem({ tx, accounts, onOpen }: { tx: Transaction; accounts: Account[]; onOpen: () => void }) {
  return <button className={'alert-item tone-' + decisionTones[tx.fraudDecision.outcome]} onClick={onOpen}>
    <span className="alert-icon"><CircleAlert size={17} /></span>
    <span><strong>{tx.fraudDecision.outcome === 'BLOCK' ? 'High-risk transfer blocked' : 'Transfer challenged'}</strong>
      <small>{tx.id} · {accountName(accounts, tx.senderId)} · Risk {tx.fraudDecision.score}</small></span>
    <ArrowUpRight size={15} className="alert-arrow" />
  </button>
}

export function LoadState({ error, loading }: { error?: string; loading?: boolean }) {
  if (error) return <p role="alert" className="form-error">Could not load data. {error}</p>
  return loading ? <p role="status" className="muted loading">Loading…</p> : null
}

export function Pagination({ result, onPage }: { result: Page; onPage: (page: number) => void }) {
  if (result.totalPages < 2 && result.page === 0) return null
  return <div className="pagination"><span>Page {result.page + 1} of {Math.max(1, result.totalPages)} · {result.totalElements} results</span>
    <Button variant="outline" size="sm" disabled={result.page === 0} onClick={() => onPage(result.page - 1)}>Previous</Button>
    <Button variant="outline" size="sm" disabled={result.page + 1 >= result.totalPages} onClick={() => onPage(result.page + 1)}>Next</Button>
  </div>
}
