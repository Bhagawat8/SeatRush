import { useCallback, useEffect, useRef, useState } from 'react'
import { Clock3, Cpu, ShieldAlert, Activity as Pulse, ArrowUpRight, CalendarDays, ChartNoAxesCombined, LayoutGrid, LockKeyhole, Plus, RefreshCw, ShieldCheck } from 'lucide-react'
import { Account } from '../Account'
import { change, read, type Session } from '../api'
import { time, unique } from '../catalog'
import { Activity, Income, Metrics, Occupancy } from './Analytics'
import { Events } from './Events'
import { calendar, rows, type Save, type Snapshot } from './model'
import './Admin.css'

const pages = { Overview: LayoutGrid, Events: CalendarDays, Revenue: ChartNoAxesCombined, Occupancy: Pulse }
type Page = keyof typeof pages
const brand = <a href="/" className="brand"><img src="/favicon.svg" alt="" />Seat<span>Rush</span></a>

function ServicePanel({ service }: Required<Pick<Snapshot, 'service'>>) {
  const minutes = Math.floor(service.uptimeSeconds / 60)
  return <section aria-label="Service health">
    <div className="ops-line"><h2>Service health</h2><small>Since restart · {Math.floor(minutes / 60)}h {minutes % 60}m online</small></div>
    <div className="ops-metrics">
      <div className="ops-card"><div><Pulse />API requests</div><strong>{service.requests.toLocaleString('en-IN')}</strong><small>Excludes live streams</small></div>
      <div className="ops-card"><div><Clock3 />Response time</div><strong>{service.meanMillis} ms</strong><small>Mean per request</small></div>
      <div className="ops-card"><div><ShieldAlert />Server errors</div><strong>{service.errors}</strong><small>{service.limited} rate limited separately</small></div>
      <div className="ops-card"><div><Cpu />Java heap</div><strong>{service.heapUsedMb} MiB</strong><small>Of {service.heapMaxMb} MiB available</small></div>
    </div>
  </section>
}

function Console({ data, save, lock, refresh, stale, busy }: {
  data: Snapshot; save: Save; lock: () => void; refresh: () => void; stale: boolean; busy: boolean
}) {
  const [page, navigate] = useState<Page>('Overview')
  const [city, setCity] = useState('')
  const [range, setRange] = useState(7)
  const [mode, setMode] = useState('')
  const [event, setEvent] = useState('')
  const [creating, create] = useState(false)
  const days = calendar(data.today, range)
  const cash = data.cash.filter(c => c.day >= days[0] && c.day <= data.today && (!city || c.city === city)
    && (page !== 'Revenue' || ((!mode || c.mode === mode) && (!event || c.slug === event))))
  const all = rows(data)
  const shows = all.filter(s => s.event.visibility === 'LIVE' && (!city || city === s.venue.city))
    .sort((a, b) => (b.held + b.sold) - (a.held + a.sold) || a.startsAt.localeCompare(b.startsAt))
  const revenue = page === 'Revenue'
  const overview = page === 'Overview'
  const events = page === 'Events'

  return <div className="ops-layout">
    <aside className="ops-side">
      {brand}
      <small>Administration</small>
      <nav>{(Object.keys(pages) as Page[]).map(label => {
        const Icon = pages[label]
        return <button key={label} aria-current={page === label ? 'page' : undefined}
          onClick={() => navigate(label)}><Icon size={18} />{label}</button>
      })}</nav>
      <a href="/" className="ops-site" target="_blank" rel="noreferrer">Open SeatRush <ArrowUpRight size={16} /></a>
      <button className="ops-lock" onClick={lock}><LockKeyhole size={16} />Lock admin</button>
    </aside>
    <main>
      <div className="ops-line ops-head">
        <div><small>SeatRush / Admin</small><h1>{events ? 'Event management' : page}</h1></div>
        <div className="ops-tools">
          <button className={'ops-refresh' + (stale ? ' stale' : '')} aria-label="Refresh dashboard" disabled={busy} onClick={refresh}>
            <i />{stale ? 'Offline' : 'Live'} · {time({ startsAt: data.asOf })} IST <RefreshCw size={14} /></button>
          <button className="primary" onClick={() => { navigate('Events'); create(true) }}><Plus size={16} />New event</button>
        </div>
      </div>
      {stale && <p role="alert">Updates paused. Showing the last snapshot. Retrying automatically.</p>}
      {events ? <Events data={data} slots={all} save={save} creating={creating} stop={() => create(false)} /> : <>
        <div className="ops-tools ops-filters">
          <select value={city} aria-label="Reporting city" onChange={e => setCity(e.target.value)}>
            <option value="">All cities</option>{unique(data.venues.map(v => v.city)).map(v => <option key={v}>{v}</option>)}
          </select>
          {revenue && <select aria-label="Reporting event" value={event} onChange={e => setEvent(e.target.value)}>
            <option value="">All events</option>
            {data.events.map(e => <option key={e.slug} value={e.slug}>{e.title}</option>)}</select>}
          {revenue && <select aria-label="Payment source" value={mode} onChange={e => setMode(e.target.value)}>
            <option value="">All test payments</option><option value="LOCAL">Local simulator</option>
            <option value="RAZORPAY_TEST">Razorpay test</option></select>}
          {(revenue || overview) && <select value={range} aria-label="Revenue period" onChange={e => setRange(Number(e.target.value))}>
            {[7, 14, 30].map(n => <option key={n} value={n}>Revenue · Last {n} days</option>)}</select>}
          <small>{revenue ? 'India time · Test payments' : 'Upcoming and active shows · Updates every 4 seconds'}</small>
        </div>
        {overview && <Metrics cash={cash} shows={shows} finance={false} />}
        {revenue && <Metrics cash={cash} shows={shows} finance />}
        {(overview || revenue) && <div className={overview ? 'ops-panels' : 'ops-stack'}>
          <Income cash={cash} days={days} events={data.events} full={revenue} expand={() => navigate('Revenue')} />
          {overview && <Activity shows={shows} />}
        </div>}
        {!revenue && <Occupancy key={page + city} compact={overview} shows={shows} expand={() => navigate('Occupancy')} />}
        {overview && data.service && <ServicePanel service={data.service} />}
      </>}
    </main>
  </div>
}

