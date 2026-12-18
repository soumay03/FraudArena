import { useState } from 'react'
import { ArrowRight, Fingerprint, Search, ShieldCheck, Zap } from 'lucide-react'
import { Badge, DecisionBadge, Empty, LoadState, PageHeading, Pagination, PanelHeader, Risk, StatusBadge, TransactionTable } from '@/components/dashboard'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { useData, type SessionView } from '@/api'
import { accountName, date, money, time, title, type Audit, type Decision, type Transaction, type TransferPage } from '@/simulation'

type Open = (tx: Transaction) => void
const path = (view: SessionView) => '/simulations/' + view.session.id

function Transfers({ view, params = '', onOpen, review, size = 10 }: {
  view: SessionView; params?: string; onOpen: Open; review?: { selectedId?: number }; size?: number
}) {
  const [page, setPage] = useState(0)
  const result = useData<TransferPage>(view.api, path(view) + '/transfers?' + params + '&page=' + page + '&size=' + size, view.revision, 5000)
  return <><LoadState error={result.error} loading={!result.data} />
    {result.data && <>
      {review
        ? <ReviewEntries transactions={result.data.transactions} accounts={view.accounts} selectedId={review.selectedId} onOpen={onOpen} />
        : <TransactionTable accounts={view.accounts} transactions={result.data.transactions} onOpen={onOpen} />}
      <Pagination result={result.data} onPage={setPage} /></>}</>
}

function ReviewEntries({ transactions, accounts, selectedId, onOpen }: {
  transactions: Transaction[]; accounts: SessionView['accounts']; selectedId?: number; onOpen: Open
}) {
  if (!transactions.length) return <Empty title="No resolved challenges yet" detail="Resolved challenges for this session will appear here." />
  return <ul className="review-entries" aria-label="Resolved challenges">{transactions.map(tx =>
    <li className="review-entry" key={tx.id} data-selected={tx.id === selectedId}>
      <div className="review-entry-heading">
        <h3>Transfer #{tx.id}</h3>
        <StatusBadge status={tx.status} />
      </div>
      <p className="review-entry-accounts">{accountName(accounts, tx.senderId)} → {accountName(accounts, tx.receiverId)}</p>
      <div className="review-entry-footer">
        <dl><div><dt>Amount</dt><dd className="amount">{money(tx.amount)}</dd></div>
          <div><dt>Risk score</dt><dd><Risk tx={tx} /></dd></div>
          <div><dt>Simulation time</dt><dd>{time(tx.createdAt)}</dd></div></dl>
        <Button variant="outline" size="sm" aria-label={'View review for transfer #' + tx.id}
          aria-current={tx.id === selectedId ? 'true' : undefined} onClick={() => onOpen(tx)}>View review <ArrowRight size={14} /></Button>
      </div>
    </li>
  )}</ul>
}

function AuditTrail({ view, id }: { view: SessionView; id: number }) {
  const audit = useData<Audit[]>(view.api, path(view) + '/transfers/' + id + '/audit', view.revision, 5000)
  return <Card><PanelHeader title="Audit trail" description="Recorded actions in wall-clock time" />
    <LoadState error={audit.error} loading={!audit.data} />
    <div className="rules-breakdown">{audit.data?.map((event, index) => <div className="rule-hit" key={index}><ShieldCheck size={16} />
      <div><strong>{title(event.action)} · {event.actor}</strong><p>{date(event.occurredAt)} {time(event.occurredAt)} · {title(event.toStatus)}</p>{event.detail && <p>{event.detail}</p>}</div></div>)}</div>
  </Card>
}

