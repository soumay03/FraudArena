import { useEffect, useRef, useState } from 'react'
import { ArrowRight, ArrowUpRight, CircleCheck, Clock3, Fingerprint, Layers3, Search, ShieldAlert, ShieldCheck, ShieldX, X, Zap } from 'lucide-react'
import { Badge, DecisionBadge, decisionNames, decisionTones, Empty, LoadState, PageHeading, Pagination, PanelHeader, Risk, StatusBadge, TransactionTable } from '@/components/dashboard'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { useData, type SessionView } from '@/api'
import { accountName, count, date, money, time, title, type Audit, type Decision, type Transaction, type TransferPage } from '@/simulation'

type Open = (tx: Transaction) => void
const path = (view: SessionView) => '/simulations/' + view.session.id
const decisions = ['ALLOW', 'CHALLENGE', 'BLOCK'] as const
const decisionIcons = { ALLOW: CircleCheck, CHALLENGE: ShieldAlert, BLOCK: ShieldX }

function ReviewSummary({ view, decision, onFilter }: {
  view: SessionView; decision: Decision | ''; onFilter: (decision: Decision | '') => void
}) {
  const overall = view.report?.overall
  const total = overall?.attempts
  return <Card className="attempt-summary">
    <div className="decision-filters" role="group" aria-label="Filter by fraud decision">
      <button type="button" className="decision-filter tone-blue" aria-pressed={!decision} onClick={() => onFilter('')}>
        <span className="attempt-icon"><Layers3 size={19} /></span>
        <span><span>All attempts</span><strong>{total === undefined ? '—' : count(total)}</strong></span>
      </button>
      {decisions.map(outcome => {
        const amount = overall ? overall.decisions[outcome] ?? 0 : undefined
        const Icon = decisionIcons[outcome]
        return <button type="button" key={outcome} className={'decision-filter tone-' + decisionTones[outcome]}
          aria-pressed={decision === outcome} onClick={() => onFilter(outcome)}>
          <span className="attempt-icon"><Icon size={19} /></span>
          <span><span>{decisionNames[outcome]}</span><strong>{amount === undefined ? '—' : count(amount)}</strong></span>
        </button>
      })}
    </div>
    {!!total && <div className="attempt-distribution" aria-hidden="true">{decisions.map(outcome => {
      const amount = overall?.decisions[outcome] ?? 0
      return amount > 0 && <span key={outcome} className={'tone-' + decisionTones[outcome]}
        style={{ flexGrow: amount }} title={decisionNames[outcome] + ' · ' + (100 * amount / total).toFixed(1) + '%'} />
    })}</div>}
  </Card>
}

function AttemptGallery({ view, params, selectedId, onOpen, challenges }: {
  view: SessionView; params: string; selectedId?: number; onOpen: Open; challenges?: boolean
}) {
  const [page, setPage] = useState(0)
  const result = useData<TransferPage>(view.api, path(view) + '/transfers?' + params + '&page=' + page + '&size=12', view.revision, 5000)
  const totalPages = result.data?.totalPages
  useEffect(() => {
    if (totalPages !== undefined && page > 0 && page >= totalPages) setPage(Math.max(0, totalPages - 1))
  }, [page, totalPages])

  return <><LoadState error={result.error} loading={!result.data} />
    {result.data && (result.data.transactions.length
      ? challenges ? <ChallengeList transactions={result.data.transactions} accounts={view.accounts} selectedId={selectedId} onOpen={onOpen} />
      : <div className="attempt-grid">{result.data.transactions.map(tx => {
        const decision = tx.fraudDecision.outcome
        const Icon = decisionIcons[decision]
        return <button type="button" className={'attempt-card tone-' + decisionTones[decision]}
          key={tx.id} aria-label={'View details for transfer #' + tx.id}
          aria-current={tx.id === selectedId ? 'true' : undefined} onClick={() => onOpen(tx)}>
          <span className="attempt-card-top">
            <span className="attempt-icon"><Icon size={17} /></span>
            <span className="attempt-id">Transfer #{tx.id}</span>
            <DecisionBadge decision={decision} />
          </span>
          <span className="attempt-amount">{money(tx.amount)}</span>
          <span className="attempt-route"><span>{accountName(view.accounts, tx.senderId)}</span>
            <ArrowRight size={14} aria-hidden="true" /><span>{accountName(view.accounts, tx.receiverId)}</span></span>
          <span className="attempt-facts"><span className="attempt-time"><Clock3 size={13} aria-hidden="true" />{time(tx.createdAt)}</span>
            <span className="attempt-risk">Risk <Risk tx={tx} /></span></span>
          <span className="attempt-card-bottom"><span className="attempt-settlement">Settlement <StatusBadge status={tx.status} /></span>
            <span>View details <ArrowUpRight size={14} aria-hidden="true" /></span></span>
        </button>
      })}</div>
      : <Empty title={challenges ? 'No matching challenges' : 'No matching attempts'} detail={view.session.status === 'READY'
        ? 'Start the simulation to generate attempts.' : 'Try a different filter or search term.'} />)}
    {result.data && <Pagination result={result.data} onPage={setPage} />}</>
}

