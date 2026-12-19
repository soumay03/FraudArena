import { useState } from 'react'
import { Activity, ArrowDownToLine, ArrowLeftRight, Bot as BotIcon, CircleSlash2, Clock3, Pause, Play, Plus, ShieldAlert, ShieldCheck, SlidersHorizontal, Square } from 'lucide-react'
import { Area, AreaChart, CartesianGrid, Cell, Pie, PieChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { AlertItem, Badge, Empty, LoadState, Metric, PageHeading, PanelHeader, StatusBadge } from '@/components/dashboard'
import { ArenaEvaluation } from '@/components/evaluation'
import { useData, type Resource, type SessionView } from '@/api'
import { count, finished, MAX_TICKS_PER_SECOND, percent, title, type Report, type Session, type Settings, type Transaction, type TransferPage } from '@/simulation'

const hour = 3600000
const dayLabel = new Intl.DateTimeFormat([], { hour: 'numeric', minute: '2-digit', hourCycle: 'h23' })
const ranges = [{ label: '1H', hours: 1, points: 12 }, { label: '6H', hours: 6, points: 12 }, { label: '24H', hours: 24, points: 24 }]
const chartColors = { allowed: 'var(--decision-allow)', blocked: 'var(--decision-block)', challenged: 'var(--decision-challenge)' }
const tooltip = { background: 'var(--surface)', border: '1px solid var(--border)', borderRadius: 10, color: 'var(--foreground)', fontSize: 12 }
const axisTick = { fill: 'var(--muted-foreground)', fontSize: 12 }
const volumeSeries = [
  { key: 'Total', color: 'var(--accent-blue)' },
  { key: 'Flagged', color: '#b9a9fa' },
  { key: 'Allowed', color: chartColors.allowed },
  { key: 'Challenged', color: chartColors.challenged },
  { key: 'Blocked', color: chartColors.blocked },
] as const
type VolumeSeries = (typeof volumeSeries)[number]
type VolumeBucket = { label: string } & Record<VolumeSeries['key'], number>

function VolumeChart({ data, series }: { data: VolumeBucket[]; series: readonly VolumeSeries[] }) {
  const label = series.map(({ key }) => key.toLowerCase()).join(', ')
  return <div className="volume-chart" role="img" aria-label={'Transaction volume over the selected time range: ' + label}>
    <ResponsiveContainer width="100%" height="100%" minWidth={0} initialDimension={{ width: 555, height: 224 }}>
      <AreaChart data={data} margin={{ top: 10, right: 7, left: -17, bottom: 0 }}>
        <defs>
          <linearGradient id="volume-fill" x1="0" x2="0" y1="0" y2="1"><stop offset="0%" stopColor="var(--accent-blue)" stopOpacity={0.28} /><stop offset="100%" stopColor="var(--accent-blue)" stopOpacity={0.02} /></linearGradient>
        </defs>
        <CartesianGrid vertical={false} stroke="var(--chart-grid)" strokeDasharray="4 4" />
        <XAxis dataKey="label" tickLine={false} axisLine={false} minTickGap={18} tickMargin={9} tick={axisTick} />
        <YAxis allowDecimals={false} tickLine={false} axisLine={false} tickMargin={10} tick={axisTick} />
        <Tooltip contentStyle={tooltip} labelStyle={{ color: 'var(--muted-foreground)' }} />
        {series.map(({ key, color }) => <Area key={key} type="monotone" dataKey={key} stroke={color}
          strokeWidth={key === 'Total' ? 2.7 : 2} strokeDasharray={key === 'Flagged' ? '5 4' : undefined}
          fill={key === 'Total' ? 'url(#volume-fill)' : 'none'} isAnimationActive={false} />)}
      </AreaChart>
    </ResponsiveContainer>
  </div>
}


function ArenaReport({ report }: { report: Report }) {
  const [selectedRange, setSelectedRange] = useState<(typeof ranges)[number]>()
  const metrics = report.overall
  const until = report.volume.length ? Date.parse(report.volume[report.volume.length - 1].at) : null
  const span = until === null ? 0 : until - Date.parse(report.volume[0].at)
  const range = selectedRange ?? ranges.find(option => span < option.hours * hour) ?? ranges[ranges.length - 1]
  const period = range.hours * hour
  const since = (until ?? 0) - period
  const step = period / range.points
  const hasDecisionVolume = report.volume.every(point =>
    point.allowed !== undefined && point.challenged !== undefined && point.blocked !== undefined)
  const series = hasDecisionVolume ? volumeSeries : volumeSeries.slice(0, 2)
  const chart = Array.from({ length: range.points }, (_, i): VolumeBucket => ({
    label: dayLabel.format(since + i * step), Total: 0, Flagged: 0, Allowed: 0, Challenged: 0, Blocked: 0,
  }))
  for (const point of report.volume) {
    const at = Date.parse(point.at)
    if (at <= since) continue
    const bucket = chart[Math.min(Math.floor((at - since) / step), chart.length - 1)]
    bucket.Total += point.attempts
    bucket.Flagged += point.flagged
    bucket.Allowed += point.allowed ?? 0
    bucket.Challenged += point.challenged ?? 0
    bucket.Blocked += point.blocked ?? 0
  }
  const decisions = [
    { name: 'Allowed', value: metrics.decisions.ALLOW ?? 0, fill: chartColors.allowed },
    { name: 'Challenged', value: metrics.decisions.CHALLENGE ?? 0, fill: chartColors.challenged },
    { name: 'Blocked', value: metrics.decisions.BLOCK ?? 0, fill: chartColors.blocked },
  ]
  return <>
    <div className="metric-grid">
      <Metric label="Total attempts" value={count(metrics.attempts)} note="Recorded in this session" tone="blue" icon={ArrowLeftRight} />
      <Metric label="Allowed" value={count(decisions[0].value)} note="Initial engine decision" tone="teal" icon={ShieldCheck} />
      <Metric label="Challenged" value={count(decisions[1].value)} note={count(metrics.pendingChallenges) + ' awaiting resolution'} tone="amber" icon={ShieldAlert} />
      <Metric label="Blocked" value={count(decisions[2].value)} note="Initial engine decision" tone="rose" icon={CircleSlash2} />
    </div>
    <div className="chart-grid">
      <Card className="volume-panel"><PanelHeader title="Transaction volume" description="Attempts and initial decisions by simulation time" action={<div className="range-control" role="group" aria-label="Chart time range">
        <Clock3 size={14} />{ranges.map(option => <button key={option.label} aria-pressed={option === range} onClick={() => setSelectedRange(option)}>{option.label}</button>)}
      </div>} />
        {until === null ? <p className="panel-note">The first recorded tick will appear here.</p> : <VolumeChart data={chart} series={series} />}
        <div className="chart-legend history-legend">{series.map(({ key, color }) =>
          <span key={key}><i style={{ background: color }} />{key}</span>
        )}</div>
        {!hasDecisionVolume && <p className="panel-note">Decision lines require an updated backend.</p>}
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
    <ArenaEvaluation metrics={metrics} />
  </>
}

export function LiveArena({ view, alerts, onOpen, onSelect, onBots }: {
  view: SessionView; alerts: Resource<TransferPage>; onOpen: (tx: Transaction) => void; onSelect: (session: Session) => void; onBots: () => void
}) {
  const { session, busy, api, run, report, accounts, revision } = view
  const path = '/simulations/' + session.id
  const settings = useData<Settings>(api, path + '/settings', revision)
  const command = (action: string, extra = {}) => void run(async () => {
    const next = await api.post<Session>(path + '/commands', { action, ...extra })
    if (next.id !== session.id) onSelect(next)
  })
  const ended = finished(session)
  const nextAction = session.status === 'RUNNING' ? 'PAUSE' : session.status === 'PAUSED' ? 'RESUME' : 'START'
  const active = settings.data?.bots.filter(bot => bot.enabled)
  const activeRules = settings.data && Object.entries(settings.data.policy.weights)
    .filter(([, weight]) => weight > 0).sort(([a], [b]) => a.localeCompare(b))
  return <>
    <PageHeading title="Live Fraud Arena" description={session.name} actions={<>
      <Button variant="outline" disabled={busy} onClick={() => void run(() => api.export(session.id))}><ArrowDownToLine size={16} /> Export transfers</Button>
      <Button variant="outline" onClick={onBots}><BotIcon size={16} /> Configure bots</Button>
      <Button disabled={busy} onClick={() => command(ended ? 'RESET' : nextAction)}>{session.status === 'RUNNING' ? <Pause size={16} /> : <Play size={16} />}
        {ended ? 'Reset as new session' : title(nextAction) + ' simulation'}</Button>
    </>} />
    <Card className="control-bar"><div className="control-session"><Activity /><strong>Tick {session.currentTick} / {session.maxTicks}</strong><StatusBadge status={session.status} /></div>
      <div className="control-actions"><label className="inline-field">Ticks per second<select className="select-control" disabled={busy || ended} value={session.ticksPerSecond} onChange={e => command('SET_SPEED', { ticksPerSecond: Number(e.target.value) })}>
        {Array.from({ length: MAX_TICKS_PER_SECOND }, (_, i) => <option key={i + 1}>{i + 1}</option>)}</select></label>
        <Button variant="outline" disabled={busy || ended || session.status === 'RUNNING'} onClick={() => command('STEP')}><Plus size={15} /> Advance one tick</Button>
        <Button variant="ghost" disabled={busy || ended} onClick={() => command('STOP')}><Square size={14} /> End session</Button></div></Card>
    {report ? <ArenaReport report={report} /> : <LoadState loading />}
    <div className="arena-grid">
      <Card><PanelHeader title="Active bots" description={active && active.length + ' enabled'} /><LoadState error={settings.error} loading={!settings.data} />
        <div className="active-bots">{active?.map(bot => <div key={bot.slot}><BotIcon size={15} /><span>{title(bot.profile)} · {bot.slot}</span></div>)}</div>
        {active?.length === 0 && <Empty title="All bots are disabled" />}</Card>
      <Card><PanelHeader title="Active detection rules" description={activeRules && activeRules.length + ' enabled'} />
        <LoadState error={settings.error} loading={!settings.data} />
        <ul className="active-rules">{activeRules?.map(([id, weight]) =>
          <li key={id}><SlidersHorizontal size={15} /><span>{title(id)}</span><Badge tone="blue">{weight} pts</Badge></li>
        )}</ul>
        {activeRules?.length === 0 && <Empty title="All detection rules are disabled" />}</Card>
    </div>
    <Card className="arena-alerts"><PanelHeader title="Fraud alerts" description="Recent initial challenges and blocks" />
      <LoadState error={alerts.error} loading={!alerts.data} />
      {alerts.data && (alerts.data.transactions.length
        ? <div className="alert-list">{alerts.data.transactions.map(tx => <AlertItem key={tx.id} tx={tx} accounts={accounts} onOpen={() => onOpen(tx)} />)}</div>
        : <Empty title="No fraud alerts" />)}</Card>
  </>
}
