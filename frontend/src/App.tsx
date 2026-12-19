import { useEffect, useRef, useState } from 'react'
import { Activity, Bell, Bot, ChevronRight, CircleCheck, CircleDot, ClipboardCheck, FlaskConical, History, Menu, Radar, RefreshCw, SlidersHorizontal, X } from 'lucide-react'
import { ArenaApi, errorMessage, useData, type Action, type SessionView } from '@/api'
import { AlertItem, Empty, LoadState } from '@/components/dashboard'
import { Button } from '@/components/ui/button'
import { BotManagement, DetectionEngine } from '@/pages/configuration'
import { CreateSession, SimulationCenter } from '@/pages/history'
import { LiveArena } from '@/pages/live-arena'
import { Investigation, ReviewCentre } from '@/pages/operations'
import { title, type Account, type Report, type Session, type SessionPage, type Transaction, type TransferPage } from '@/simulation'

const liveArenaPage = { id: 'live-arena', name: 'Live Fraud Arena', icon: Activity }
const navigation = [
  { group: 'ADMINISTRATION', items: [
    { id: 'history', name: 'Simulation Center', icon: History },
    { id: 'bots', name: 'Bot management', icon: Bot },
    { id: 'detection-engine', name: 'Detection engine', icon: SlidersHorizontal },
  ] },
  { group: 'WORKSPACE', items: [
    liveArenaPage,
    { id: 'investigation', name: 'Fraud investigation', icon: Radar },
    { id: 'review', name: 'Review centre', icon: ClipboardCheck },
  ] },
]
const pages = navigation.flatMap(group => group.items)
const api = new ArenaApi()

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
  const [route, setRoute] = useState(readRoute)
  const [revision, refresh] = useState(0)
  const [busy, setBusy] = useState(false)
  const running = useRef(false)
  const [notice, setNotice] = useState<{ text: string; error?: boolean }>()
  const [menu, setMenu] = useState(false)
  const drawer = useRef<HTMLElement>(null)
  const menuButton = useRef<HTMLButtonElement>(null)
  const drawerWasOpen = useRef(false)
  const [alertsOpen, setAlertsOpen] = useState(false)
  const [removedSession, setRemovedSession] = useState<string>()
  const active = pages.find(page => page.id === route.page) ?? liveArenaPage
  const latest = useData<SessionPage>(api, route.session ? null : '/simulations?size=1', revision, 10000)
  const id = route.session ?? latest.data?.simulations.find(s => s.id !== removedSession)?.id
  const base = id ? '/simulations/' + encodeURIComponent(id) : null
  const session = useData<Session>(api, base, revision, 5000)
  const accounts = useData<Account[]>(api, base && base + '/accounts', revision,
    active.id === 'investigation' || active.id === 'review' ? 5000 : 0)
  const report = useData<Report>(api, base && base + '/report', revision, 5000)
  const alerts = useData<TransferPage>(api, base && (active.id === 'live-arena' || alertsOpen)
    ? base + '/transfers?flagged=true&size=4' : null, revision, 5000)
  const pendingCount = report.data?.overall.pendingChallenges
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
    if (!menu) {
      if (drawerWasOpen.current) menuButton.current?.focus({ preventScroll: true })
      drawerWasOpen.current = false
      return
    }
    drawerWasOpen.current = true
    drawer.current?.querySelector<HTMLButtonElement>('button')?.focus()
    const viewport = window.matchMedia('(max-width: 900px)')
    const previousOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    function onResize(event: MediaQueryListEvent) { if (!event.matches) setMenu(false) }
    viewport.addEventListener('change', onResize)
    return () => {
      viewport.removeEventListener('change', onResize)
      document.body.style.overflow = previousOverflow
    }
  }, [menu])
  useEffect(() => {
    if (route.page === 'overview' || (id && !route.session)) {
      window.history.replaceState(null, '', href(active.id, id, route.transaction))
      setRoute(readRoute())
    }
  }, [id, active.id, route.page, route.session, route.transaction])
  useEffect(() => { window.scrollTo(0, 0) }, [active.id, route.transaction, id])
  useEffect(() => {
    if (!notice || notice.error) return
    const timer = window.setTimeout(() => setNotice(undefined), 3500)
    return () => window.clearTimeout(timer)
  }, [notice])
  const navigate = (page: string, transaction?: number, chosen = id) => { window.location.hash = href(page, chosen, transaction); setAlertsOpen(false); setMenu(false) }
  const open = (tx: Transaction) => navigate(tx.fraudDecision.outcome === 'CHALLENGE' ? 'investigation' : 'review', tx.id)
  const select = (s: Session) => navigate('live-arena', undefined, s.id)
  const onDeleted = (removed: string) => {
    setRemovedSession(removed)
    const selected = readRoute().session ?? id
    if (removed !== selected) return
    window.history.replaceState(null, '', href('history'))
    setRoute(readRoute())
  }
  const view: SessionView | undefined = session.data && accounts.data ? {
    api, session: session.data, accounts: accounts.data, report: report.data, revision, run, busy,
  } : undefined
  return <div className="app-shell"><a className="skip-link" href="#main-content" inert={menu} onClick={e => { e.preventDefault(); document.getElementById('main-content')?.focus() }}>Skip to content</a>
    {menu && <div className="nav-scrim" aria-hidden="true" onClick={() => setMenu(false)} />}
    <aside ref={drawer} id="app-navigation" className={'sidebar' + (menu ? ' sidebar-open' : '')}
      role={menu ? 'dialog' : undefined} aria-modal={menu || undefined} aria-label={menu ? 'Workspace navigation' : undefined}
      onKeyDown={e => {
        if (!menu || e.key !== 'Tab') return
        const items = e.currentTarget.querySelectorAll<HTMLElement>('button, a[href]')
        const first = items[0], last = items[items.length - 1]
        if ((e.shiftKey && e.target === first) || (!e.shiftKey && e.target === last)) {
          e.preventDefault()
          const next = e.shiftKey ? last : first
          next.focus()
        }
      }}>
      <div className="sidebar-heading"><a className="brand" href={href('live-arena', id)} onClick={() => setMenu(false)}>
        <img src="/arena-icon.svg" alt="" width="40" height="40" /><span><strong>Fraud <span>Arena</span></strong><small>Analyst workspace</small></span></a>
        {menu && <Button variant="ghost" size="icon" className="drawer-close" aria-label="Close navigation" onClick={() => setMenu(false)}><X size={18} /></Button>}
      </div>
      <nav aria-label="Main navigation">{navigation.map(group => <div className="nav-group" key={group.group}><p>{group.group}</p>
        {group.items.map(({ id: page, name, icon: Icon }) => <a key={page} className="nav-item" aria-current={active.id === page ? 'page' : undefined} href={href(page, id)} onClick={() => setMenu(false)}>
          <Icon size={19} /><span>{name}</span>{page === 'investigation' && !!pendingCount && <span className="nav-count">{pendingCount}</span>}</a>)}</div>)}</nav>
      <div className="sidebar-footer"><div className="workspace-context"><FlaskConical size={21} className="context-icon" /><span><strong>{session.data?.name ?? 'Simulation workspace'}</strong>
        {session.data && <small>{'Tick ' + session.data.currentTick + ' of ' + session.data.maxTicks}</small>}</span></div></div></aside>
    <div className="workspace" inert={menu}><header className="topbar"><div className="topbar-left"><Button ref={menuButton} variant="ghost" size="icon" className="mobile-menu" aria-label="Open navigation"
      aria-controls="app-navigation" aria-expanded={menu} onClick={() => setMenu(!menu)}><Menu size={20} /></Button>
      <div className="breadcrumb"><span>Workspace</span><ChevronRight size={13} /><strong>{active.name}</strong></div></div>
      <div className="topbar-right">{session.data && <button className="stream-badge" data-status={session.data.status}
        aria-label={'Open Live Fraud Arena. Session status: ' + title(session.data.status)}
        onClick={() => navigate('live-arena')}>{session.data.status === 'COMPLETED' ? <CircleCheck size={15} /> : <CircleDot size={15} />}
        <span>{title(session.data.status)}</span></button>}
        <Button size="icon" variant="ghost" aria-label="Refresh data" onClick={() => refresh(i => i + 1)}><RefreshCw size={16} /></Button>
        <div className="notifications"><Button variant="ghost" size="icon" aria-label="Fraud notifications" aria-expanded={alertsOpen} onClick={() => setAlertsOpen(!alertsOpen)}><Bell size={18} /></Button>
          {alertsOpen && <div className="notification-popover"><strong>Recent fraud alerts</strong><LoadState error={alerts.error} loading={!!id && !alerts.data} />
            {recent.map(tx => <AlertItem key={tx.id} accounts={accounts.data ?? []} tx={tx} onOpen={() => open(tx)} />)}
            {(!id || alerts.data) && !recent.length && <Empty title="No fraud alerts" />}</div>}</div>
      </div></header>
      <main tabIndex={-1} id="main-content" className="page-content" key={id ?? 'empty'}>
        <LoadState error={latest.error || session.error || accounts.error || report.error} />
        {active.id === 'history' ? <SimulationCenter api={api} run={run} busy={busy} revision={revision} onSelect={select}
          onInvestigate={s => navigate('investigation', undefined, s.id)} onDeleted={onDeleted} /> : view ? <>
          {active.id === 'live-arena' && <LiveArena view={view} alerts={alerts} onOpen={open} onSelect={select} onBots={() => navigate('bots')} />}
          {active.id === 'investigation' && <Investigation key={view.session.id} view={view} transactionId={route.transaction}
            onSelect={open} onClose={() => navigate('investigation')} onReview={(tx, replace) => {
              if (replace) window.location.replace(href('review', id, tx.id))
              else navigate('review', tx.id)
            }} />}
          {active.id === 'review' && <ReviewCentre key={view.session.id} view={view} transactionId={route.transaction}
            onSelect={tx => navigate('review', tx.id)} onClose={() => navigate('review')} onInvestigate={open} />}
          {active.id === 'bots' && <BotManagement view={view} />}{active.id === 'detection-engine' && <DetectionEngine view={view} />}
        </> : !id && latest.data ? <CreateSession api={api} run={run} busy={busy} onSelect={select} /> :
          <LoadState loading={!latest.error && !session.error && !accounts.error} />}
      </main></div>
      {notice && <div className="toast" inert={menu} role={notice.error ? 'alert' : 'status'}><span>{notice.text}</span><button aria-label="Dismiss notice" onClick={() => setNotice(undefined)}><X size={15} /></button></div>}
  </div>
}