function ChallengeList({ transactions, accounts, selectedId, onOpen }: {
  transactions: Transaction[]; accounts: SessionView['accounts']; selectedId?: number; onOpen: Open
}) {
  return <>
    <div className="challenge-columns" aria-hidden="true">
      <span>Transfer</span><span>Amount</span><span>Risk score</span><span>Settlement</span>
    </div>
    <ul className="challenge-list" role="list">{transactions.map(tx => {
      const action = tx.status === 'PENDING' ? 'Resolve challenge' : 'View details'
      const rowId = 'challenge-' + tx.id
      return <li key={tx.id}>
        <button type="button" className="challenge-row" aria-current={tx.id === selectedId ? 'true' : undefined}
          aria-label={action + ' for transfer #' + tx.id}
          aria-describedby={`${rowId}-transfer ${rowId}-amount ${rowId}-risk ${rowId}-status`}
          onClick={() => onOpen(tx)}>
          <span className="challenge-transfer" id={rowId + '-transfer'}>
            <span className="challenge-route"><strong>{accountName(accounts, tx.senderId)}</strong>
              <span className="sr-only">to</span><ArrowRight size={14} aria-hidden="true" /><span>{accountName(accounts, tx.receiverId)}</span></span>
            <span className="challenge-meta"><span>#{tx.id}</span><time dateTime={tx.createdAt}>{time(tx.createdAt)}</time></span>
          </span>
          <span className="challenge-amount" id={rowId + '-amount'}>{money(tx.amount)}</span>
          <span className="challenge-risk" id={rowId + '-risk'}><span className="challenge-risk-label">Risk score</span><Risk tx={tx} /></span>
          <span className="challenge-status" id={rowId + '-status'}><StatusBadge status={tx.status} /></span>
          <span className="challenge-action" aria-hidden="true">{action}<ArrowRight size={15} /></span>
        </button>
      </li>
    })}</ul>
  </>
}

