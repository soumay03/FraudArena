import { useEffect, useRef, useState } from 'react'
import { Activity, Bell, Bot, ChevronRight, CircleDot, ClipboardCheck, FlaskConical, History, LayoutDashboard, LogOut, Menu, Radar, RefreshCw, SlidersHorizontal, X } from 'lucide-react'
import { ArenaApi, errorMessage, useData, type Action, type Connection, type SessionView } from '@/api'
import { AlertItem, Empty, LoadState } from '@/components/dashboard'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { BotManagement, DetectionEngine } from '@/pages/configuration'
import { CreateSession, SimulationHistory } from '@/pages/history'
import { Investigation, LiveArena, ReviewCentre } from '@/pages/operations'
import { Overview } from '@/pages/overview'
import { title, type Account, type Identity, type Report, type Session, type SessionPage, type TransferPage } from '@/simulation'

const navigation = [
  { group: 'WORKSPACE', items: [
    { id: 'overview', name: 'Overview', icon: LayoutDashboard },
    { id: 'live-arena', name: 'Live fraud arena', icon: Activity },
    { id: 'investigation', name: 'Fraud investigation', icon: Radar },
    { id: 'review', name: 'Review centre', icon: ClipboardCheck },
  ] },
  { group: 'ADMINISTRATION', items: [
    { id: 'bots', name: 'Bot management', icon: Bot },
    { id: 'detection-engine', name: 'Detection engine', icon: SlidersHorizontal },
    { id: 'history', name: 'Simulation history', icon: History },
  ] },
]
const pages = navigation.flatMap(group => group.items)


