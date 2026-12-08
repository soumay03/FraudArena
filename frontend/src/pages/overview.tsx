import { useMemo, useState } from 'react'
import { Activity, ArrowDownToLine, ArrowLeftRight, ArrowRight, BadgeCheck, CircleSlash2, Clock3, Crosshair, Radar, ShieldAlert, ShieldCheck, Wallet } from 'lucide-react'
import { Area, AreaChart, CartesianGrid, Cell, Pie, PieChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Metric, PageHeading, PanelHeader, TransactionTable } from '@/components/dashboard'
import { count, downloadReport, money, percent, summarize, type Transaction, type Workspace } from '@/simulation'

const hour = 3600000
const dayLabel = new Intl.DateTimeFormat([], { hour: 'numeric', minute: '2-digit', hourCycle: 'h23' })
const ranges = [{ label: '1H', hours: 1, points: 12 }, { label: '6H', hours: 6, points: 12 }, { label: '24H', hours: 24, points: 24 }]
const chartColors = { allowed: '#40dfbd', blocked: '#fc718e', challenged: '#f6ba69' }
const tooltip = { background: '#141d27', border: '1px solid #303c4b', borderRadius: 8, color: '#e8eff6', fontSize: 12 }

function VolumeChart({ data }: { data: { label: string; Total: number; Flagged: number }[] }) {
  return <div className="volume-chart" role="img" aria-label="Area chart of total and flagged transactions over the selected time range">
    <ResponsiveContainer width="100%" height="100%" minWidth={0} initialDimension={{ width: 555, height: 224 }}>
      <AreaChart data={data} margin={{ top: 10, right: 8, left: -23, bottom: 0 }}>
        <defs>
          <linearGradient id="volume-fill" x1="0" x2="0" y1="0" y2="1"><stop offset="0%" stopColor="#37dabb" stopOpacity={0.26} /><stop offset="100%" stopColor="#37dabb" stopOpacity={0.01} /></linearGradient>
          <linearGradient id="flagged-fill" x1="0" x2="0" y1="0" y2="1"><stop offset="0%" stopColor="#f6ba69" stopOpacity={0.12} /><stop offset="100%" stopColor="#f6ba69" stopOpacity={0.01} /></linearGradient>
        </defs>
        <CartesianGrid vertical={false} stroke="#26323e" strokeDasharray="3 5" />
        <XAxis dataKey="label" tickLine={false} axisLine={false} minTickGap={18} tickMargin={9} tick={{ fill: '#8e9eb1', fontSize: 11 }} />
        <YAxis allowDecimals={false} tickLine={false} axisLine={false} tickMargin={8} tick={{ fill: '#8e9eb1', fontSize: 11 }} />
        <Tooltip contentStyle={tooltip} labelStyle={{ color: '#bcc9d6' }} itemStyle={{ color: '#edf3fa' }} />
        <Area type="monotone" dataKey="Total" stroke="#3bdfbc" strokeWidth={2.5} fill="url(#volume-fill)" isAnimationActive={false} />
        <Area type="monotone" dataKey="Flagged" stroke="#f6ba69" strokeWidth={1.7} fill="url(#flagged-fill)" isAnimationActive={false} />
      </AreaChart>
    </ResponsiveContainer>
  </div>
}