function AttemptBrowser({ view, filters, transactionId, onOpen, challenges }: {
  view: SessionView; filters: string; transactionId?: number; onOpen: Open; challenges?: boolean
}) {
  const [text, setText] = useState('')
  const [query, setQuery] = useState('')
  const [challengeStatus, setChallengeStatus] = useState('')
  const params = filters + (challengeStatus ? '&' + challengeStatus : '') + '&search=' + encodeURIComponent(query)
  const pending = view.report?.overall.pendingChallenges
  return <Card className={challenges ? 'attempt-browser challenge-queue' : 'attempt-browser'}>
    <PanelHeader title={challenges ? 'Challenged transfers' : 'Transaction attempts'}
      description={challenges ? (pending === undefined ? '—' : count(pending)) + ' awaiting resolution'
        : 'Compare the fraud decision with the current settlement status.'}
      action={<form className="search-controls" onSubmit={e => { e.preventDefault(); setQuery(text.trim()) }}>
        <label className="search-box"><Search size={16} /><input aria-label="Search transactions" placeholder="ID, account or device"
          value={text} maxLength={100} onChange={e => { setText(e.target.value); if (!e.target.value) setQuery('') }} /></label>
        <Button type="submit" size="sm">Search</Button>
      </form>} />
    {challenges && <div className="challenge-filters" role="group" aria-label="Filter challenge status">
      {[['', 'All challenges'], ['status=PENDING', 'Pending'], ['resolved=true', 'Resolved']].map(([value, label]) =>
        <button type="button" key={label} aria-pressed={challengeStatus === value} onClick={() => setChallengeStatus(value)}>{label}</button>
      )}
    </div>}
    <AttemptGallery key={params} view={view} params={params} selectedId={transactionId} onOpen={onOpen} challenges={challenges} />
  </Card>
}

function AuditTrail({ view, id }: { view: SessionView; id: number }) {
  const audit = useData<Audit[]>(view.api, path(view) + '/transfers/' + id + '/audit', view.revision, 5000)
  return <Card><PanelHeader title="Audit trail" description="Recorded actions in wall-clock time" />
    <LoadState error={audit.error} loading={!audit.data} />
    <div className="rules-breakdown">{audit.data?.map((event, index) => <div className="rule-hit" key={index}><ShieldCheck size={16} />
      <div><strong>{title(event.action)} · {event.actor}</strong><p>{date(event.occurredAt)} {time(event.occurredAt)} · {title(event.toStatus)}</p>
        {event.detail && <p>{event.detail}</p>}</div></div>)}</div>
  </Card>
}

function RiskDetails({ tx }: { tx: Transaction }) {
  const { outcome, triggeredRules } = tx.fraudDecision
  const thresholds: Record<Decision, string> = {
    ALLOW: 'The score was below the challenge threshold.',
    CHALLENGE: 'The score reached the challenge threshold.',
    BLOCK: 'The score reached the block threshold.',
  }
  return <Card><PanelHeader title="Risk score breakdown" description="Rule contributions at assessment time" action={<Risk tx={tx} />} />
    <div className="rules-breakdown">{triggeredRules.length ? triggeredRules.map(hit => <div className="rule-hit" key={hit.ruleId}><Zap size={16} />
      <div><strong>{title(hit.ruleId)}</strong><p>{hit.explanation}</p></div><Badge tone="amber">+{hit.points}</Badge></div>) : <Empty title="No rules triggered" />}
      <p>{thresholds[outcome]} {tx.challengeThreshold !== null && 'Challenge at ' + tx.challengeThreshold + ', block at ' + tx.blockThreshold + '.'}</p></div></Card>
}

function RelatedTransfers({ view, tx, onOpen }: { view: SessionView; tx: Transaction; onOpen: Open }) {
  const [expanded, setExpanded] = useState(false)
  return <details className="attempt-context" onToggle={e => setExpanded(e.currentTarget.open)}>
    <summary>Related activity</summary>
    {expanded && <>
      <ContextTable view={view} title="Sender account history" description={'Incoming and outgoing transfers for account ' + tx.senderId}
        filter={'accountId=' + tx.senderId} onOpen={onOpen} />
      <ContextTable view={view} title="Suspicious account relationships" description="Flagged transfers from other senders sharing a device or recipient"
        filter={'relatedTo=' + tx.id} onOpen={onOpen} />
    </>}
  </details>
}

function ContextTable({ view, title, description, filter, onOpen }: {
  view: SessionView; title: string; description: string; filter: string; onOpen: Open
}) {
  const [page, setPage] = useState(0)
  const result = useData<TransferPage>(view.api, path(view) + '/transfers?' + filter + '&page=' + page + '&size=5', view.revision, 5000)
  return <Card className="table-panel"><PanelHeader title={title} description={description} />
    <LoadState error={result.error} loading={!result.data} />
    {result.data && <><TransactionTable transactions={result.data.transactions} accounts={view.accounts} onOpen={onOpen} actionLabel="View transfer" />
      <Pagination result={result.data} onPage={setPage} /></>}
  </Card>
}

