import { useState } from 'react'
import { Activity, ArrowRight, Bot as BotIcon, Fingerprint, Pause, Play, Plus, Search, ShieldCheck, Square, Zap } from 'lucide-react'
import { AlertItem, Badge, DecisionBadge, Empty, LoadState, PageHeading, Pagination, PanelHeader, Risk, StatusBadge, TransactionTable } from '@/components/dashboard'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { useData, type SessionView } from '@/api'
import { accountName, count, date, finished, money, time, title, type Audit, type Decision, type Session, type Settings, type Transaction, type TransferPage } from '@/simulation'

type Open = (tx: Transaction) => void
const path = (view: SessionView) => '/simulations/' + view.session.id

function Transfers({ view, params = '', onOpen, verification = false, size = 10 }: {
  view: SessionView; params?: string; onOpen: Open; verification?: boolean; size?: number
}) {
  const [page, setPage] = useState(0)
  const result = useData<TransferPage>(view.api, path(view) + '/transfers?' + params + '&page=' + page + '&size=' + size, view.revision, 5000)
  return <><LoadState error={result.error} loading={!result.data} />
    {result.data && <><TransactionTable accounts={view.accounts} transactions={result.data.transactions} onOpen={onOpen} showVerification={verification} />
      <Pagination result={result.data} onPage={setPage} /></>}</>
}

