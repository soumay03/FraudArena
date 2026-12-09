import { useState } from 'react'
import { Bot as BotIcon, Crosshair, RotateCcw, Save } from 'lucide-react'
import { Badge, LoadState, PageHeading, PanelHeader } from '@/components/dashboard'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { useData, type SessionView } from '@/api'
import { count, finished, percent, title, type Bot, type Difficulty, type Policy, type Settings } from '@/simulation'

export function BotManagement({ view }: { view: SessionView }) {
  const { api, session, revision } = view
  const settings = useData<Settings>(api, '/simulations/' + session.id + '/settings', revision)
  const [filter, setFilter] = useState('All')
  const bots = settings.data?.bots.filter(bot => filter === 'All' || bot.attacker === (filter === 'Attacker'))
  return <>
    <PageHeading eyebrow="SIMULATION SETUP" title="Bot management" description="Saved settings take effect on the next tick." />
    <div className="section-toolbar"><h2>Bot profiles</h2><div className="segmented">{['All', 'Attacker', 'Legitimate'].map(group =>
      <button key={group} aria-pressed={group === filter} onClick={() => setFilter(group)}>{group}</button>)}</div></div>
    <LoadState error={settings.error} loading={!settings.data} />
    <div className="bot-grid">{bots?.map(bot => <BotCard key={JSON.stringify(bot)} bot={bot} view={view} />)}</div>
  </>
}

function BotCard({ bot, view }: { bot: Bot; view: SessionView }) {
  const [draft, setDraft] = useState(bot)
  const m = view.report?.bots.find(row => row.slot === bot.slot)?.metrics
  const tone = bot.attacker ? 'rose' : 'teal'
  return <Card className="bot-card"><form onSubmit={event => {
    event.preventDefault()
    const { enabled, frequency, intensity, difficulty } = draft
    void view.run(() => view.api.post('/simulations/' + view.session.id + '/settings/bots/' + bot.slot,
      { enabled, frequency, intensity, difficulty }), 'Bot settings saved.')
  }}>
    <div className="bot-head"><span className={'bot-avatar tone-' + tone}>{bot.attacker ? <Crosshair /> : <BotIcon />}</span>
      <div><h2>{title(bot.profile)}</h2><Badge tone={tone}>{bot.attacker ? 'Attacker' : 'Legitimate'} · Slot {bot.slot}</Badge></div></div>
    {m && <div className="bot-stats"><div><span>Transfers</span><strong>{count(m.attempts)}</strong></div>
      <div><span>Challenged</span><strong>{count(m.decisions.CHALLENGE ?? 0)}</strong></div><div><span>Blocked</span><strong>{count(m.decisions.BLOCK ?? 0)}</strong></div></div>}
    <fieldset className="form-stack" disabled={view.busy || finished(view.session)}>
      <label><input type="checkbox" checked={draft.enabled} onChange={e => setDraft({ ...draft, enabled: e.target.checked })} /> Enabled</label>
      <label className="field">Difficulty<select className="select-control" value={draft.difficulty} onChange={e => setDraft({ ...draft, difficulty: e.target.value as Difficulty })}>
        {['EASY', 'NORMAL', 'HARD'].map(d => <option value={d} key={d}>{title(d)}</option>)}</select></label>
      <label className="field">Chance per tick (%)<input type="number" min="1" max="100" required className="number-control" value={draft.frequency || ''}
        onChange={e => setDraft({ ...draft, frequency: Number(e.target.value) })} /></label>
      <label className="field">Intensity<input type="number" min="1" max="5" required className="number-control" value={draft.intensity || ''}
        onChange={e => setDraft({ ...draft, intensity: Number(e.target.value) })} /></label>
      <Button type="submit" disabled={JSON.stringify(draft) === JSON.stringify(bot)}>Save {title(bot.profile)}</Button>
    </fieldset>
  </form></Card>
}

export function DetectionEngine({ view }: { view: SessionView }) {
  const settings = useData<Settings>(view.api, '/simulations/' + view.session.id + '/settings', view.revision)
  return <><PageHeading eyebrow="RISK CONFIGURATION" title="Detection engine" description="Tune the scoring policy for future transfers in this simulation." />
    <LoadState error={settings.error} loading={!settings.data} />
    {settings.data && <PolicyForm key={JSON.stringify(settings.data.policy)} view={view} settings={settings.data} />}</>
}

function PolicyForm({ view, settings }: { view: SessionView; settings: Settings }) {
  const [draft, setDraft] = useState<Policy>(settings.policy)
  const invalid = draft.challengeThreshold >= draft.blockThreshold
  const changed = draft.challengeThreshold !== settings.policy.challengeThreshold || draft.blockThreshold !== settings.policy.blockThreshold ||
    Object.keys(draft.weights).some(id => draft.weights[id] !== settings.policy.weights[id])
  function weight(id: string, points: number) {
    setDraft(current => ({ ...current, weights: { ...current.weights, [id]: points } }))
  }
  return <form onSubmit={event => {
    event.preventDefault()
    if (!invalid) void view.run(() => view.api.post('/simulations/' + view.session.id + '/settings/risk', {
      challengeThreshold: draft.challengeThreshold, blockThreshold: draft.blockThreshold, weights: draft.weights,
    }), 'Detection policy saved.')
  }}><fieldset disabled={view.busy || finished(view.session)}>
    <Card className="threshold-panel"><PanelHeader title="Risk thresholds" action={<div className="heading-actions">
      <Button variant="outline" onClick={() => setDraft(settings.defaults)}><RotateCcw size={15} /> Restore defaults</Button>
      <Button type="submit" disabled={!changed || invalid}><Save size={15} /> Save changes</Button></div>} />
      <div className="threshold-fields">{(['challengeThreshold', 'blockThreshold'] as const).map((field, i) =>
        <label key={field} className="field">{i ? 'Block' : 'Challenge'} threshold<input className="number-control" type="number" min={i ? 2 : 1} max={i ? 100 : 99} required
          value={draft[field] || ''} onChange={e => setDraft({ ...draft, [field]: Number(e.target.value) })} /></label>)}</div>
      {invalid && <p className="form-error">The block threshold must exceed the challenge threshold.</p>}
    </Card>
    <Card className="table-panel"><PanelHeader title="Detection rules" description="Effectiveness is the share of rule hits on labeled fraud. A weight of zero disables the rule." />
      <div className="table-wrap"><table><thead><tr><th>Rule</th><th>Weight</th><th>Triggered</th><th>Effectiveness</th><th>Enabled</th></tr></thead>
      <tbody>{Object.keys(draft.weights).sort().map(id => {
        const rule = view.report?.rules.find(r => r.ruleId === id)
        return <tr key={id}><td>{title(id)}</td><td><input className="number-control weight-control" type="number" min="0" max="100" required aria-label={id + ' weight'}
          value={Number.isFinite(draft.weights[id]) ? draft.weights[id] : ''} onChange={e => weight(id, e.target.valueAsNumber)} /></td>
          <td>{view.report ? count(rule?.hits ?? 0) : '—'}</td><td>{percent(rule?.precision ?? null)}</td><td><input type="checkbox" aria-label={'Enable ' + id}
            checked={draft.weights[id] > 0} onChange={e => weight(id, e.target.checked ? settings.defaults.weights[id] || 1 : 0)} /></td></tr>
      })}</tbody></table></div>
    </Card>
  </fieldset></form>
}
