import { useState } from 'react'
import { Activity, ArrowDownToLine, ArrowLeftRight, ArrowRight, CircleSlash2, Clock3, ShieldAlert, ShieldCheck } from 'lucide-react'
import { Area, AreaChart, CartesianGrid, Cell, Pie, PieChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { LoadState, Metric, PageHeading, PanelHeader, TransactionTable } from '@/components/dashboard'
import { useData, type SessionView } from '@/api'
import { count, money, percent, type Metrics, type Transaction, type TransferPage } from '@/simulation'

const hour = 3600000
const dayLabel = new Intl.DateTimeFormat([], { hour: 'numeric', minute: '2-digit', hourCycle: 'h23' })
const ranges = [{ label: '1H', hours: 1, points: 12 }, { label: '6H', hours: 6, points: 12 }, { label: '24H', hours: 24, points: 24 }]
const chartColors = { allowed: 'var(--decision-allow)', blocked: 'var(--decision-block)', challenged: 'var(--decision-challenge)' }
const tooltip = { background: 'var(--surface)', border: '1px solid var(--border)', borderRadius: 10, color: 'var(--foreground)', fontSize: 12 }
const axisTick = { fill: 'var(--muted-foreground)', fontSize: 12 }

function VolumeChart({ data }: { data: { label: string; Total: number; Flagged: number }[] }) {
  return <div className="volume-chart" role="img" aria-label="Area chart of total and flagged transactions over the selected time range">
    <ResponsiveContainer width="100%" height="100%" minWidth={0} initialDimension={{ width: 555, height: 224 }}>
      <AreaChart data={data} margin={{ top: 10, right: 7, left: -17, bottom: 0 }}>
        <defs>
          <linearGradient id="volume-fill" x1="0" x2="0" y1="0" y2="1"><stop offset="0%" stopColor={chartColors.allowed} stopOpacity={0.48} /><stop offset="100%" stopColor={chartColors.allowed} stopOpacity={0.02} /></linearGradient>
          <linearGradient id="flagged-fill" x1="0" x2="0" y1="0" y2="1"><stop offset="0%" stopColor={chartColors.challenged} stopOpacity={0.22} /><stop offset="100%" stopColor={chartColors.challenged} stopOpacity={0.01} /></linearGradient>
        </defs>
        <CartesianGrid vertical={false} stroke="var(--chart-grid)" strokeDasharray="4 4" />
        <XAxis dataKey="label" tickLine={false} axisLine={false} minTickGap={18} tickMargin={9} tick={axisTick} />
        <YAxis allowDecimals={false} tickLine={false} axisLine={false} tickMargin={10} tick={axisTick} />
        <Tooltip contentStyle={tooltip} labelStyle={{ color: 'var(--muted-foreground)' }} itemStyle={{ color: 'var(--foreground)' }} />
        <Area type="monotone" dataKey="Total" stroke={chartColors.allowed} strokeWidth={2.7} fill="url(#volume-fill)" isAnimationActive={false} />
        <Area type="monotone" dataKey="Flagged" stroke={chartColors.challenged} strokeWidth={2} fill="url(#flagged-fill)" isAnimationActive={false} />
      </AreaChart>
    </ResponsiveContainer>
  </div>
}


export function Evaluation({ metrics: m }: { metrics: Metrics }) {
  const values = [
    ['True positives', count(m.truePositives)], ['True negatives', count(m.trueNegatives)],
    ['False positives', count(m.falsePositives)], ['False negatives', count(m.falseNegatives)],
    ['Precision', percent(m.precision)], ['Recall', percent(m.recall)], ['F1 score', percent(m.f1Score)],
    ['Detection accuracy', percent(m.detectionAccuracy)], ['False positive rate', percent(m.falsePositiveRate)],
    ['Fraud loss', money(m.fraudLossAmount)], ['Prevented fraud', money(m.preventedFraudAmount)],
    ['Average decision latency', m.averageDecisionLatencyMs === null ? '—' : m.averageDecisionLatencyMs.toFixed(2) + ' ms'],
    ['Balanced score', m.balancedScore === null ? '—' : m.balancedScore.toFixed(1) + ' / 100'],
    ['Pending challenges', count(m.pendingChallenges)],
  ]
  return <Card className="evaluation-panel"><PanelHeader title="Performance evaluation" description={count(m.attempts - m.pendingChallenges) + ' final fraud decisions · ' + count(m.latencySamples) + ' measured decisions'} />
    <dl className="facts-grid evaluation-grid">{values.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}</dl>
    <p className="panel-note">Pending challenges enter the score after resolution. The balanced score gives fraud recall and legitimate acceptance equal weight. A dash means the metric has insufficient data.</p>
  </Card>
}

export function Overview({ view, onOpen, onLive }: { view: SessionView; onOpen: (tx: Transaction) => void; onLive: () => void }) {
  const [range, setRange] = useState(ranges[2])
  const { api, session, report, accounts, revision, run } = view
  const recent = useData<TransferPage>(api, '/simulations/' + session.id + '/transfers?size=5', revision, 5000)
  if (!report) return <LoadState loading />
  const metrics = report.overall
  const until = report.volume.length ? Date.parse(report.volume[report.volume.length - 1].at) : null
  const period = range.hours * hour
  const since = (until ?? 0) - period
  const step = period / range.points
  const chart = Array.from({ length: range.points }, (_, i) => ({
    label: dayLabel.format(since + i * step), Total: 0, Flagged: 0,
  }))
  for (const point of report.volume) {
    const at = Date.parse(point.at)
    if (at <= since) continue
    const bucket = chart[Math.min(Math.floor((at - since) / step), chart.length - 1)]
    bucket.Total += point.attempts
    bucket.Flagged += point.flagged
  }
  const decisions = [
    { name: 'Allowed', value: metrics.decisions.ALLOW ?? 0, fill: chartColors.allowed },
    { name: 'Challenged', value: metrics.decisions.CHALLENGE ?? 0, fill: chartColors.challenged },
    { name: 'Blocked', value: metrics.decisions.BLOCK ?? 0, fill: chartColors.blocked },
  ]
  return <>
    <PageHeading title="Fraud overview" description={session.name + ' · Seed ' + session.seed}
      actions={<><Button variant="outline" disabled={view.busy} onClick={() => void run(() => api.export(session.id))}><ArrowDownToLine size={16} /> Export transfers</Button>
      <Button onClick={onLive}><Activity size={16} /> Open live arena <ArrowRight size={15} /></Button></>} />
    <div className="metric-grid">
      <Metric label="Total attempts" value={count(metrics.attempts)} note="Recorded in this session" tone="blue" icon={ArrowLeftRight} />
      <Metric label="Allowed" value={count(decisions[0].value)} note="Initial engine decision" tone="teal" icon={ShieldCheck} />
      <Metric label="Challenged" value={count(decisions[1].value)} note={count(metrics.pendingChallenges) + ' awaiting resolution'} tone="amber" icon={ShieldAlert} />
      <Metric label="Blocked" value={count(decisions[2].value)} note="Initial engine decision" tone="rose" icon={CircleSlash2} />
    </div>
    <Evaluation metrics={metrics} />
    <div className="chart-grid">
      <Card className="volume-panel"><PanelHeader title="Transaction volume" description="Attempts and flagged transfers by simulation time" action={<div className="range-control" aria-label="Chart time range">
        <Clock3 size={14} />{ranges.map(option => <button key={option.label} aria-pressed={option === range} onClick={() => setRange(option)}>{option.label}</button>)}
      </div>} />
        {until === null ? <p className="panel-note">The first recorded tick will appear here.</p> : <VolumeChart data={chart} />}
        <div className="chart-legend history-legend"><span><i style={{ background: chartColors.allowed }} /> Total</span><span><i style={{ background: chartColors.challenged }} /> Flagged</span></div>
      </Card>
      <Card className="distribution-panel"><PanelHeader title="Decision breakdown" description="Initial fraud decisions across the session" />
        <div className="donut" role="img" aria-label={decisions.map(decision => decision.name + ': ' + decision.value).join(', ')}>
          {metrics.attempts > 0 && <ResponsiveContainer width="100%" height="100%" minWidth={0} initialDimension={{ width: 160, height: 142 }}>
            <PieChart>
              <Pie data={decisions} dataKey="value" nameKey="name" startAngle={90} endAngle={-270}
                innerRadius={50} outerRadius={70} paddingAngle={3} cornerRadius={5} stroke="none" isAnimationActive={false}>
                {decisions.map(decision => <Cell key={decision.name} fill={decision.fill} />)}
              </Pie>
            </PieChart>
          </ResponsiveContainer>}
          <div className="donut-label"><strong>{count(metrics.attempts)}</strong><span>Transactions</span></div>
        </div>
        <div className="decision-legend">{decisions.map(decision => <div key={decision.name}>
          <span><i style={{ background: decision.fill }} />{decision.name}</span><strong>{count(decision.value)}</strong><span>{percent(metrics.attempts ? decision.value / metrics.attempts : null)}</span>
        </div>)}</div>
      </Card>
    </div>
    <Card className="table-panel"><PanelHeader title="Recent transactions" description="Latest committed attempts" />
      <LoadState error={recent.error} loading={!recent.data} />
      {recent.data && <TransactionTable transactions={recent.data.transactions} accounts={accounts} onOpen={onOpen} />}
    </Card>
  </>
}