function TransferDetails({ view, tx, onClose, onOpen, investigation }: {
  view: SessionView; tx: Transaction; onClose: () => void; onOpen: Open; investigation?: boolean
}) {
  const heading = useRef<HTMLHeadingElement>(null)
  const label = useData<{ syntheticFraud: boolean; profile: string }>(view.api, path(view) + '/transfers/' + tx.id + '/label')
  const sender = view.accounts.find(account => account.id === tx.senderId)
  const recipient = view.accounts.find(account => account.id === tx.receiverId)
  const pending = tx.status === 'PENDING'
  useEffect(() => { heading.current?.focus() }, [])
  const facts = <Card><PanelHeader title="Transfer details" description={label.data
    ? (label.data.syntheticFraud ? 'Labeled fraud' : 'Labeled legitimate') + ' · ' + title(label.data.profile) : undefined} />
    <LoadState error={label.error} />
    <dl className="facts-grid">{[
      ['Amount', money(tx.amount)], ['Settlement', title(tx.status)],
      ['Sender ID', tx.senderId], ['Recipient ID', tx.receiverId],
      ['Device', tx.deviceId ?? '—'], ['Location', tx.locationCode ?? '—'],
      ['Current sender balance', sender ? money(sender.balance) : '—'],
      ['Current recipient balance', recipient ? money(recipient.balance) : '—'],
      ['Simulation time', date(tx.createdAt) + ' ' + time(tx.createdAt)],
      ['Decision latency', tx.decisionLatencyNanos === null ? '—' : (tx.decisionLatencyNanos / 1e6).toFixed(2) + ' ms'],
      ...(tx.failureReason ? [['Settlement reason', title(tx.failureReason)]] : []),
    ].map(([name, value]) => <div key={name}><dt>{name}</dt><dd>{value}</dd></div>)}</dl>
    {!investigation && tx.fraudDecision.outcome === 'CHALLENGE' && <div className="panel-footer">
      <Button onClick={() => onOpen(tx)}>{pending ? 'Resolve in Fraud Investigation' : 'Investigate transaction'} <ArrowRight size={15} /></Button></div>}
    {investigation && pending && <div className="panel-footer">
      <Button variant="outline" onClick={() => onOpen(tx)}>View in Review Centre <ArrowRight size={15} /></Button></div>}
  </Card>
  return <div className={'attempt-inspector tone-' + decisionTones[tx.fraudDecision.outcome]}>
    <div className="inspector-heading">
      <div><div className="inspector-title"><h2 ref={heading} tabIndex={-1}>Transfer #{tx.id}</h2>
        <DecisionBadge decision={tx.fraudDecision.outcome} /><StatusBadge status={tx.status} /></div>
        <p>{accountName(view.accounts, tx.senderId)} <ArrowRight size={14} aria-hidden="true" /> {accountName(view.accounts, tx.receiverId)}</p></div>
      <Button variant="ghost" size="icon" aria-label="Close transfer details" onClick={onClose}><X size={19} /></Button>
    </div>
    <div className="inspector-grid">
      <div className="inspector-stack">
        {!investigation ? facts : pending ? <ReviewForm tx={tx} view={view} />
          : <Card><PanelHeader title="Challenge resolved" action={<StatusBadge status={tx.status} />} />
            <div className="panel-footer"><Button variant="outline" onClick={() => onOpen(tx)}>View in Review Centre <ArrowRight size={15} /></Button></div></Card>}
        <RiskDetails tx={tx} />
      </div>
      <div className="inspector-stack">
        {investigation && facts}
        <AuditTrail view={view} id={tx.id} />
      </div>
    </div>
    {!investigation && <RelatedTransfers view={view} tx={tx} onOpen={onOpen} />}
  </div>
}

