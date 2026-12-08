import { useEffect, useMemo, useRef, useState } from 'react'
import { Activity, ArrowDownToLine, ArrowLeft, ArrowRight, Bot, Check, ChevronDown, CircleAlert, Crosshair, Fingerprint, GitBranch, Pause, Play, Plus, Search, ShieldCheck, Square, X, Zap } from 'lucide-react'
import { AlertItem, Badge, DecisionBadge, Empty, PageHeading, PanelHeader, Risk, StatusBadge, TransactionTable } from '@/components/dashboard'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { count, date, downloadReport, money, percent, summarize, time, type Decision, type Session, type Transaction, type Verification, type Workspace } from '@/simulation'

type Open = (tx: Transaction) => void

export function LiveArena({ workspace, onOpen, onStatus, onCadence, onGenerate, onManageBots }: {
  workspace: Workspace; onOpen: Open; onStatus: (status: Workspace['status']) => void;
  onCadence: (cadence: number) => void; onGenerate: () => void; onManageBots: () => void;
}) {
  const [filter, setFilter] = useState<'ALL' | Decision>('ALL')
  const { session, status, bots, cadence } = workspace
  const activeBots = bots.filter(bot => bot.enabled)
  const totals = summarize(session.transactions)
  const missed = totals.fraud - totals.detected
  const alerts = session.transactions.filter(tx => tx.decision !== 'ALLOW').slice(-5).reverse()
  const feed = session.transactions.filter(tx => filter === 'ALL' || tx.decision === filter).slice(-12).reverse()
  return <>
    <PageHeading eyebrow="SIMULATION OPERATIONS" title="Live fraud arena" description="Watch synthetic transfers, respond to alerts, and control the active simulation." actions={<>
      <Button variant="outline" onClick={onManageBots}><Bot size={16} /> Configure bots</Button>
      <Button onClick={() => onStatus(status === 'Running' ? 'Paused' : 'Running')}>
        {status === 'Running' ? <Pause size={16} /> : <Play size={16} />}
        {status === 'Running' ? 'Pause simulation' : status === 'Paused' ? 'Resume simulation' : 'Start new session'}
      </Button>
    </>} />
    <Card className="control-bar">
      <div className="control-session"><span className="metric-icon tone-teal"><Activity size={19} /></span><div><h2>{session.name}</h2><p className="mono">{session.id} · {count(session.transactions.length)} transfers</p></div><StatusBadge status={status} /></div>
      <div className="control-actions"><label className="inline-field">Feed interval
        <select value={cadence} onChange={event => onCadence(Number(event.target.value))} className="select-control">
          <option value={1500}>1.5 seconds</option><option value={4000}>4 seconds</option><option value={8000}>8 seconds</option>
        </select></label>
        <Button variant="outline" size="sm" onClick={onGenerate} disabled={status === 'Ended' || !activeBots.length}><Plus size={15} /> Generate transfer</Button>
        <Button variant="ghost" size="sm" onClick={() => onStatus('Ended')} disabled={status === 'Ended'}><Square size={14} /> End session</Button>
      </div>
    </Card>
    <div className="arena-grid">
      <Card className="scoreboard-panel">
        <PanelHeader title="Attacker vs defender" description="Transfer outcomes for synthetic fraud" />
        <div className="scoreboard">
          <div className="tone-rose"><Crosshair size={20} /><span>Attacker</span><strong>{count(missed)}</strong><small>Fraud allowed</small></div>
          <div className="score-divider"><span>VS</span></div>
          <div className="tone-teal"><ShieldCheck size={21} /><span>Defender</span><strong>{count(totals.detected)}</strong><small>Fraud flagged</small></div>
        </div>
      </Card>
      <Card>
        <PanelHeader title="Active bots" description={activeBots.length + ' of ' + bots.length + ' enabled'} action={<Button size="sm" variant="ghost" onClick={onManageBots}>Manage <ArrowRight size={14} /></Button>} />
        {activeBots.length ? <div className="active-bots">{activeBots.map(bot => <div key={bot.id}>
          <span className={'bot-avatar tone-' + (bot.kind === 'Attacker' ? 'rose' : 'teal')}><Bot size={16} /></span>
          <span><strong>{bot.name}</strong><small>{bot.kind}</small></span><i />
        </div>)}</div> : <Empty title="No bots enabled" detail="Enable a bot to generate new transfers." />}
      </Card>
      <Card className="arena-alerts" id="live-alerts">
        <PanelHeader title="Fraud alerts" description="Latest flagged transfers" action={<CircleAlert size={17} className="muted" />} />
        {alerts.length ? <div className="alert-list">{alerts.slice(0, 3).map(tx => <AlertItem key={tx.id} tx={tx} onOpen={() => onOpen(tx)} />)}</div>
          : <Empty title="No fraud alerts" />}
      </Card>
    </div>
    <Card className="table-panel">
      <PanelHeader title="Live transaction feed" description={status === 'Running' && activeBots.length ? 'Updates automatically as bots generate transfers' : 'Showing recorded session activity'}
        action={<select className="select-control" aria-label="Filter feed decisions" value={filter} onChange={event => setFilter(event.target.value as 'ALL' | Decision)}>
          <option value="ALL">All decisions</option><option value="ALLOW">Allowed</option><option value="CHALLENGE">Challenged</option><option value="BLOCK">Blocked</option>
        </select>} />
      <TransactionTable transactions={feed} onOpen={onOpen} />
    </Card>
  </>
}

