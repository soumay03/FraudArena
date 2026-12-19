import { useEffect, useState } from 'react'
import { ArrowDownToLine, ArrowRight, Plus, Trash2 } from 'lucide-react'
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Empty, LoadState, PageHeading, Pagination, PanelHeader, StatusBadge } from '@/components/dashboard'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { ArenaApi, errorMessage, useData, type Action } from '@/api'
import { date, MAX_TICKS_PER_SECOND, percent, title, type Difficulty, type Metrics, type Report, type Session, type SessionPage } from '@/simulation'

const difficultyDescriptions: Record<Difficulty, string> = {
  EASY: 'One fraud profile alongside three legitimate bots. Runs for 20 ticks.',
  NORMAL: 'Two fraud profiles alongside three legitimate bots. Runs for 20 ticks.',
  HARD: 'Four fraud profiles alongside three legitimate bots, with more attempts per tick. Runs for 20 ticks.',
}

export function CreateSession({ api, run, busy, onSelect }: { api: ArenaApi; run: Action; busy: boolean; onSelect: (session: Session) => void }) {
  const [name, setName] = useState('')
  const [difficulty, setDifficulty] = useState<Difficulty>('NORMAL')
  const [speed, setSpeed] = useState('2')
  return <Card className="threshold-panel"><PanelHeader title="Create a simulation" description={difficultyDescriptions[difficulty]} />
    <form className="create-form" onSubmit={e => {
      e.preventDefault()
      void run(async () => {
        const session = await api.post<Session>('/simulations', { name: name.trim(), difficulty, ticksPerSecond: Number(speed) })
        onSelect(session)
      }, 'Simulation created.')
    }}>
      <label className="field">Session name<input className="number-control" maxLength={100} required value={name} onChange={e => setName(e.target.value)} /></label>
      <label className="field">Difficulty<select className="select-control" value={difficulty} onChange={e => setDifficulty(e.target.value as Difficulty)}>
        {Object.keys(difficultyDescriptions).map(mode => <option key={mode} value={mode}>{title(mode)}</option>)}</select></label>
      <div className="field">
        <span id="simulation-speed-limit">Maximum {MAX_TICKS_PER_SECOND} ticks per second</span>
        <label className="field">Ticks per second<input className="number-control" type="number" required min="1" max={MAX_TICKS_PER_SECOND}
          aria-describedby="simulation-speed-limit" value={speed} onChange={e => setSpeed(e.target.valueAsNumber > MAX_TICKS_PER_SECOND
            ? String(MAX_TICKS_PER_SECOND) : e.target.value)} /></label>
      </div>
      <Button type="submit" disabled={busy || !name.trim()}><Plus size={16} /> Create session</Button>
    </form></Card>
}