function RiskDetails({ tx }: { tx: Transaction }) {
  const { outcome, triggeredRules } = tx.fraudDecision
  const thresholds: Record<Decision, string> = {
    ALLOW: 'The score was below the challenge threshold.', CHALLENGE: 'The score reached the challenge threshold.', BLOCK: 'The score reached the block threshold.',
  }
  return <Card><PanelHeader title="Risk score breakdown" description="Rule contributions at assessment time" action={<Risk tx={tx} />} />
    <div className="rules-breakdown">{triggeredRules.length ? triggeredRules.map(hit => <div className="rule-hit" key={hit.ruleId}><Zap size={16} />
      <div><strong>{title(hit.ruleId)}</strong><p>{hit.explanation}</p></div><Badge tone="amber">+{hit.points}</Badge></div>) : <Empty title="No rules triggered" />}
      <p>{thresholds[outcome]} {tx.challengeThreshold !== null && 'Challenge at ' + tx.challengeThreshold + ', block at ' + tx.blockThreshold + '.'}</p></div></Card>
}

export function Investigation({ view, transactionId, onOpen, onReview }: { view: SessionView; transactionId?: number; onOpen: Open; onReview: Open }) {
  const [text, setText] = useState('')
  const [query, setQuery] = useState('')
  const detail = transactionId ? path(view) + '/transfers/' + transactionId : null
  const selected = useData<Transaction>(view.api, detail, view.revision, 5000)
  const label = useData<{ syntheticFraud: boolean; profile: string }>(view.api, detail && detail + '/label')
  const tx = selected.data
  const sender = tx && view.accounts.find(account => account.id === tx.senderId)
  const recipient = tx && view.accounts.find(account => account.id === tx.receiverId)
  return <><PageHeading title="Fraud investigation" description={'Trace transfers and related accounts in ' + view.session.name + '.'} />
    {detail && <LoadState error={selected.error || label.error} loading={!tx} />}
    {tx && <><div className="split-grid"><Card><PanelHeader title={'Transfer #' + tx.id} action={<DecisionBadge decision={tx.fraudDecision.outcome} />}
      description={label.data ? (label.data.syntheticFraud ? 'Labeled fraud' : 'Labeled legitimate') + ' · ' + title(label.data.profile) : undefined} />
      <dl className="facts-grid">{[
        ['Amount', money(tx.amount)], ['Settlement', title(tx.status)], ['Sender', accountName(view.accounts, tx.senderId) + ' · ' + tx.senderId],
        ['Recipient', accountName(view.accounts, tx.receiverId) + ' · ' + tx.receiverId], ['Device', tx.deviceId ?? '—'], ['Location', tx.locationCode ?? '—'],
        ['Current sender balance', sender ? money(sender.balance) : '—'], ['Current recipient balance', recipient ? money(recipient.balance) : '—'],
        ['Simulation time', date(tx.createdAt) + ' ' + time(tx.createdAt)], ['Decision latency', tx.decisionLatencyNanos === null ? '—' : (tx.decisionLatencyNanos / 1e6).toFixed(2) + ' ms'],
        ...(tx.failureReason ? [['Settlement reason', title(tx.failureReason)]] : []),
      ].map(([name, value]) => <div key={name}><dt>{name}</dt><dd>{value}</dd></div>)}</dl>
      {tx.status === 'PENDING' && <div className="panel-footer"><Button onClick={() => onReview(tx)}>Open in review centre <ArrowRight size={14} /></Button></div>}</Card>
      <RiskDetails tx={tx} /></div><AuditTrail view={view} id={tx.id} />
      <Card className="table-panel"><PanelHeader title="Sender account history" description={'Incoming and outgoing transfers for account ' + tx.senderId} />
        <Transfers key={'account' + tx.senderId} view={view} params={'accountId=' + tx.senderId} onOpen={onOpen} size={5} /></Card>
      <Card className="table-panel"><PanelHeader title="Suspicious account relationships" description="Flagged transfers from other senders sharing a device or recipient" />
        <Transfers key={'related' + tx.id} view={view} params={'relatedTo=' + tx.id} onOpen={onOpen} size={5} /></Card></>}
    <Card className="table-panel"><PanelHeader title="Find a transaction" action={<form className="search-controls" onSubmit={e => { e.preventDefault(); setQuery(text.trim()) }}>
      <label className="search-box"><Search size={16} /><input aria-label="Search transactions" placeholder="Transfer, account or device" value={text} maxLength={100} onChange={e => { setText(e.target.value); if (!e.target.value) setQuery('') }} /></label>
      <Button type="submit" size="sm">Search</Button></form>} />
      <Transfers key={query} view={view} params={'search=' + encodeURIComponent(query)} onOpen={onOpen} /></Card></>
}