function TransactionFacts({ tx }: { tx: Transaction }) {
  return <dl className="facts-grid">
    <div><dt>Amount</dt><dd>{money(tx.amount, true)}</dd></div><div><dt>Sender</dt><dd>{tx.sender}</dd></div>
    <div><dt>Recipient</dt><dd>{tx.receiver}</dd></div><div><dt>Channel</dt><dd>{tx.channel}</dd></div>
    <div><dt>Device</dt><dd className="mono">{tx.device}</dd></div><div><dt>Recorded</dt><dd>{date(tx.timestamp)} · {time(tx.timestamp)}</dd></div>
  </dl>
}

function RuleBreakdown({ tx }: { tx: Transaction }) {
  const signalTotal = tx.hits.reduce((total, hit) => total + hit.points, 0)
  const challenge = tx.thresholds ? ' (' + tx.thresholds.challenge + ')' : ''
  const block = tx.thresholds ? ' (' + tx.thresholds.block + ')' : ''
  const explanations: Record<Decision, string> = {
    ALLOW: 'The engine allowed this transfer because its score was below the challenge threshold' + challenge + ' at the time.',
    CHALLENGE: 'The engine requested verification because the score reached the challenge threshold' + challenge + ' at the time.',
    BLOCK: 'The engine blocked this transfer because the score reached the block threshold' + block + ' at the time.',
  }
  return <Card>
    <PanelHeader title="Risk score breakdown" description="Rule contributions recorded at decision time" action={<Risk tx={tx} />} />
    <div className="rules-breakdown">
      {tx.hits.length ? tx.hits.map(hit => <div className="rule-hit" key={hit.id}>
        <span className="metric-icon tone-amber"><Zap size={16} /></span><div><strong>{hit.name}</strong><p>{hit.description}</p></div><Badge tone="amber">+{hit.points}</Badge>
      </div>) : <Empty title="No fraud rules triggered" />}
      <div className="explanation"><ShieldCheck size={17} /><div><strong>Decision explanation</strong><p>{explanations[tx.decision]}{signalTotal > 100 && ' The raw score of ' + signalTotal + ' was capped at 100.'}
        {tx.review && ' An analyst later ' + tx.review.outcome.toLowerCase() + ' the transfer.'}</p></div></div>
    </div>
  </Card>
}

