import { useState, type FormEvent } from 'react'
import { Activity, Bot as BotIcon, Check, CircleAlert, Crosshair, Gauge, RotateCcw, Save, ShieldCheck, Zap } from 'lucide-react'
import { Badge, PageHeading, PanelHeader, StatusBadge } from '@/components/dashboard'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { count, defaultRules, defaultThresholds, percent, type Bot, type Rule, type Thresholds, type Workspace } from '@/simulation'

function Toggle({ checked, label, onChange }: { checked: boolean; label: string; onChange: (checked: boolean) => void }) {
  return <button type="button" className="switch" role="switch" aria-label={label} aria-checked={checked} onClick={() => onChange(!checked)}><span /></button>
}

export function BotManagement({ workspace, onChange }: { workspace: Workspace; onChange: (bot: Bot) => void }) {
  const [filter, setFilter] = useState<'All bots' | 'Attacker' | 'Legitimate'>('All bots')
  const { bots, session } = workspace
  const visible = bots.filter(bot => filter === 'All bots' || filter === bot.kind)
  return <>
    <PageHeading eyebrow="SIMULATION SETUP" title="Bot management" description="Manage the synthetic actors generating transactions in your simulation." />
    <div className="section-toolbar">
      <div className="section-label"><h2>Bot profiles</h2><Badge tone="teal" dot>{bots.filter(bot => bot.enabled).length} enabled</Badge></div>
      <div className="segmented" aria-label="Filter bot profiles">
        {(['All bots', 'Attacker', 'Legitimate'] as const).map(category => <button key={category} aria-pressed={filter === category} onClick={() => setFilter(category)}>{category}</button>)}
      </div>
    </div>
    <div className="bot-grid">{visible.map(bot => {
      const own = session.transactions.filter(tx => tx.botId === bot.id)
      const flagged = own.filter(tx => tx.decision !== 'ALLOW').length
      const blocked = own.filter(tx => tx.decision === 'BLOCK').length
      const tone = bot.kind === 'Attacker' ? 'rose' : 'teal'
      return <Card className="bot-card" key={bot.id}>
        <div className="bot-head"><span className={'bot-avatar tone-' + tone}>{bot.kind === 'Attacker' ? <Crosshair size={20} /> : <BotIcon size={20} />}</span>
          <div><h2>{bot.name}</h2><Badge tone={tone}>{bot.kind}</Badge></div>
          <Toggle checked={bot.enabled} label={'Enable ' + bot.name} onChange={enabled => onChange({ ...bot, enabled })} /></div>
        <p>{bot.description}</p>
        <div className="bot-stats"><div><span>Transfers</span><strong>{count(own.length)}</strong></div><div><span>Flagged</span><strong>{percent(own.length ? flagged / own.length : null, 0)}</strong></div>
          <div><span>Blocked</span><strong>{count(blocked)}</strong></div></div>
        <div className="bot-settings"><label className="field">Difficulty<select className="select-control" value={bot.difficulty}
          aria-label={bot.name + ' difficulty'} onChange={event => onChange({ ...bot, difficulty: event.target.value as Bot['difficulty'] })}>
          <option>Easy</option><option>Normal</option><option>Hard</option>
        </select></label>
          <label className="field">Activity <span className="range-caption">{bot.activity} / 5</span>
            <input type="range" min={1} max={5} value={bot.activity} aria-label={bot.name + ' activity'}
              onChange={event => onChange({ ...bot, activity: Number(event.target.value) })} />
          </label></div>
      </Card>
    })}</div>
  </>
}

