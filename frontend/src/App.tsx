import { useEffect, useRef, useState } from 'react'
import { Activity, Bell, Bot, Check, ChevronRight, CircleDot, ClipboardCheck, FlaskConical, History, LayoutDashboard, Menu, Radar, SlidersHorizontal, X } from 'lucide-react'
import { AlertItem, Badge, Empty } from '@/components/dashboard'
import { Button } from '@/components/ui/button'
import { BotManagement, DetectionEngine } from '@/pages/configuration'
import { SimulationHistory } from '@/pages/history'
import { Investigation, LiveArena, ReviewCentre } from '@/pages/operations'
import { Overview } from '@/pages/overview'
import { addTransaction, loadWorkspace, saveWorkspace, type Transaction, type Workspace } from '@/simulation'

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
  const [path, query = ''] = window.location.hash.replace(/^#\/?/, '').split('?')
  const params = new URLSearchParams(query)
  return { page: pages.find(page => page.id === path)?.id ?? 'overview', transactionId: params.get('transaction') ?? undefined }
}

export function App() {
  const [workspace, setWorkspace] = useState(loadWorkspace)
  const [route, setRoute] = useState(readRoute)
  const [menuOpen, setMenuOpen] = useState(false)
  const [alertsOpen, setAlertsOpen] = useState(false)
  const [notice, setNotice] = useState('')
  const notifications = useRef<HTMLDivElement>(null)
  const main = useRef<HTMLElement>(null)
  const firstRoute = useRef(true)

  useEffect(() => {
    const sync = () => {
      setRoute(readRoute())
      setMenuOpen(false)
      setAlertsOpen(false)
    }
    window.addEventListener('hashchange', sync)
    return () => window.removeEventListener('hashchange', sync)
  }, [])
  useEffect(() => {
    if (firstRoute.current) {
      firstRoute.current = false
      return
    }
    window.scrollTo(0, 0)
    main.current?.querySelector('h1')?.focus({ preventScroll: true })
  }, [route.page, route.transactionId])
  useEffect(() => {
    if (!menuOpen && !alertsOpen) return
    function closeOnEscape(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        setMenuOpen(false)
        setAlertsOpen(false)
      }
    }
    function closeOnOutside(event: PointerEvent) {
      if (!notifications.current?.contains(event.target as Node)) setAlertsOpen(false)
    }
    window.addEventListener('keydown', closeOnEscape)
    window.addEventListener('pointerdown', closeOnOutside)
    return () => {
      window.removeEventListener('keydown', closeOnEscape)
      window.removeEventListener('pointerdown', closeOnOutside)
    }
  }, [menuOpen, alertsOpen])
  useEffect(() => saveWorkspace(workspace), [workspace])
  useEffect(() => {
    if (workspace.status !== 'Running') return
    const stream = new EventTarget()
    const onTransfer = () => {
      const timestamp = Date.now()
      setWorkspace(current => current.status === 'Running' ? addTransaction(current, timestamp) : current)
    }
    stream.addEventListener('transfer', onTransfer)
    const timer = window.setInterval(() => stream.dispatchEvent(new Event('transfer')), workspace.cadence)
    return () => {
      window.clearInterval(timer)
      stream.removeEventListener('transfer', onTransfer)
    }
  }, [workspace.status, workspace.cadence])
  useEffect(() => {
    if (!notice) return
    const timer = window.setTimeout(() => setNotice(''), 3500)
    return () => window.clearTimeout(timer)
  }, [notice])

  const active = pages.find(page => page.id === route.page) ?? pages[0]
  const pending = [workspace.session, ...workspace.history.filter(session => session.id !== workspace.session.id)]
    .reduce((total, session) => total + session.transactions.filter(tx => tx.decision === 'CHALLENGE' && !tx.review).length, 0)
  const alerts = workspace.session.transactions.filter(tx => tx.decision !== 'ALLOW').slice(-4).reverse()
  const streaming = workspace.status === 'Running' && workspace.bots.some(bot => bot.enabled)

  function navigate(page: string, transaction?: string) {
    const hash = '#/' + page + (transaction ? '?transaction=' + encodeURIComponent(transaction) : '')
    if (window.location.hash !== hash) window.location.hash = hash
    setMenuOpen(false)
    setAlertsOpen(false)
  }
  const onOpen = (tx: Transaction) => navigate('investigation', tx.id)
  function changeStatus(status: Workspace['status']) {
    const timestamp = Date.now()
    setWorkspace(current => {
      if (status === 'Ended' && current.status !== 'Ended') {
        const session = { ...current.session, ended: timestamp }
        return { ...current, status, session, history: [session, ...current.history] }
      }
      if (status === 'Running' && current.status === 'Ended') {
        const nextNumber = Number(current.session.id.split('-')[1]) + 1
        const session = { id: 'SIM-' + nextNumber, name: 'Simulation ' + nextNumber, started: timestamp, transactions: [] }
        return { ...current, status, session }
      }
      return { ...current, status }
    })
    setNotice(status === 'Ended' ? 'Session saved to simulation history.' : status === 'Paused' ? 'Simulation paused.' : 'Simulation running.')
  }

  function reviewUpdate(tx: Transaction, change: Partial<Pick<Transaction, 'review' | 'verification'>>) {
    setWorkspace(current => {
      const update = (session: Workspace['session']) => {
        if (!session.transactions.some(candidate => candidate.id === tx.id)) return session
        return { ...session, transactions: session.transactions.map(candidate => candidate.id === tx.id && !candidate.review ? { ...candidate, ...change } : candidate) }
      }
      return { ...current, session: update(current.session), history: current.history.map(update) }
    })
    if (change.review) setNotice('Transaction ' + change.review.outcome.toLowerCase() + '.')
  }

  return <div className="app-shell">
    <a className="skip-link" href="#main-content" onClick={event => { event.preventDefault(); main.current?.focus() }}>Skip to content</a>
    {menuOpen && <button className="nav-scrim" onClick={() => setMenuOpen(false)} aria-label="Close navigation" />}
    <aside id="app-navigation" className={'sidebar' + (menuOpen ? ' sidebar-open' : '')}>
      <a className="brand" href="#/overview" onClick={() => setMenuOpen(false)}>
        <img src="/arena-icon.svg" alt="" width="40" height="40" /><span><strong>Fraud Arena</strong><small>Analyst workspace</small></span>
      </a>
      <nav aria-label="Main navigation">
        {navigation.map(group => <div className="nav-group" key={group.group}><p>{group.group}</p>
          {group.items.map(({ id, name, icon: Icon }) => <a key={id} href={'#/' + id} aria-current={id === route.page ? 'page' : undefined}
            onClick={() => setMenuOpen(false)} className="nav-item">
            <Icon size={17} /><span>{name}</span>{id === 'review' && pending > 0 && <span className="nav-count">{pending}</span>}
          </a>)}
        </div>)}
      </nav>
      <div className="sidebar-footer"><div className="workspace-context">
        <div className="context-icon"><FlaskConical size={16} /></div>
        <span><strong>Simulation mode</strong><small>Local demo data</small></span>
      </div></div>
    </aside>
    <div className="workspace">
      <header className="topbar">
        <div className="topbar-left"><Button variant="ghost" size="icon" className="mobile-menu" aria-label="Open navigation" aria-controls="app-navigation" aria-expanded={menuOpen}
          onClick={() => setMenuOpen(!menuOpen)}><Menu size={21} /></Button>
          <div className="breadcrumb"><span>Workspace</span><ChevronRight size={13} /><strong>{active.name}</strong></div>
        </div>
        <div className="topbar-right">
          <button className={'stream-badge ' + (streaming ? 'is-live' : '')} aria-label="Open live arena status" onClick={() => navigate('live-arena')}><CircleDot size={14} />
            <span>{streaming ? 'Live simulation' : workspace.status === 'Ended' ? 'Session ended' : workspace.status === 'Paused' ? 'Simulation paused' : 'No active bots'}</span>
          </button>
          <div ref={notifications} className="notifications">
            <Button variant="ghost" size="icon" className="notifications-button" aria-label="Fraud notifications" aria-expanded={alertsOpen}
              onClick={() => setAlertsOpen(!alertsOpen)}><Bell size={19} />{alerts.length > 0 && <i />}</Button>
            {alertsOpen && <div className="notification-popover">
              <div className="popover-heading"><strong>Fraud notifications</strong><Badge tone="amber">{alerts.length} recent</Badge></div>
              {alerts.length ? alerts.map(tx => <AlertItem tx={tx} key={tx.id} onOpen={() => onOpen(tx)} />) : <Empty title="No fraud alerts" />}
              <Button variant="ghost" onClick={() => navigate('live-arena')}>Open live arena <ChevronRight size={15} /></Button>
            </div>}
          </div>
          <div className="profile"><span className="profile-avatar">AM</span><span className="profile-label"><strong>Alex Morgan</strong><small>Fraud analyst · Admin</small></span></div>
        </div>
      </header>
      <main className="page-content" id="main-content" ref={main} tabIndex={-1}>
        {route.page === 'overview' && <Overview workspace={workspace} onOpen={onOpen} onLive={() => navigate('live-arena')} />}
        {route.page === 'live-arena' && <LiveArena workspace={workspace} onOpen={onOpen} onStatus={changeStatus}
          onCadence={cadence => setWorkspace(current => ({ ...current, cadence }))}
          onGenerate={() => { const now = Date.now(); setWorkspace(current => addTransaction(current, now)) }}
          onManageBots={() => navigate('bots')} />}
        {route.page === 'investigation' && <Investigation workspace={workspace} transactionId={route.transactionId} onOpen={onOpen} onReview={tx => navigate('review', tx.id)} />}
        {route.page === 'review' && <ReviewCentre workspace={workspace} transactionId={route.transactionId} onUpdate={reviewUpdate} onInvestigate={onOpen} />}
        {route.page === 'bots' && <BotManagement workspace={workspace} onChange={bot => setWorkspace(current => ({ ...current, bots: current.bots.map(item => item.id === bot.id ? bot : item) }))} />}
        {route.page === 'detection-engine' && <DetectionEngine workspace={workspace} onSave={(rules, thresholds) => {
          setWorkspace(current => ({ ...current, rules, thresholds }))
          setNotice('Detection settings saved.')
        }} />}
        {route.page === 'history' && <SimulationHistory history={workspace.history} onInvestigate={id => {
          const sample = workspace.history.find(session => session.id === id)?.transactions.at(-1)
          if (sample) onOpen(sample)
          else navigate('investigation')
        }} />}
      </main>
    </div>
    {notice && <div className="toast" role="status"><Check size={17} /><span>{notice}</span><button aria-label="Dismiss notification" onClick={() => setNotice('')}><X size={15} /></button></div>}
  </div>
}
