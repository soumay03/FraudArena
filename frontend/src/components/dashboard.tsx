import { ArrowDownLeft, ArrowRight, ArrowUpRight, ArrowLeftRight, CircleAlert, SearchX } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import type { ReactNode } from 'react'
import { Card } from './ui/card'
import { cn } from '@/lib/utils'
import { initials, money, time, type Decision, type Transaction } from '@/simulation'

export const decisionNames: Record<Decision, string> = { ALLOW: 'Allowed', CHALLENGE: 'Challenged', BLOCK: 'Blocked' }
export const decisionTones: Record<Decision, string> = { ALLOW: 'teal', CHALLENGE: 'amber', BLOCK: 'rose' }

export function Badge({ children, tone = 'neutral', dot = false }: { children: ReactNode; tone?: string; dot?: boolean }) {
  return <span className={cn('badge', 'tone-' + tone)}>{dot && <i />}{children}</span>
}
export function DecisionBadge({ decision }: { decision: Decision }) {
  return <Badge tone={decisionTones[decision]} dot>{decisionNames[decision]}</Badge>
}
export function Risk({ tx }: { tx: Transaction }) {
  return <span className={'risk tone-' + decisionTones[tx.decision]}><span aria-hidden="true"><i style={{ width: tx.score + '%' }} /></span>{tx.score}</span>
}
export function StatusBadge({ status }: { status: string }) {
  const tone = ['Verified', 'Approved', 'Running', 'Enabled'].includes(status) ? 'teal'
    : ['Failed', 'Rejected'].includes(status) ? 'rose' : ['Paused', 'Pending'].includes(status) ? 'amber' : 'neutral'
  return <Badge tone={tone} dot>{status}</Badge>
}

export function PageHeading({ eyebrow, title, description, actions }: { eyebrow: string; title: string; description: string; actions?: ReactNode }) {
  return <div className="page-heading">
    <div><div className="eyebrow"><span />{eyebrow}</div><h1 tabIndex={-1}>{title}</h1><p>{description}</p></div>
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

export function TransactionTable({ transactions, onOpen, showVerification = false, actionLabel = 'Investigate' }: {
  transactions: Transaction[]; onOpen: (tx: Transaction) => void; showVerification?: boolean; actionLabel?: string;
}) {
  if (!transactions.length) return <Empty title="No transactions found" detail="Transactions matching this view will appear here." />
  return <div className="table-wrap"><table>
    <thead><tr><th scope="col">Transaction</th><th scope="col">Account</th><th scope="col">Amount</th><th scope="col">Risk score</th>
      <th scope="col">{showVerification ? 'Verification' : 'Decision'}</th><th scope="col">Time</th><th scope="col"><span className="sr-only">Open transaction</span></th></tr></thead>
    <tbody>{transactions.map(tx => <tr key={tx.id}>
      <td><button className="transaction-link" onClick={() => onOpen(tx)}>
        <span className="transaction-icon"><ArrowLeftRight size={15} /></span><span className="mono">{tx.id}</span>
      </button></td>
      <td><span className="account-cell"><span className="small-avatar">{initials(tx.sender)}</span>{tx.sender}</span></td>
      <td className="amount">{money(tx.amount, true)}</td><td><Risk tx={tx} /></td>
      <td>{showVerification ? <StatusBadge status={tx.verification ?? 'Pending'} /> : <DecisionBadge decision={tx.decision} />}</td>
      <td className="muted no-wrap">{time(tx.timestamp)}</td>
      <td><button className="icon-link" aria-label={actionLabel + ' ' + tx.id} onClick={() => onOpen(tx)}><ArrowRight size={16} /></button></td>
    </tr>)}</tbody>
  </table></div>
}
export function AlertItem({ tx, onOpen }: { tx: Transaction; onOpen: () => void }) {
  return <button className={'alert-item tone-' + decisionTones[tx.decision]} onClick={onOpen}>
    <span className="alert-icon"><CircleAlert size={17} /></span>
    <span><strong>{tx.decision === 'BLOCK' ? 'High-risk transfer blocked' : 'Transfer needs verification'}</strong>
      <small>{tx.id} · {tx.sender} · Risk {tx.score}</small></span>
    <ArrowUpRight size={15} className="alert-arrow" />
  </button>
}