export default function Admin({session,setSession}:{session?:Session;setSession:(s:Session)=>void}) {
  const [account, setAccount] = useState(false)
  const [error, setError] = useState('')
  const [data, setData] = useState<Snapshot>()
  const [busy, setBusy] = useState(false)
  const unlocked = useRef(false)
  const version = useRef(0)

  async function login() {
    const current = await read<Session>('session')
    setSession(current)
    setError('')
  }
  useEffect(() => {
    document.title = 'Admin | SeatRush'
  }, [])

  const lock = useCallback(() => {
    unlocked.current = false
    version.current++
    setData(undefined)
    setBusy(false)
    setError('')
  }, [])

  const refresh = useCallback(async () => {
    if (!unlocked.current) return
    const ticket = ++version.current
    setBusy(true)
    try {
      const response = await fetch('/api/admin/overview', {
        cache: 'no-store', signal: AbortSignal.timeout(9000),
      })
      if (version.current !== ticket) return
      if (response.status === 401 || response.status === 403) {
        lock()
        if (response.status === 401) location.reload()
        setError(response.status === 401 ? 'Session expired. Reload to sign in.' : 'Access denied. Staff account required.')
        return
      }
      if (!response.ok) throw new Error()
      const result: Snapshot = await response.json()
      if (version.current === ticket) { setData(result); setError('') }
    } catch {
      if (version.current === ticket) setError('Dashboard unavailable. Check your connection.')
    } finally {
      if (version.current === ticket) setBusy(false)
    }
  }, [lock])

  useEffect(() => {
    if (!data) return
    const update = () => { if (document.visibilityState === 'visible' && !busy) void refresh() }
    const timer = setInterval(update, 4000)
    document.addEventListener('visibilitychange', update)
    window.addEventListener('pagehide', lock)
    return () => {
      clearInterval(timer)
      document.removeEventListener('visibilitychange', update)
      window.removeEventListener('pagehide', lock)
    }
  }, [data, busy, refresh, lock])

  const save: Save = async (path, method, body) => {
    const response = await fetch('/api/admin/' + path, {
      method, headers: { 'X-CSRF-TOKEN': session!.csrf, ...(body instanceof FormData ? {} : {'Content-Type':'application/json'}) },
      body: body instanceof FormData ? body : body && JSON.stringify(body), signal: AbortSignal.timeout(15000),
    })
    if (response.status === 401 || response.status === 403) { lock(); throw new Error('Sign in again.') }
    if (response.status === 409) {
      void refresh()
      throw new Error((await response.json()).message)
    }
    if (!response.ok && path==='covers') throw new Error('Choose a PNG or JPEG up to 2 MB and 4 megapixels.')
    if (!response.ok) throw new Error('Check the fields and use a future showtime in India.')
    const change = await response.json()
    await refresh()
    return change.slug
  }

  return <div className="ops">
    {data ? <Console data={data} save={save} refresh={refresh} stale={!!error} lock={async () => { lock(); await change('logout',session!.csrf,'POST'); sessionStorage.removeItem('passes'); location.reload() }} busy={busy} /> :
      <div className="ops-entry">
        {brand}
        <form className="ops-card" onSubmit={e => {
          e.preventDefault()
          unlocked.current = true
          void refresh()
          e.currentTarget.reset()
        }}>
          <ShieldCheck size={36} /><h1>Admin access</h1>
          <p>Manage events, review revenue and track entry across venues.</p>
          {!session?.email ? <button type="button" className="primary" disabled={!session} onClick={() => setAccount(true)}>Sign in to continue</button> :
            !['ADMIN','ORGANIZER'].includes(session.role) ? <p role="alert">Organizer or admin access required.</p> : <>
              <button className="primary" disabled={busy}>{busy ? 'Checking…' : 'Open dashboard'}</button></>}
          {error && <p role="alert">{error}</p>}
        </form>
        <a href="/">Back to SeatRush</a>
        {account && session && <Account session={session} refresh={login} close={() => setAccount(false)} />}
      </div>}
  </div>
}