export function LiveArena({ view, alerts, onOpen, onSelect, onBots }: {
  view: SessionView; alerts: Transaction[]; onOpen: Open; onSelect: (session: Session) => void; onBots: () => void
}) {
  const { session, busy, api, run, report } = view
  const [filter, setFilter] = useState('')
  const settings = useData<Settings>(api, path(view) + '/settings', view.revision)
  const command = (action: string, extra = {}) => void run(async () => {
    const next = await api.post<Session>(path(view) + '/commands', { action, ...extra })
    if (next.id !== session.id) onSelect(next)
  })
  const ended = finished(session)
  const nextAction = session.status === 'RUNNING' ? 'PAUSE' : session.status === 'PAUSED' ? 'RESUME' : 'START'
  const active = settings.data?.bots.filter(bot => bot.enabled)
  return <><PageHeading eyebrow="SIMULATION OPERATIONS" title="Live fraud arena" description={session.name} actions={<>
    <Button variant="outline" onClick={onBots}><BotIcon size={16} /> Configure bots</Button>
    <Button disabled={busy} onClick={() => command(ended ? 'RESET' : nextAction)}>{session.status === 'RUNNING' ? <Pause size={16} /> : <Play size={16} />}
      {ended ? 'Reset as new session' : title(nextAction) + ' simulation'}</Button></>} />
    <Card className="control-bar"><div className="control-session"><Activity /><strong>Tick {session.currentTick} / {session.maxTicks}</strong><StatusBadge status={session.status} /></div>
      <div className="control-actions"><label className="inline-field">Ticks per second<select className="select-control" disabled={busy || ended} value={session.ticksPerSecond} onChange={e => command('SET_SPEED', { ticksPerSecond: Number(e.target.value) })}>
        {Array.from({ length: 10 }, (_, i) => <option key={i + 1}>{i + 1}</option>)}</select></label>
        <Button variant="outline" disabled={busy || ended || session.status === 'RUNNING'} onClick={() => command('STEP')}><Plus size={15} /> Advance one tick</Button>
        <Button variant="ghost" disabled={busy || ended} onClick={() => command('STOP')}><Square size={14} /> End session</Button></div></Card>
    <div className="arena-grid">
      <Card><PanelHeader title="Attacker vs defender" description="Final outcomes for synthetic fraud" />
        {report && <><dl className="facts-grid"><div><dt>Fraud stopped</dt><dd>{count(report.overall.truePositives)}</dd></div><div><dt>Fraud missed</dt><dd>{count(report.overall.falseNegatives)}</dd></div>
          <div><dt>Legitimate stopped</dt><dd>{count(report.overall.falsePositives)}</dd></div><div><dt>Balanced score</dt><dd>{report.overall.balancedScore?.toFixed(1) ?? '—'}</dd></div></dl></>}
      </Card>
      <Card><PanelHeader title="Active bots" description={active && active.length + ' enabled'} /><LoadState error={settings.error} loading={!settings.data} />
        <div className="active-bots">{active?.map(bot => <div key={bot.slot}><BotIcon size={15} /><span>{title(bot.profile)} · {bot.slot}</span></div>)}</div>
        {active?.length === 0 && <Empty title="All bots are disabled" />}</Card>
      <Card><PanelHeader title="Fraud alerts" description="Recent initial challenges and blocks" />
        {alerts.length ? alerts.map(tx => <AlertItem key={tx.id} tx={tx} accounts={view.accounts} onOpen={() => onOpen(tx)} />) : <Empty title="No fraud alerts" />}</Card>
    </div>
    <Card className="table-panel"><PanelHeader title="Live transaction feed" action={<select className="select-control" aria-label="Filter decisions" value={filter} onChange={e => setFilter(e.target.value)}>
      <option value="">All decisions</option>{['ALLOW', 'CHALLENGE', 'BLOCK'].map(d => <option key={d}>{d}</option>)}</select>} />
      <Transfers key={filter} view={view} params={filter && 'decision=' + filter} onOpen={onOpen} /></Card>
  </>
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
  const label = useData<{ syntheticFraud: boolean; profile: string }>(view.api, detail && view.operator ? detail + '/label' : null)
  const tx = selected.data
  const sender = tx && view.accounts.find(account => account.id === tx.senderId)
  const recipient = tx && view.accounts.find(account => account.id === tx.receiverId)
  return <><PageHeading eyebrow="CASE WORKSPACE" title="Fraud investigation" description={'Trace transfers and related accounts in ' + view.session.name + '.'} />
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
  const [history, setHistory] = useState(false)
  const detail = transactionId ? path(view) + '/transfers/' + transactionId : null
  const selected = useData<Transaction>(view.api, detail, view.revision, 4000)
  return <><PageHeading eyebrow="ANALYST QUEUE" title="Review centre" description={'Challenge settlement for ' + view.session.name} />
    <div className="review-layout"><Card className="table-panel"><PanelHeader title="Review queue" /><div className="segmented tabs">
      <button aria-pressed={!history} onClick={() => setHistory(false)}>Pending review</button><button aria-pressed={history} onClick={() => setHistory(true)}>Review history</button></div>
      <Transfers key={String(history)} view={view} params={history ? 'decision=CHALLENGE&resolved=true' : 'status=PENDING'} onOpen={onSelect} verification={!history} />
    </Card><div>{detail ? <><LoadState error={selected.error} loading={!selected.data} />{selected.data && <ReviewForm key={selected.data.id} tx={selected.data} view={view} onInvestigate={onInvestigate} />}</> :
      <Card><Empty title="Select a challenged transfer" detail="Open a row to view verification, settlement, and audit history." /></Card>}</div></div>
    {selected.data && <AuditTrail view={view} id={selected.data.id} />}</>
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
        {view.operator && !tx.verifiedAt && <div className="review-buttons"><Button disabled={view.busy} onClick={() => submit('verify', { passed: true })}>Pass verification</Button>
          <Button variant="outline" disabled={view.busy} onClick={() => submit('verify', { passed: false })}>Fail verification</Button></div>}
        {view.reviewer && <><label className="field">Review reason<input className="number-control" value={reason} maxLength={300} onChange={e => setReason(e.target.value)} /></label>
          <div className="review-buttons"><Button disabled={view.busy || !reason.trim() || !tx.verifiedAt} onClick={() => submit('review', { decision: 'APPROVE', reason: reason.trim() })}>Approve</Button>
          <Button variant="danger" disabled={view.busy || !reason.trim()} onClick={() => submit('review', { decision: 'REJECT', reason: reason.trim() })}>Reject</Button></div></>}
      </>}
      <Button variant="ghost" onClick={() => onInvestigate(tx)}>Investigate transaction <ArrowRight size={15} /></Button></div></Card>
}
