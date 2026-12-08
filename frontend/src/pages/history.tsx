import { useState } from 'react'
import { Archive, ArrowDownToLine, ArrowRight, CalendarDays, LineChart as LineIcon } from 'lucide-react'
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Empty, PageHeading, PanelHeader } from '@/components/dashboard'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { count, date, downloadReport, money, percent, summarize, type Session } from '@/simulation'
import { SessionSummary } from './operations'

function accuracy(totals: ReturnType<typeof summarize>) {
  return totals.total ? (totals.detected + totals.total - totals.fraud - totals.falsePositives) / totals.total : null
}
export function SimulationHistory({ history, onInvestigate }: { history: Session[]; onInvestigate: (id: string) => void }) {
  const [selected, setSelected] = useState(history[0]?.id)
  const session = history.find(item => item.id === selected) ?? history[0]
  const data = history.map(item => ({ item, totals: summarize(item.transactions) }))
  const trend = [...data].reverse().map(({ item, totals }) => ({
    id: item.id,
    Accuracy: accuracy(totals) === null ? null : 100 * accuracy(totals)!,
    Detection: totals.detectionRate === null ? null : 100 * totals.detectionRate,
  }))
  return <>
    <PageHeading eyebrow="SIMULATION REPORTS" title="Simulation history" description="Compare completed sessions, explore accuracy trends, and download results."
      actions={session && <Button variant="outline" onClick={() => downloadReport(session)}><ArrowDownToLine size={16} /> Export selected session</Button>} />
    {session ? <>
      <div className="history-grid">
        <Card>
          <PanelHeader title="Detection accuracy trend" description="Accuracy and fraud detection rate by completed session" action={<LineIcon size={18} className="muted" />} />
          <div className="history-chart" role="img" aria-label="Trends in accuracy and fraud detection by session">
            <ResponsiveContainer width="100%" height="100%" minWidth={0} initialDimension={{ width: 440, height: 200 }}>
              <LineChart data={trend} margin={{ top: 8, right: 16, left: -5, bottom: 8 }}>
                <CartesianGrid vertical={false} stroke="#26323e" strokeDasharray="3 5" />
                <XAxis dataKey="id" tickLine={false} axisLine={false} tick={{ fill: '#8e9eb1', fontSize: 11 }} />
                <YAxis domain={[0, 100]} tickFormatter={value => value + '%'} tickLine={false} axisLine={false} tick={{ fill: '#8e9eb1', fontSize: 11 }} />
                <Tooltip contentStyle={{ background: '#141d27', border: '1px solid #303c4b', borderRadius: 8 }} itemStyle={{ color: '#edf3fa' }}
                  formatter={value => typeof value === 'number' ? value.toFixed(1) + '%' : '—'} />
                <Line type="monotone" dataKey="Accuracy" stroke="#40dfbd" strokeWidth={2.5} dot={{ r: 4 }} isAnimationActive={false} />
                <Line type="monotone" dataKey="Detection" stroke="#8ea8ff" strokeWidth={2} dot={{ r: 4 }} isAnimationActive={false} />
              </LineChart>
            </ResponsiveContainer>
          </div>
          <div className="chart-legend history-legend"><span><i style={{ background: '#40dfbd' }} /> Accuracy</span><span><i style={{ background: '#8ea8ff' }} /> Fraud detection rate</span></div>
        </Card>
        <SessionSummary session={session} />
      </div>
      <Card className="table-panel">
        <PanelHeader title="Completed sessions" description="Performance comparison" action={<Archive size={18} className="muted" />} />
        <div className="table-wrap"><table><thead><tr><th>Session</th><th>Completed</th><th>Transfers</th><th>Detection rate</th><th>Accuracy</th><th>Prevented</th><th><span className="sr-only">Actions</span></th></tr></thead>
          <tbody>{data.map(({ item, totals }) => <tr key={item.id} data-selected={item.id === session.id}>
            <td><button className="transaction-link" onClick={() => setSelected(item.id)} aria-pressed={item.id === session.id}>
              <span className="transaction-icon"><CalendarDays size={15} /></span><span><strong>{item.name}</strong><small>{item.id}</small></span>
            </button></td>
            <td className="no-wrap muted">{date(item.ended ?? item.started)}</td>
            <td className="mono">{count(totals.total)}</td><td className="mono">{percent(totals.detectionRate)}</td>
            <td className="mono">{percent(accuracy(totals))}</td><td className="amount">{money(totals.prevented)}</td>
            <td><div className="table-actions"><Button variant="ghost" size="icon" aria-label={'Investigate ' + item.id} onClick={() => onInvestigate(item.id)}><ArrowRight size={16} /></Button>
              <Button variant="ghost" size="icon" aria-label={'Download ' + item.id} onClick={() => downloadReport(item)}><ArrowDownToLine size={16} /></Button></div></td>
          </tr>)}</tbody></table></div>
      </Card>
    </> : <Card><Empty title="No completed sessions" detail="End a simulation to view its report here." /></Card>}
  </>
}