type OperationsProps = { view: SessionView; transactionId?: number; onSelect: Open; onClose: () => void }

export function Investigation({ view, transactionId, onSelect, onClose, onReview }: OperationsProps & {
  onReview: (tx: Transaction, replace?: boolean) => void
}) {
  const detail = transactionId ? path(view) + '/transfers/' + transactionId : null
  const selected = useData<Transaction>(view.api, detail, view.revision, 5000)
  const tx = selected.data
  useEffect(() => {
    if (tx && tx.fraudDecision.outcome !== 'CHALLENGE') onReview(tx, true)
  }, [tx, onReview])
  return <><PageHeading title="Fraud investigation" description={'Inspect and resolve challenged transfers in ' + view.session.name + '.'} />
    {detail && <LoadState error={selected.error} loading={!tx} />}
    {tx?.fraudDecision.outcome === 'CHALLENGE' && <TransferDetails key={tx.id} view={view} tx={tx} onClose={onClose} onOpen={onReview} investigation />}
    <AttemptBrowser view={view} filters="decision=CHALLENGE" transactionId={transactionId} onOpen={onSelect} challenges /></>
}

export function ReviewCentre({ view, transactionId, onSelect, onClose, onInvestigate }: OperationsProps & { onInvestigate: Open }) {
  const [decision, setDecision] = useState<Decision | ''>('')
  const detail = transactionId ? path(view) + '/transfers/' + transactionId : null
  const selected = useData<Transaction>(view.api, detail, view.revision, 5000)
  const tx = selected.data
  return <><PageHeading title="Review centre" description={'Browse all transaction attempts in ' + view.session.name + '.'} />
    <ReviewSummary view={view} decision={decision} onFilter={value => { setDecision(value); if (transactionId) onClose() }} />
    {detail && <LoadState error={selected.error} loading={!tx} />}
    {tx && <TransferDetails key={tx.id} view={view} tx={tx} onClose={onClose} onOpen={onInvestigate} />}
    <AttemptBrowser view={view} filters={decision ? 'decision=' + decision : ''} transactionId={transactionId} onOpen={onSelect} /></>
}

function ReviewForm({ tx, view }: { tx: Transaction; view: SessionView }) {
  const [reason, setReason] = useState('')
  const route = path(view) + '/transfers/' + tx.id
  function submit(action: 'verify' | 'review', body: object) {
    void view.run(async () => {
      const result = await view.api.post<Transaction>(route + '/' + action, body)
      if (result.status === 'EXPIRED') throw new Error('The deadline passed. This transfer expired.')
      if (result.status === 'FAILED') throw new Error('Settlement failed. ' + title(result.failureReason ?? 'Unavailable'))
    }, 'Transfer updated.')
  }
  return <Card className="resolution-panel"><PanelHeader title="Resolve challenge" action={<StatusBadge status={tx.status} />} />
    <div className="review-body"><div className="review-verification"><Fingerprint size={17} />{tx.verifiedAt ? 'Verification passed' : 'Verification required before approval'}</div>
      {tx.challengeExpiresAt && <p>Review deadline · {date(tx.challengeExpiresAt)} {time(tx.challengeExpiresAt)}</p>}
      {!tx.verifiedAt && <div className="review-buttons"><Button disabled={view.busy} onClick={() => submit('verify', { passed: true })}>Pass verification</Button>
        <Button variant="outline" disabled={view.busy} onClick={() => submit('verify', { passed: false })}>Fail verification</Button></div>}
      <label className="field">Review reason<input className="number-control" value={reason} maxLength={300} onChange={e => setReason(e.target.value)} /></label>
      <div className="review-buttons"><Button disabled={view.busy || !reason.trim() || !tx.verifiedAt} onClick={() => submit('review', { decision: 'APPROVE', reason: reason.trim() })}>Approve</Button>
        <Button variant="danger" disabled={view.busy || !reason.trim()} onClick={() => submit('review', { decision: 'REJECT', reason: reason.trim() })}>Reject</Button></div>
    </div></Card>
}
