import { useState } from 'react'
import { Bot as BotIcon, Crosshair, RotateCcw, Save, SlidersHorizontal } from 'lucide-react'
import { Badge, LoadState, PageHeading, PanelHeader } from '@/components/dashboard'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { useData, type SessionView } from '@/api'
import { count, finished, percent, title, type Bot, type BotUpdate, type Difficulty, type Policy, type Settings } from '@/simulation'

const MAX_CHANCE_PER_TICK = 100
type BotControls = Omit<BotUpdate, 'intensity'>

export function BotManagement({ view }: { view: SessionView }) {
  const { api, session, revision } = view
  const settings = useData<Settings>(api, '/simulations/' + session.id + '/settings', revision)
  const [filter, setFilter] = useState('All')
  const description = finished(session) ? 'View the saved bot settings for this finished session.' : 'Saved settings take effect on the next tick.'
  return <>
    {!settings.data && <PageHeading title="Bot management" description={description} />}
    <LoadState error={settings.error} loading={!settings.data} />
    {settings.data && <BotForm key={JSON.stringify(settings.data.bots)} settings={settings.data} view={view} description={description} filter={filter} onFilter={setFilter} />}
  </>
}

function BotForm({ settings, view, description, filter, onFilter }: {
  settings: Settings; view: SessionView; description: string; filter: string; onFilter: (filter: string) => void
}) {
  const [drafts, setDrafts] = useState(settings.bots)
  const disabled = view.busy || finished(view.session)
  const changes = drafts.flatMap(({ slot, enabled, frequency, difficulty }, index) => {
    const saved = settings.bots[index]
    return enabled !== saved.enabled || frequency !== saved.frequency || difficulty !== saved.difficulty
      ? [{ slot, settings: { enabled, frequency, intensity: saved.intensity, difficulty } }] : []
  })
  const invalid = drafts.some(({ frequency }) =>
    !Number.isInteger(frequency) || frequency < 1 || frequency > MAX_CHANCE_PER_TICK)

  return <form onSubmit={event => {
    event.preventDefault()
    if (disabled || invalid || !changes.length) return
    void view.run(() => view.api.post('/simulations/' + view.session.id + '/settings/bots', { bots: changes }), 'Bot settings saved.')
  }}>
    <PageHeading title="Bot management" description={description} actions={<>
      <Button variant="outline" disabled={disabled} onClick={() => setDrafts(settings.bots.map(bot => ({
        ...bot, ...settings.botDefaults[bot.slot], intensity: bot.intensity,
      })))}><RotateCcw size={15} /> Restore defaults</Button>
      <Button type="submit" disabled={disabled || invalid || !changes.length}><Save size={15} /> Save changes</Button>
    </>} />
    <div className="section-toolbar"><h2>Bot profiles</h2><div className="segmented">{['All', 'Attacker', 'Legitimate'].map(group =>
      <button type="button" key={group} aria-pressed={group === filter} onClick={() => onFilter(group)}>{group}</button>)}</div></div>
    {invalid && <p className="form-error" role="alert">Use whole numbers from 1 to {MAX_CHANCE_PER_TICK} for chance per tick.</p>}
    <div className="bot-grid">{drafts.filter(bot => filter === 'All' || bot.attacker === (filter === 'Attacker')).map(bot =>
      <BotCard key={bot.slot} bot={bot} view={view} onChange={patch => setDrafts(current =>
        current.map(draft => draft.slot === bot.slot ? { ...draft, ...patch } : draft))} />)}</div>
  </form>
}

function BotCard({ bot, view, onChange }: { bot: Bot; view: SessionView; onChange: (patch: Partial<BotControls>) => void }) {
  const m = view.report?.bots.find(row => row.slot === bot.slot)?.metrics
  const tone = bot.attacker ? 'rose' : 'teal'
  return <Card className="bot-card">
    <div className="bot-head"><span className={'bot-avatar tone-' + tone}>{bot.attacker ? <Crosshair /> : <BotIcon />}</span>
      <div><h2>{title(bot.profile)}</h2><Badge tone={tone}>{bot.attacker ? 'Attacker' : 'Legitimate'} · Slot {bot.slot}</Badge></div></div>
    {m && <div className="bot-stats"><div><span>Allowed</span><strong>{count(m.decisions.ALLOW ?? 0)}</strong></div>
      <div><span>Challenged</span><strong>{count(m.decisions.CHALLENGE ?? 0)}</strong></div><div><span>Blocked</span><strong>{count(m.decisions.BLOCK ?? 0)}</strong></div></div>}
    <fieldset className="form-stack" disabled={view.busy || finished(view.session)}>
      <label><input type="checkbox" checked={bot.enabled} onChange={e => onChange({ enabled: e.target.checked })} /> Enabled</label>
      <label className="field">Difficulty<select className="select-control" value={bot.difficulty} onChange={e => onChange({ difficulty: e.target.value as Difficulty })}>
        {['EASY', 'NORMAL', 'HARD'].map(d => <option value={d} key={d}>{title(d)}</option>)}</select></label>
      <label className="field">Chance per tick (%)<input type="number" min="1" max={MAX_CHANCE_PER_TICK} required className="number-control" value={bot.frequency || ''}
        onChange={e => onChange({ frequency: Math.min(Number(e.target.value), MAX_CHANCE_PER_TICK) })} /></label>
    </fieldset>
  </Card>
}

export function DetectionEngine({ view }: { view: SessionView }) {
  const settings = useData<Settings>(view.api, '/simulations/' + view.session.id + '/settings', view.revision)
  const description = finished(view.session) ? 'View the saved detection policy for this finished session.' : 'Tune the scoring policy for future transfers in this simulation.'
  return <><PageHeading title="Detection engine" description={description} />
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
    <PanelHeader title="Detection rules" description="Effectiveness is the share of rule hits on labeled fraud. A weight of zero disables the rule." />
    <div className="bot-grid">{Object.keys(draft.weights).sort().map(id => {
        const rule = view.report?.rules.find(r => r.ruleId === id)
        return <Card className="bot-card" key={id}>
          <div className="bot-head"><span className="bot-avatar tone-blue"><SlidersHorizontal /></span><h3>{title(id)}</h3></div>
          <div className="bot-stats rule-stats"><div><span>Triggered</span><strong>{view.report ? count(rule?.hits ?? 0) : '—'}</strong></div>
            <div><span>Effectiveness</span><strong>{percent(rule?.precision ?? null)}</strong></div></div>
          <div className="form-stack">
            <label><input type="checkbox" aria-label={'Enable ' + id} checked={draft.weights[id] > 0}
              onChange={e => weight(id, e.target.checked ? settings.defaults.weights[id] || 1 : 0)} /> Enabled</label>
            <label className="field">Weight<input className="number-control" type="number" min="0" max="100" required aria-label={id + ' weight'}
              value={Number.isFinite(draft.weights[id]) ? draft.weights[id] : ''} onChange={e => weight(id, e.target.valueAsNumber)} /></label>
          </div>
        </Card>
      })}</div>
  </fieldset></form>
}