export function Investigation({ workspace, transactionId, onOpen, onReview }: {
  workspace: Workspace; transactionId?: string; onOpen: Open; onReview: Open;
}) {
  const [query, setQuery] = useState('')
  const [sessionFilter, setSessionFilter] = useState('')
  const [offset, setOffset] = useState(0)
  const sessions = [workspace.session, ...workspace.history.filter(session => session.id !== workspace.session.id)]
  const session = transactionId ? sessions.find(candidate => candidate.transactions.some(tx => tx.id === transactionId)) : undefined
  const tx = session?.transactions.find(candidate => candidate.id === transactionId)
  const searchableSession = sessions.find(candidate => candidate.id === sessionFilter) ?? session ?? workspace.session
  const matches = searchableSession.transactions.filter(candidate => (candidate.id + ' ' + candidate.sender + ' ' + candidate.receiver + ' ' + candidate.device).toLowerCase().includes(query.trim().toLowerCase())).reverse()
  const start = Math.max(0, Math.min(offset, Math.max(0, Math.floor((matches.length - 1) / 8) * 8)))
  const accountHistory = tx && session ? session.transactions.filter(candidate => candidate.id !== tx.id && (candidate.sender === tx.sender || candidate.receiver === tx.sender)).slice(-6).reverse() : []
  const linked = new Map<string, { tx: Transaction; reason: string }>()
  if (tx && session) {
    for (const candidate of [...session.transactions].reverse()) {
      if (candidate.sender === tx.sender || candidate.decision === 'ALLOW' || linked.has(candidate.sender)) continue
      if (candidate.device === tx.device) linked.set(candidate.sender, { tx: candidate, reason: 'Shared device ' + tx.device })
      else if (candidate.receiver === tx.receiver) linked.set(candidate.sender, { tx: candidate, reason: 'Flagged transfer to ' + tx.receiver })
    }
  }
  return <>
    <PageHeading eyebrow="CASE WORKSPACE" title="Fraud investigation" description="Examine individual decisions and trace activity across related accounts." />
    {tx && <div className="split-grid">
      <Card>
        <PanelHeader title={tx.id} description={tx.fraud ? 'Synthetic attacker transfer' : 'Synthetic legitimate transfer'} action={<DecisionBadge decision={tx.decision} />} />
        <TransactionFacts tx={tx} />
        {tx.decision === 'CHALLENGE' && !tx.review && <div className="panel-footer"><Button variant="outline" onClick={() => onReview(tx)}>Open in review centre <ArrowRight size={15} /></Button></div>}
      </Card>
      <RuleBreakdown tx={tx} />
    </div>}
    {tx && <div className="split-grid lower-investigation">
      <Card className="table-panel">
        <PanelHeader title="Account transaction history" description={'Recent transfers for ' + tx.sender} />
        <TransactionTable transactions={accountHistory} onOpen={onOpen} />
      </Card>
      <Card>
        <PanelHeader title="Suspicious account relationships" description="Other flagged accounts in this session" />
        {linked.size ? <div className="relationship-list">{[...linked].slice(0, 6).map(([sender, link]) => <button className="alert-item tone-amber" key={sender} onClick={() => onOpen(link.tx)}>
          <span className="alert-icon"><GitBranch size={17} /></span><span><strong>{sender}</strong><small>{link.reason}</small></span><ArrowRight size={15} className="alert-arrow" />
        </button>)}</div> : <Empty title="No flagged account relationships" />}
      </Card>
    </div>}
    <Card className="table-panel">
      <PanelHeader title="Find a transaction" description="Search by transaction, account, or device ID" action={<div className="search-controls">
        <select className="select-control" aria-label="Investigation session" value={searchableSession.id} onChange={event => { setSessionFilter(event.target.value); setOffset(0) }}>
          {sessions.map(candidate => <option key={candidate.id} value={candidate.id}>{candidate.id}</option>)}
        </select>
        <label className="search-box"><Search size={16} /><input type="search" aria-label="Search transactions" placeholder="Search transactions" value={query}
          onChange={event => { setQuery(event.target.value); setOffset(0) }} /></label>
      </div>} />
      <TransactionTable transactions={matches.slice(start, start + 8)} onOpen={onOpen} />
      {matches.length > 8 && <div className="pagination"><span>{start + 1}–{Math.min(start + 8, matches.length)} of {count(matches.length)}</span>
        <Button variant="outline" size="icon" aria-label="Previous transactions" disabled={!start} onClick={() => setOffset(start - 8)}><ArrowLeft size={15} /></Button>
        <Button variant="outline" size="icon" aria-label="Next transactions" disabled={start + 8 >= matches.length} onClick={() => setOffset(start + 8)}><ArrowRight size={15} /></Button>
      </div>}
    </Card>
  </>
}