function readRoute() {
  const [page, query] = window.location.hash.replace(/^#\/?/, '').split('?')
  const params = new URLSearchParams(query)
  const tx = Number(params.get('transaction'))
  return { page, session: params.get('session'), transaction: Number.isSafeInteger(tx) && tx > 0 ? tx : undefined }
}
function href(page: string, session?: string | null, transaction?: number) {
  const query = new URLSearchParams()
  if (session) query.set('session', session)
  if (transaction) query.set('transaction', String(transaction))
  return '#/' + page + (query.size ? '?' + query : '')
}

export function App() {
  const [connection, setConnection] = useState<Connection>()
  if (!connection) return <SignIn connect={setConnection} expire={api => setConnection(c => c?.api === api ? undefined : c)} />
  return <Workspace connection={connection} signOut={() => setConnection(undefined)} />
}

function SignIn({ connect, expire }: { connect: (c: Connection) => void; expire: (api: ArenaApi) => void }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  return <main className="auth-shell"><Card className="auth-card"><div className="brand"><img src="/arena-icon.svg" width="42" height="42" alt="" /><strong>Fraud Arena</strong></div>
    <h1>Sign in to the arena</h1><p className="muted">Use the operator, reviewer, or admin account configured on your server.</p>
    <form className="form-stack" onSubmit={async e => {
      e.preventDefault()
      if (busy) return
      const form = new FormData(e.currentTarget)
      const api: ArenaApi = new ArenaApi(String(form.get('username')).trim(), String(form.get('password')), () => expire(api))
      setBusy(true); setError('')
      try { connect({ api, identity: await api.get<Identity>('/me') }) }
      catch (cause) { setError(errorMessage(cause)) }
      finally { setBusy(false) }
    }}><label className="field">Username<input name="username" className="number-control" autoComplete="username" required autoFocus /></label>
      <label className="field">Password<input name="password" type="password" className="number-control" autoComplete="current-password" required /></label>
      {error && <p className="form-error" role="alert">{error}</p>}<Button type="submit" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</Button>
    </form></Card></main>
}

function Workspace({ connection: { api, identity }, signOut }: { connection: Connection; signOut: () => void }) {
  const operator = identity.roles.some(role => role === 'ADMIN' || role === 'OPERATOR')
  const reviewer = identity.roles.some(role => role === 'ADMIN' || role === 'REVIEWER')
  const [route, setRoute] = useState(readRoute)
  const [revision, refresh] = useState(0)
  const [busy, setBusy] = useState(false)
  const running = useRef(false)
  const [notice, setNotice] = useState<{ text: string; error?: boolean }>()
  const [menu, setMenu] = useState(false)
  const [alertsOpen, setAlertsOpen] = useState(false)
  const nav = pages.filter(item => operator || ['review', 'investigation', 'history'].includes(item.id))
  const active = nav.find(p => p.id === route.page) ?? nav.find(p => p.id === (operator ? 'overview' : 'review'))!
  const latest = useData<SessionPage>(api, !route.session && (operator || reviewer) ? '/simulations?size=1' : null, revision, 10000)
  const id = route.session ?? latest.data?.simulations[0]?.id
  const base = id ? '/simulations/' + encodeURIComponent(id) : null
  const session = useData<Session>(api, base, revision, 5000)
  const accounts = useData<Account[]>(api, base && base + '/accounts', revision, active.id === 'investigation' ? 5000 : 0)
  const report = useData<Report>(api, operator && base ? base + '/report' : null, revision, 5000)
  const alerts = useData<TransferPage>(api, base && base + '/transfers?flagged=true&size=4', revision, 5000)
  const pending = useData<TransferPage>(api, !operator && base ? base + '/transfers?status=PENDING&size=1' : null, revision, 5000)
  const pendingCount = report.data?.overall.pendingChallenges ?? pending.data?.totalElements
  const recent = alerts.data?.transactions ?? []
  const run: Action = async (operation, success) => {
    if (running.current) return false
    running.current = true; setBusy(true); setNotice(undefined)
    try { await operation(); if (success) setNotice({ text: success }); return true }
    catch (cause) { setNotice({ text: errorMessage(cause), error: true }); return false }
    finally { running.current = false; setBusy(false); refresh(i => i + 1) }
  }
  useEffect(() => {
    function sync() { setRoute(readRoute()); setMenu(false); setAlertsOpen(false) }
    function escape(e: KeyboardEvent) { if (e.key === 'Escape') { setMenu(false); setAlertsOpen(false) } }
    window.addEventListener('hashchange', sync); window.addEventListener('keydown', escape)
    return () => { window.removeEventListener('hashchange', sync); window.removeEventListener('keydown', escape) }
  }, [])
  useEffect(() => {
    if (id && !route.session) {
      window.history.replaceState(null, '', href(active.id, id, route.transaction))
      setRoute(readRoute())
    }
  }, [id, active.id, route.session, route.transaction])
  useEffect(() => { window.scrollTo(0, 0) }, [active.id, route.transaction, id])
  useEffect(() => {
    if (!notice || notice.error) return
    const timer = window.setTimeout(() => setNotice(undefined), 3500)
    return () => window.clearTimeout(timer)
  }, [notice])
  const navigate = (page: string, transaction?: number, chosen = id) => { window.location.hash = href(page, chosen, transaction); setAlertsOpen(false); setMenu(false) }
  const open = (tx: { id: number }) => navigate('investigation', tx.id)
  const select = (s: Session) => navigate(operator ? 'live-arena' : 'review', undefined, s.id)
  const view: SessionView | undefined = session.data && accounts.data ? {
    api, session: session.data, accounts: accounts.data, report: report.data, revision, run, busy, operator, reviewer,
  } : undefined
  if (!operator && !reviewer) return <main className="auth-shell"><Card className="auth-card"><h1>Direct account access</h1>
    <p>{identity.username} can use the direct account and transfer APIs. The simulation dashboard requires an operator, reviewer, or admin account.</p>
    <Button onClick={signOut}>Switch account</Button></Card></main>
  return <div className="app-shell"><a className="skip-link" href="#main-content" onClick={e => { e.preventDefault(); document.getElementById('main-content')?.focus() }}>Skip to content</a>
    {menu && <button className="nav-scrim" aria-label="Close navigation" onClick={() => setMenu(false)} />}
    <aside id="app-navigation" className={'sidebar' + (menu ? ' sidebar-open' : '')}><a className="brand" href={href(operator ? 'overview' : 'review', id)}>
      <img src="/arena-icon.svg" alt="" width="40" height="40" /><span><strong>Fraud Arena</strong><small>Analyst workspace</small></span></a>
      <nav aria-label="Main navigation">{navigation.map(group => <div className="nav-group" key={group.group}><p>{group.group}</p>
        {group.items.filter(item => nav.includes(item)).map(({ id: page, name, icon: Icon }) => <a key={page} className="nav-item" aria-current={active.id === page ? 'page' : undefined} href={href(page, id)}>
          <Icon size={17} /><span>{name}</span>{page === 'review' && !!pendingCount && <span className="nav-count">{pendingCount}</span>}</a>)}</div>)}</nav>
      <div className="sidebar-footer"><div className="workspace-context"><FlaskConical size={17} /><span><strong>{session.data?.name ?? 'Simulation workspace'}</strong>
        <small>{session.data ? 'Tick ' + session.data.currentTick + ' of ' + session.data.maxTicks : identity.username}</small></span></div></div></aside>
    <div className="workspace"><header className="topbar"><div className="topbar-left"><Button variant="ghost" size="icon" className="mobile-menu" aria-label="Open navigation"
      aria-controls="app-navigation" aria-expanded={menu} onClick={() => setMenu(!menu)}><Menu size={20} /></Button>
      <div className="breadcrumb"><span>Workspace</span><ChevronRight size={13} /><strong>{active.name}</strong></div></div>
      <div className="topbar-right">{session.data && <button className={'stream-badge ' + (session.data.status === 'RUNNING' ? 'is-live' : '')}
        onClick={() => navigate(operator ? 'live-arena' : 'review')}><CircleDot size={14} /><span>{title(session.data.status)}</span></button>}
        <Button size="icon" variant="ghost" aria-label="Refresh data" onClick={() => refresh(i => i + 1)}><RefreshCw size={16} /></Button>
        <div className="notifications"><Button variant="ghost" size="icon" aria-label="Fraud notifications" aria-expanded={alertsOpen} onClick={() => setAlertsOpen(!alertsOpen)}><Bell size={18} /></Button>
          {alertsOpen && <div className="notification-popover"><strong>Recent fraud alerts</strong><LoadState error={alerts.error} loading={!!id && !alerts.data} />
            {recent.map(tx => <AlertItem key={tx.id} accounts={accounts.data ?? []} tx={tx} onOpen={() => open(tx)} />)}
            {alerts.data && !recent.length && <Empty title="No fraud alerts" />}</div>}</div>
        <span className="profile-label"><strong>{identity.username}</strong><small>{identity.roles.map(title).join(', ')}</small></span>
        <Button size="icon" variant="ghost" aria-label="Sign out" onClick={signOut}><LogOut size={17} /></Button>
      </div></header>
      <main tabIndex={-1} id="main-content" className="page-content" key={id ?? 'empty'}>
        <LoadState error={latest.error || session.error || accounts.error || report.error || alerts.error || pending.error} />
        {active.id === 'history' ? <SimulationHistory api={api} run={run} busy={busy} operator={operator} revision={revision} onSelect={select}
          onInvestigate={s => navigate('investigation', undefined, s.id)} /> : view ? <>
          {active.id === 'overview' && <Overview view={view} onOpen={open} onLive={() => navigate('live-arena')} />}
          {active.id === 'live-arena' && <LiveArena view={view} alerts={recent} onOpen={open} onSelect={select} onBots={() => navigate('bots')} />}
          {active.id === 'investigation' && <Investigation view={view} transactionId={route.transaction} onOpen={open} onReview={tx => navigate('review', tx.id)} />}
          {active.id === 'review' && <ReviewCentre view={view} transactionId={route.transaction} onSelect={tx => navigate('review', tx.id)} onInvestigate={open} />}
          {active.id === 'bots' && <BotManagement view={view} />}{active.id === 'detection-engine' && <DetectionEngine view={view} />}
        </> : !id && latest.data ? operator ? <CreateSession api={api} run={run} busy={busy} onSelect={select} /> :
          <Empty title="No simulations to review" detail="An operator can create the first session." /> : <LoadState loading={!latest.error && !session.error && !accounts.error} />}
      </main></div>
      {notice && <div className="toast" role={notice.error ? 'alert' : 'status'}><span>{notice.text}</span><button aria-label="Dismiss notice" onClick={() => setNotice(undefined)}><X size={15} /></button></div>}
  </div>
}