export function Overview({ workspace, onOpen, onLive }: { workspace: Workspace; onOpen: (tx: Transaction) => void; onLive: () => void }) {
  const [range, setRange] = useState(ranges[2])
  const { session } = workspace
  const until = session.ended ?? session.transactions.at(-1)?.timestamp ?? session.started
  const period = range.hours * hour
  const since = until - period
  const transactions = useMemo(() => session.transactions.filter(tx => tx.timestamp > since), [session.transactions, since])
  const totals = summarize(transactions)
  const previous = session.transactions.filter(tx => tx.timestamp <= since && tx.timestamp > since - period).length
  const step = period / range.points
  const chart = Array.from({ length: range.points }, (_, i) => ({
    label: dayLabel.format(since + i * step), Total: 0, Flagged: 0,
  }))
  for (const tx of transactions) {
    const bucket = chart[Math.min(Math.floor((tx.timestamp - since) / step), chart.length - 1)]
    bucket.Total += 1
    if (tx.decision !== 'ALLOW') bucket.Flagged += 1
  }
  const decisions = [
    { name: 'Allowed', value: totals.allowed, fill: chartColors.allowed },
    { name: 'Challenged', value: totals.challenged, fill: chartColors.challenged },
    { name: 'Blocked', value: totals.blocked, fill: chartColors.blocked },
  ]
  const performance = [
    { label: 'Fraud detection rate', value: percent(totals.detectionRate), icon: Crosshair, tone: 'teal', detail: 'Synthetic fraud challenged or blocked' },
    { label: 'False positive rate', value: percent(totals.falsePositiveRate), icon: Radar, tone: 'blue', detail: 'Legitimate transfers challenged or blocked' },
    { label: 'Fraud losses', value: money(totals.losses), icon: Wallet, tone: 'rose', detail: 'Synthetic fraud allowed or approved' },
    { label: 'Prevented fraud', value: money(totals.prevented), icon: BadgeCheck, tone: 'teal', detail: 'Synthetic fraud blocked or rejected' },
  ]
  return <>
    <PageHeading eyebrow="MONITORING WORKSPACE" title="Fraud overview" description="Monitor transaction activity and detection performance across your simulation." actions={<>
      <Button variant="outline" onClick={() => downloadReport({ ...session, transactions })}><ArrowDownToLine size={16} /> Export report</Button>
      <Button onClick={onLive}><Activity size={16} /> Open live arena <ArrowRight size={15} /></Button>
    </>} />
    <div className="section-toolbar">
      <div className="section-label"><h2>Transaction overview</h2><span className="tiny-divider" /><span className="mono muted">{session.id}</span></div>
      <div className="range-control" aria-label="Overview time range">
        <Clock3 size={14} aria-hidden="true" />{ranges.map(option => <button key={option.label} aria-pressed={option === range} onClick={() => setRange(option)}>{option.label}</button>)}
      </div>
    </div>
    <div className="metric-grid">
      <Metric label="Total transactions" value={count(totals.total)} note={previous ? 'vs. previous period' : 'in selected period'} tone="blue" icon={ArrowLeftRight}
        change={previous ? (totals.total - previous) / previous * 100 : undefined} />
      <Metric label="Allowed transactions" value={count(totals.allowed)} note={totals.total ? percent(totals.allowed / totals.total) + ' of transactions' : 'in selected period'} tone="teal" icon={ShieldCheck} />
      <Metric label="Challenged transactions" value={count(totals.challenged)} note={totals.total ? percent(totals.challenged / totals.total) + ' of transactions' : 'in selected period'} tone="amber" icon={ShieldAlert} />
      <Metric label="Blocked transactions" value={count(totals.blocked)} note={totals.total ? percent(totals.blocked / totals.total) + ' of transactions' : 'in selected period'} tone="rose" icon={CircleSlash2} />
    </div>
    <Card className="performance-strip">
      {performance.map(({ label, value, icon: Icon, tone, detail }) => <div className={'performance-item tone-' + tone} key={label} title={detail}>
        <span className="performance-icon"><Icon size={17} /></span><div><span>{label}</span><strong>{value}</strong></div>
      </div>)}
    </Card>
    <div className="chart-grid">
      <Card className="volume-panel">
        <PanelHeader title="Transaction volume" description={'Activity over the last ' + range.hours + (range.hours === 1 ? ' hour' : ' hours')} action={<div className="chart-legend">
          <span><i style={{ background: chartColors.allowed }} /> Total</span><span><i style={{ background: chartColors.challenged }} /> Flagged</span>
        </div>} />
        <VolumeChart data={chart} />
      </Card>
      <Card className="distribution-panel">
        <PanelHeader title="Decision breakdown" description="Distribution of engine decisions" />
        <div className="donut" role="img" aria-label={decisions.map(decision => decision.name + ': ' + decision.value).join(', ')}>
          <ResponsiveContainer width="100%" height="100%" minWidth={0} initialDimension={{ width: 160, height: 142 }}>
            <PieChart>
              <Pie data={totals.total ? decisions : [{ name: 'No transactions', value: 1, fill: '#283644' }]} dataKey="value" nameKey="name"
                startAngle={90} endAngle={-270} innerRadius={47} outerRadius={65} paddingAngle={totals.total ? 3 : 0} cornerRadius={4} stroke="none" isAnimationActive={false}>
                {(totals.total ? decisions : [{ name: 'No transactions', fill: '#283644' }]).map(decision => <Cell key={decision.name} fill={decision.fill} />)}
              </Pie>
            </PieChart>
          </ResponsiveContainer>
          <div className="donut-label"><strong>{count(totals.total)}</strong><span>Transactions</span></div>
        </div>
        <div className="decision-legend">{decisions.map(decision => <div key={decision.name}>
          <span><i style={{ background: decision.fill }} />{decision.name}</span><strong>{count(decision.value)}</strong><span>{percent(totals.total ? decision.value / totals.total : 0)}</span>
        </div>)}</div>
      </Card>
    </div>
    <Card className="table-panel">
      <PanelHeader title="Recent transactions" description="Latest activity in the selected time range"
        action={<Button variant="outline" size="sm" onClick={onLive}>View live feed <ArrowRight size={15} /></Button>} />
      <TransactionTable transactions={transactions.slice(-5).reverse()} onOpen={onOpen} />
    </Card>
  </>
}