export function ReviewCentre({ workspace, transactionId, onUpdate, onInvestigate }: {
  workspace: Workspace; transactionId?: string;
  onUpdate: (tx: Transaction, change: Partial<Pick<Transaction, 'review' | 'verification'>>) => void;
  onInvestigate: Open;
}) {
  const challenges = useMemo(() => [workspace.session, ...workspace.history.filter(session => session.id !== workspace.session.id)]
    .flatMap(session => session.transactions).filter(tx => tx.decision === 'CHALLENGE'), [workspace.session, workspace.history])
  const pending = challenges.filter(tx => !tx.review).reverse()
  const history = challenges.filter(tx => tx.review).sort((first, second) => second.review!.timestamp - first.review!.timestamp)
  const [tab, setTab] = useState<'pending' | 'history'>('pending')
  const [selected, setSelected] = useState(transactionId)
  const [offset, setOffset] = useState(0)
  const verificationControl = useRef<HTMLSelectElement>(null)
  useEffect(() => {
    if (transactionId) {
      setSelected(transactionId)
      setTab('pending')
      setOffset(0)
    }
  }, [transactionId])
  const tx = pending.find(candidate => candidate.id === selected) ?? pending[0]
  const listed = tab === 'pending' ? pending : history
  const start = Math.max(0, Math.min(offset, Math.max(0, Math.floor((listed.length - 1) / 10) * 10)))
  function review(transaction: Transaction, outcome: 'Approved' | 'Rejected') {
    onUpdate(transaction, { review: { outcome, analyst: 'Alex Morgan', timestamp: Date.now() } })
  }
  return <>
    <PageHeading eyebrow="ANALYST QUEUE" title="Review centre" description="Review challenged transactions and record manual decisions." />
    <div className="review-layout">
      <Card className="table-panel">
        <PanelHeader title="Review queue" description={count(pending.length) + ' transactions awaiting a decision'} action={<Badge tone="amber" dot>{count(pending.length)} pending</Badge>} />
        <div className="segmented tabs"><button aria-pressed={tab === 'pending'} onClick={() => { setTab('pending'); setOffset(0) }}>Pending review</button>
          <button aria-pressed={tab === 'history'} onClick={() => { setTab('history'); setOffset(0) }}>Review history</button></div>
        {tab === 'pending' ? <TransactionTable transactions={pending.slice(start, start + 10)} onOpen={candidate => {
          setSelected(candidate.id)
          verificationControl.current?.focus()
        }} showVerification actionLabel="Review" /> :
          history.length ? <div className="table-wrap"><table><thead><tr><th>Transaction</th><th>Outcome</th><th>Verification</th><th>Analyst</th><th>Reviewed</th></tr></thead>
            <tbody>{history.slice(start, start + 10).map(candidate => <tr key={candidate.id}>
              <td><button className="transaction-link mono" onClick={() => onInvestigate(candidate)}>{candidate.id}</button></td>
              <td><StatusBadge status={candidate.review!.outcome} /></td><td><StatusBadge status={candidate.verification ?? 'Pending'} /></td>
              <td>{candidate.review!.analyst}</td><td className="no-wrap muted">{date(candidate.review!.timestamp)} · {time(candidate.review!.timestamp)}</td>
            </tr>)}</tbody></table></div> : <Empty title="No completed reviews yet" />}
        {listed.length > 10 && <div className="pagination"><span>{start + 1}–{Math.min(start + 10, listed.length)} of {count(listed.length)}</span>
          <Button variant="outline" size="icon" aria-label="Previous reviews" disabled={!start} onClick={() => setOffset(start - 10)}><ArrowLeft size={15} /></Button>
          <Button variant="outline" size="icon" aria-label="Next reviews" disabled={start + 10 >= listed.length} onClick={() => setOffset(start + 10)}><ArrowRight size={15} /></Button>
        </div>}
      </Card>
      {tab === 'pending' && <Card className="review-detail">
        <PanelHeader title={tx ? tx.id : 'Transaction review'} description={tx ? tx.sender + ' → ' + tx.receiver : undefined} action={tx ? <Risk tx={tx} /> : undefined} />
        {tx ? <div className="review-body">
          <strong className="review-amount">{money(tx.amount, true)}</strong>
          <div className="review-verification"><span><Fingerprint size={17} /> Verification status</span><StatusBadge status={tx.verification ?? 'Pending'} /></div>
          <label className="field">Update verification<div className="select-wrapper"><select ref={verificationControl} className="select-control" value={tx.verification ?? 'Pending'}
            onChange={event => onUpdate(tx, { verification: event.target.value as Verification })}>
            <option>Pending</option><option>Verified</option><option>Failed</option>
          </select><ChevronDown size={14} /></div></label>
          <div className="review-signals"><strong>Triggered rules</strong>{tx.hits.map(hit => <Badge key={hit.id} tone="amber">{hit.name}</Badge>)}</div>
          <div className="review-buttons">
            <Button onClick={() => review(tx, 'Approved')} disabled={tx.verification !== 'Verified'}><Check size={16} /> Approve</Button>
            <Button variant="danger" onClick={() => review(tx, 'Rejected')}><X size={16} /> Reject</Button>
          </div>
          {tx.verification !== 'Verified' && <p className="muted small">Set verification to Verified to approve.</p>}
          <Button variant="ghost" onClick={() => onInvestigate(tx)}>Investigate transaction <ArrowRight size={15} /></Button>
        </div> : <Empty title="The review queue is clear" />}
      </Card>}
    </div>
  </>
}

export function SessionSummary({ session }: { session: Session }) {
  const totals = summarize(session.transactions)
  const flagged = totals.challenged + totals.blocked
  const accuracy = totals.total ? (totals.detected + totals.total - totals.fraud - totals.falsePositives) / totals.total : null
  return <Card>
    <PanelHeader title={session.name} description={session.id + ' · ' + date(session.ended ?? session.started)}
      action={<Button variant="outline" size="sm" onClick={() => downloadReport(session)}><ArrowDownToLine size={15} /> Download CSV</Button>} />
    <dl className="facts-grid">
      <div><dt>Transactions</dt><dd>{count(totals.total)}</dd></div><div><dt>Flagged</dt><dd>{count(flagged)}</dd></div>
      <div><dt>Detection rate</dt><dd>{percent(totals.detectionRate)}</dd></div><div><dt>Detection accuracy</dt><dd>{percent(accuracy)}</dd></div>
      <div><dt>Fraud losses</dt><dd>{money(totals.losses)}</dd></div><div><dt>Prevented fraud</dt><dd>{money(totals.prevented)}</dd></div>
    </dl>
  </Card>
}