export function DetectionEngine({ workspace, onSave }: { workspace: Workspace; onSave: (rules: Rule[], thresholds: Thresholds) => void }) {
  const [rules, setRules] = useState(workspace.rules)
  const [challenge, setChallenge] = useState(String(workspace.thresholds.challenge))
  const [block, setBlock] = useState(String(workspace.thresholds.block))
  const [saved, setSaved] = useState(false)
  const [error, setError] = useState('')
  const changed = JSON.stringify(rules) !== JSON.stringify(workspace.rules)
    || challenge !== String(workspace.thresholds.challenge) || block !== String(workspace.thresholds.block)
  const transactions = workspace.session.transactions
  function updateRule(id: string, change: Partial<Rule>) {
    setRules(current => current.map(rule => rule.id === id ? { ...rule, ...change } : rule))
    setSaved(false)
  }
  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const next = { challenge: Number(challenge), block: Number(block) }
    if (next.challenge >= next.block) {
      setError('The block threshold must be greater than the challenge threshold.')
      return
    }
    onSave(rules, next)
    setChallenge(String(next.challenge))
    setBlock(String(next.block))
    setSaved(true)
    setError('')
  }
  return <form onSubmit={save}>
    <PageHeading eyebrow="RISK CONFIGURATION" title="Detection engine" description="Tune rules and score thresholds for future simulated transfers." actions={<>
      <Button variant="outline" onClick={() => { setRules(defaultRules); setChallenge(String(defaultThresholds.challenge)); setBlock(String(defaultThresholds.block)); setSaved(false); setError('') }}>
        <RotateCcw size={16} /> Restore defaults
      </Button>
      <Button type="submit" disabled={!changed}>{saved && !changed ? <Check size={16} /> : <Save size={16} />}{saved && !changed ? 'Settings saved' : 'Save changes'}</Button>
    </>} />
    <Card className="threshold-panel">
      <PanelHeader title="Risk thresholds" description="A transfer is challenged or blocked when its score reaches the threshold." action={<Gauge size={20} className="muted" />} />
      <div className="threshold-fields">
        <label className="field"><span><CircleAlert size={16} className="text-amber" /> Challenge threshold</span>
          <input className="number-control" type="number" min={1} max={99} step={1} required value={challenge} onChange={event => { setChallenge(event.target.value); setSaved(false); setError('') }} /></label>
        <label className="field"><span><ShieldCheck size={16} className="text-rose" /> Block threshold</span>
          <input className="number-control" type="number" min={2} max={100} step={1} required value={block} onChange={event => { setBlock(event.target.value); setSaved(false); setError('') }} /></label>
      </div>
      {error && <p className="form-error" role="alert">{error}</p>}
    </Card>
    <Card className="table-panel engine-panel">
      <PanelHeader title="Detection rules" description="Effectiveness shows the share of triggered transfers labeled as synthetic fraud in this session."
        action={<Badge tone="teal" dot>{rules.filter(rule => rule.enabled).length} enabled</Badge>} />
      <div className="table-wrap"><table><thead><tr><th>Rule</th><th>Status</th><th>Weight</th><th>Triggered</th><th>Effectiveness</th><th>Enabled</th></tr></thead>
        <tbody>{rules.map(rule => {
          const triggered = transactions.filter(tx => tx.hits.some(hit => hit.id === rule.id))
          const fraud = triggered.filter(tx => tx.fraud).length
          return <tr key={rule.id}>
            <td><div className="engine-rule"><span className="metric-icon tone-blue"><Zap size={16} /></span>
              <span><strong>{rule.name}</strong><small>{rule.description}</small></span></div></td>
            <td><StatusBadge status={rule.enabled ? 'Enabled' : 'Disabled'} /></td>
            <td><input className="number-control weight-control" aria-label={rule.name + ' weight'} type="number" min={0} max={100} step={1} required
              value={Number.isNaN(rule.points) ? '' : rule.points} onChange={event => updateRule(rule.id, { points: event.target.valueAsNumber })} /></td>
            <td className="mono">{count(triggered.length)}</td><td><span className="effectiveness"><Activity size={14} />{percent(triggered.length ? fraud / triggered.length : null)}</span></td>
            <td><Toggle checked={rule.enabled} label={'Enable ' + rule.name} onChange={enabled => updateRule(rule.id, { enabled })} /></td>
          </tr>
        })}</tbody></table></div>
    </Card>
  </form>
}