export function ReviewCentre({ view, transactionId, onSelect, onInvestigate }: { view: SessionView; transactionId?: number; onSelect: Open; onInvestigate: Open }) {
  const detail = transactionId ? path(view) + '/transfers/' + transactionId : null
  const selected = useData<Transaction>(view.api, detail, view.revision, 4000)
  return <><PageHeading title="Review centre" description={'Challenge settlement for ' + view.session.name} />
    <div className="review-layout">
      <Card className="review-history"><PanelHeader title="Review history" />
        <Transfers view={view} params="decision=CHALLENGE&resolved=true" onOpen={onSelect} review={{ selectedId: transactionId }} />
      </Card>
      {detail && <div className="review-detail">
        <LoadState error={selected.error} loading={!selected.data} />
        {selected.data && <><ReviewForm key={selected.data.id} tx={selected.data} view={view} onInvestigate={onInvestigate} />
          <AuditTrail view={view} id={selected.data.id} /></>}
      </div>}
    </div></>
}

function ReviewForm({ tx, view, onInvestigate }: { tx: Transaction; view: SessionView; onInvestigate: Open }) {
  const [reason, setReason] = useState('')
  const route = path(view) + '/transfers/' + tx.id
  function submit(action: 'verify' | 'review', body: object) {
    void view.run(async () => {
      const result = await view.api.post<Transaction>(route + '/' + action, body)
      if (result.status === 'EXPIRED') throw new Error('The deadline passed. This transfer expired.')
      if (result.status === 'FAILED') throw new Error('Settlement failed. ' + title(result.failureReason ?? 'Unavailable'))
    }, 'Transfer updated.')
  }
  return <Card><PanelHeader title={'Transfer #' + tx.id} description={accountName(view.accounts, tx.senderId) + ' → ' + accountName(view.accounts, tx.receiverId)} action={<StatusBadge status={tx.status} />} />
    <div className="review-body"><strong className="review-amount">{money(tx.amount)}</strong><div className="review-verification"><Fingerprint size={16} />{tx.verifiedAt ? 'Verification passed' : 'No successful verification recorded'}</div>
      {tx.challengeExpiresAt && <p>Review deadline · {date(tx.challengeExpiresAt)} {time(tx.challengeExpiresAt)}</p>}
      {tx.fraudDecision.triggeredRules.map(hit => <Badge key={hit.ruleId} tone="amber">{title(hit.ruleId)} +{hit.points}</Badge>)}
      {tx.status === 'PENDING' && <>
        {!tx.verifiedAt && <div className="review-buttons"><Button disabled={view.busy} onClick={() => submit('verify', { passed: true })}>Pass verification</Button>
          <Button variant="outline" disabled={view.busy} onClick={() => submit('verify', { passed: false })}>Fail verification</Button></div>}
        <label className="field">Review reason<input className="number-control" value={reason} maxLength={300} onChange={e => setReason(e.target.value)} /></label>
          <div className="review-buttons"><Button disabled={view.busy || !reason.trim() || !tx.verifiedAt} onClick={() => submit('review', { decision: 'APPROVE', reason: reason.trim() })}>Approve</Button>
          <Button variant="danger" disabled={view.busy || !reason.trim()} onClick={() => submit('review', { decision: 'REJECT', reason: reason.trim() })}>Reject</Button></div>
      </>}
      <Button variant="ghost" onClick={() => onInvestigate(tx)}>Investigate transaction <ArrowRight size={15} /></Button></div></Card>
}