export function SimulationCenter({ api, run, busy, revision, onSelect, onInvestigate, onDeleted }: {
  api: ArenaApi; run: Action; busy: boolean; revision: number; onSelect: (session: Session) => void; onInvestigate: (session: Session) => void
  onDeleted: (id: string) => void
}) {
  const [page, setPage] = useState(0)
  const [filter, setFilter] = useState('')
  const path = '/simulations?page=' + page + '&size=5' + (filter ? '&status=' + filter : '')
  const sessions = useData<SessionPage>(api, path, revision, 10000)
  const pageCount = sessions.data?.totalPages
  useEffect(() => {
    if (pageCount !== undefined && page > 0 && page >= pageCount) setPage(Math.max(0, pageCount - 1))
  }, [page, pageCount])
  const ids = sessions.data?.simulations.map(s => s.id).join(',') ?? ''
  const [reports, setReports] = useState<{ key: string; metrics?: Record<string, Metrics>; error?: string }>({ key: '' })
  useEffect(() => {
    if (!ids) return
    const controller = new AbortController()
    const load = async () => {
      try {
        const pairs = await Promise.all(ids.split(',').map(async id =>
          [id, (await api.get<Report>('/simulations/' + id + '/report', controller.signal)).overall] as const))
        if (!controller.signal.aborted) setReports({ key: ids, metrics: Object.fromEntries(pairs) })
      } catch (e) {
        if (!controller.signal.aborted) setReports({ key: ids, error: errorMessage(e) })
      }
    }
    void load()
    return () => controller.abort()
  }, [api, ids, sessions.data, revision])
  const rows = sessions.data?.simulations ?? []
  const metrics = reports.key === ids ? reports.metrics : undefined
  const trend = [...rows].reverse().map(s => ({ name: s.name, accuracy: metrics?.[s.id]?.detectionAccuracy, recall: metrics?.[s.id]?.recall }))
  function deleteSession(session: Session) {
    if (!window.confirm('Delete "' + session.name + '" and its simulation data? This is permanent.')) return
    void run(async () => {
      await api.post('/simulations/' + session.id + '/delete', {})
      onDeleted(session.id)
    }, 'Session deleted.')
  }
  return <><PageHeading title="Simulation Center" description="Open a saved run, compare results, or export its transfers." />
    <CreateSession api={api} run={run} busy={busy} onSelect={onSelect} />
    <Card className="table-panel"><PanelHeader title="Sessions" action={<select className="select-control" aria-label="Filter sessions" value={filter} onChange={e => { setFilter(e.target.value); setPage(0) }}>
      <option value="">All states</option>{['READY','RUNNING','PAUSED','STOPPED','COMPLETED'].map(s => <option key={s} value={s}>{title(s)}</option>)}</select>} />
      <LoadState error={sessions.error || (reports.key === ids ? reports.error : undefined)} loading={!sessions.data} />
      {sessions.data && <>{rows.length ? <div className="table-wrap session-table"><table role="table" aria-label="Saved sessions">
        <thead role="rowgroup"><tr role="row">{['Session', 'Created', 'Status', 'Tick', 'Accuracy', 'Actions'].map(label =>
          <th key={label} role="columnheader" scope="col">{label}</th>)}</tr></thead>
        <tbody role="rowgroup">{rows.map(s => <tr key={s.id} role="row"><td role="cell">{s.name}</td>
          <td role="cell"><span className="session-fact" aria-hidden="true">Created</span>{date(s.createdAt)}</td>
          <td role="cell"><span className="session-fact" aria-hidden="true">Status</span><StatusBadge status={s.status} /></td>
          <td role="cell"><span className="session-fact" aria-hidden="true">Tick</span>{s.currentTick} / {s.maxTicks}</td>
          <td role="cell"><span className="session-fact" aria-hidden="true">Accuracy</span>{percent(metrics?.[s.id]?.detectionAccuracy ?? null)}</td>
          <td role="cell"><div className="table-actions"><Button variant="outline" size="sm" onClick={() => onSelect(s)}>Open <ArrowRight size={14} /></Button>
            <Button variant="ghost" size="sm" onClick={() => onInvestigate(s)}>Investigate</Button><Button variant="ghost" size="icon" aria-label={'Download ' + s.name}
              disabled={busy} onClick={() => void run(() => api.export(s.id))}><ArrowDownToLine size={15} /></Button>
            <Button variant="danger" size="sm" disabled={busy} aria-label={'Delete ' + s.name} onClick={() => deleteSession(s)}><Trash2 size={14} /> Delete</Button></div></td></tr>)}</tbody></table></div> : <Empty title="No matching sessions" />}
        <Pagination result={sessions.data} onPage={setPage} /></>}
    </Card>
    {rows.length > 0 && metrics && <Card><PanelHeader title="Performance by session" description="Accuracy and recall for sessions on this page" />
      <div className="history-chart" role="img" aria-label="Session accuracy and recall"><ResponsiveContainer width="100%" height="100%" minWidth={0}>
        <LineChart data={trend}><CartesianGrid vertical={false} stroke="var(--chart-grid)" strokeDasharray="4 4" />
          <XAxis dataKey="name" tick={{ fill: 'var(--muted-foreground)', fontSize: 12 }} />
          <YAxis domain={[0,1]} tickFormatter={n => percent(n)} width={64} tick={{ fill: 'var(--muted-foreground)', fontSize: 12 }} />
          <Tooltip contentStyle={{ background: 'var(--surface)', border: '1px solid var(--border)', borderRadius: 10 }}
            formatter={n => typeof n === 'number' ? percent(n) : '—'} />
          <Line dataKey="accuracy" name="Accuracy" stroke="var(--decision-allow)" isAnimationActive={false} />
          <Line dataKey="recall" name="Recall" stroke="var(--accent-blue)" isAnimationActive={false} /></LineChart>
      </ResponsiveContainer></div></Card>}
  </>
}
