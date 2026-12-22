import { lazy, Suspense, useEffect, useState } from 'react'
import { ChevronDown, Heart, MapPin, Search, SearchX, Sparkles, Ticket, UserRound } from 'lucide-react'
import { Assistant, Recommendations } from './guide/Assistant'
import { Account, Complete } from './Account'
import { change, read, type Session, type Show } from './api'
import { defaults, facets, groupShows, matching, type Filters } from './catalog'
import { EventCard, Spotlight } from './Events'
import { MyBookings } from './booking/MyBookings'
import { Booking } from './booking/Booking'
import { Details } from './Details'
import { Toolbar } from './Filters'
import { Info } from './Info'
import { navigate, listen, path, route } from './navigation'
import './App.css'
import './Discovery.css'

const links = { about:'About', help:'Help & FAQ', refunds:'Refund policy', contact:'Contact', privacy:'Privacy', terms:'Terms' }
const Scanner = lazy(() => import('./tickets/Scanner').then(module => ({ default: module.Scanner })))

const Admin = lazy(() => import('./admin/Admin'))

function Skeleton({ cards = false }: { cards?: boolean }) {
  return <div role="status" aria-label="Loading" className="skeleton">{Array.from({length: cards ? 5 : 1},(_,i)=><i key={i} />)}</div>
}

function App() {
  const [revision, setRevision] = useState(0)
  const [session, setSession] = useState<Session>()
  const [cities, setCities] = useState<string[]>()
  const [failed, fail] = useState(false)
  useEffect(() => listen(() => setRevision(v => v + 1)), [])
  useEffect(() => {
    const controller = new AbortController()
    Promise.all([read<Session>('session', controller.signal), read<string[]>('cities', controller.signal)])
      .then(([sess, locations]) => {
        if (controller.signal.aborted) return
        setSession(sess)
        setCities(locations)
      }).catch(() => { if (!controller.signal.aborted) fail(true) })
    return () => controller.abort()
  }, [])
  if (location.pathname === '/admin') return <Suspense fallback={<Skeleton />}><Admin session={session} setSession={setSession} /></Suspense>
  return <Storefront key={revision} session={session} setSession={setSession} cachedCities={cities} failed={failed} />
}

function Storefront({session, setSession, cachedCities, failed}: {session?: Session; setSession:(s: Session)=>void; cachedCities?: string[]; failed:boolean}) {
  const [shows, setShows] = useState<Show[]>()
  const [error, setError] = useState('')
  const [filters, setFilters] = useState(route.filters)
  const [savedOnly, setSavedOnly] = useState(route.savedOnly)
  const [prompt, setPrompt] = useState<string>()
  const [account, setAccount] = useState(new URLSearchParams(location.search).has('signin'))
  const [saving, setSaving] = useState(false)
  const [pending, setPending] = useState('')
  const { city, slug } = route
  const gate = location.pathname === '/gate'
  const historyPage = location.pathname === '/bookings'
  const showList = shows ?? []
  const cities = cachedCities ?? [city]

  const page = location.pathname.slice(1)
  const info = !slug && page !== '' && !gate && !historyPage
  const discovery = !info && !gate && !historyPage
  const privateCheckout = !!new URLSearchParams(location.search).get('checkout')
  useEffect(() => {
    document.title = (historyPage ? 'My bookings' : gate ? 'Gate' : links[page as keyof typeof links] || 'Discover events') + ' | SeatRush'
    if (!discovery) return
    const ctrl = new AbortController()
    const params = new URLSearchParams({ city, slug })
    read<Show[]>('shows?' + params, ctrl.signal)
      .then(items => {
        if (ctrl.signal.aborted) return
        setShows(items)
        if (slug && items.length) document.title = items[0].title + ' in ' + city + ' | SeatRush'
      })
      .catch(() => { if (!ctrl.signal.aborted) setError('SeatRush is unavailable. Please check your connection.') })
    return () => ctrl.abort()
  }, [city, slug, discovery, page, historyPage, gate])

  function update(next: Filters, saved = savedOnly) {
    setFilters(next)
    setSavedOnly(saved)
    if (!slug && discovery) history.replaceState(null, '', path(city, next, saved))
  }

  async function refresh() {
    let user = await read<Session>('session')
    if (user.email && pending) {
      await change('saved/' + pending, user.csrf, 'PUT')
      user = await read<Session>('session')
    }
    setSession(user)
    if (!user.email) { update(filters, false); setPrompt(undefined) }
  }

  async function toggle(key: string) {
    if (!session?.email) { setPending(key); setAccount(true); return }
    if (saving) return
    setSaving(true)
    try {
      await change('saved/' + key, session.csrf, session.saved.includes(key) ? 'DELETE' : 'PUT')
      await refresh()
    } catch {
      setError('Unable to update saved events. Reload and sign in again.')
    } finally {
      setSaving(false)
    }
  }

  function seeSaved() {
    if (!session?.email) { setAccount(true); return }
    if (slug || !discovery) navigate(path(city, defaults, true))
    else update(defaults, !savedOnly)
  }

  const booking = new URLSearchParams(location.search).has('booking') && showList.find(s => s.id === route.selected)
  const visible = savedOnly && !slug ? showList.filter(s => session?.saved.includes(s.slug)) : showList
  const groups = groupShows(matching(visible, filters), filters.sort)
  const exploring = !savedOnly && !filters.q && filters.category === 'All'
    && !facets.some(k => filters[k]) && filters.sort === defaults.sort
  const curated = ['afterglow', 'orbit', 'derby'].flatMap(key => groups.filter(g => g.first.slug === key))
  const featured = exploring ? (curated.length ? curated : groups.slice(0, 3)) : []
  const link = (key: string) => path(city, filters, savedOnly, key)
  const back = path(city, route.filters, route.savedOnly)
  const save = (key: string) => ({ saved: !!session?.saved.includes(key), toggle: () => toggle(key) })

  return <>
    <header><div className="wrap bar">
      <a className="brand" href={path(city)}><img src="/favicon.svg" alt="" />Seat<span>Rush</span></a>
      <label className="search"><Search size={19} />
        <input id="event-search" name="q" type="search" aria-label="Search events" placeholder="Search or ask for a plan" maxLength={240}
          value={filters.q} onChange={e => update({ ...filters, q: e.target.value })}
          onKeyDown={e => {
            if (e.key === 'Enter' && !e.nativeEvent.isComposing) {
              e.preventDefault()
              setPrompt(e.currentTarget.value.trim())
            }
          }} />
        <button className="ask-launch" aria-label="Ask SeatRush" onClick={() => setPrompt(filters.q.trim())}>
          <Sparkles size={15} />Ask AI
        </button>
      </label>
      {discovery && <label className="city"><MapPin size={18} />{cities.includes(city) ? city : "Choose city"}<ChevronDown size={16} />
        <select id="city-select" name="city" aria-label="City" value={city} onChange={e => navigate(path(e.target.value, defaults, false, slug))}>
          {!cities.includes(city) && <option value={city}>Choose city</option>}
          {cities.map(c => <option key={c}>{c}</option>)}
        </select>
      </label>}
      <button className="saved" aria-label="Saved events" aria-pressed={savedOnly && !slug} onClick={seeSaved}>
        <Heart size={19} /><span>Saved</span>
      </button>
      <a className="saved tickets-nav" aria-label="My bookings" href={'/bookings?city=' + encodeURIComponent(city)}>
        <Ticket size={20} /><span>My bookings</span>
      </a>
      <button className="primary login" onClick={() => setAccount(true)}>
        {session?.email ? <><UserRound size={16} /> Account</> : 'Sign in'}
      </button>
    </div></header>
    <main className="wrap">
      {(failed || error) && <p role="alert">{error || 'Could not load your session.'} <button className="link" onClick={() => location.reload()}>Reload</button></p>}
      {!error && !failed && ((page==='reset'||page==='verify') && session ? <Complete session={session} reset={page==='reset'}/> : info ? <Info name={page} city={city} /> : !session || !cachedCities || (discovery && !shows)
        ? <Skeleton cards={discovery && !slug} /> : discovery && !cities.includes(city)
        ? <div className="empty"><h2>We’re not in {city} yet</h2><p>Explore another city</p>{cities.map(c => <a className="action" key={c} href={path(c)}>{c}</a>)}</div>
        : gate ? <Suspense fallback={<Skeleton />}>
          <Scanner key={session.email} session={session} signIn={() => setAccount(true)} />
        </Suspense> : historyPage ? <MyBookings key={session.email} session={session} signIn={() => setAccount(true)} /> : booking && privateCheckout && !session.email ? <div className="empty"><h2>Sign in to resume checkout</h2><p>Use the account that placed this hold.</p><button className="primary" onClick={() => setAccount(true)}>Sign in</button></div> : booking ? <Booking show={booking} session={session} signIn={() => setAccount(true)} /> : slug ? (showList.length ? <Details shows={showList} back={back} {...save(slug)} /> :
          <div className="empty"><h2>No upcoming shows in {city}</h2><a href={path(city)}>Browse other events</a></div>
        ) : <>
          {!!featured.length && <Spotlight featured={featured} link={link} />}
          {exploring && <Recommendations city={city} session={session} key={JSON.stringify([city, session.email, session.saved])} ask={() => setPrompt('')} />}
          <div className="heading">
            <h2>{savedOnly ? 'Saved events' : filters.q ? 'Search results' : 'Explore events'} in {city}</h2>
            <span aria-live="polite">{groups.length} {groups.length === 1 ? 'event' : 'events'}</span>
          </div>
          <Toolbar shows={visible} filters={filters} set={next => update(next)} />
          <div className="grid">
            {groups.map(g => <EventCard key={g.first.slug} listing={g} href={link(g.first.slug)} {...save(g.first.slug)} />)}
          </div>
          {!groups.length && <div className="empty"><SearchX />
            <p>{savedOnly && !visible.length ? 'No saved events here yet.' : 'No events match these filters.'}</p>
            {filters.q.trim() && <button className="primary" onClick={() => setPrompt(filters.q.trim())}><Sparkles size={16} />Try natural-language search</button>}
            <button className="link" onClick={() => update(defaults, false)}>Explore all events</button></div>}
        </>)}
      {session && <>
        {prompt !== undefined && <Assistant city={city} session={session} initial={prompt} title={slug ? showList[0]?.title : undefined}
          close={() => setPrompt(undefined)} />}
        {account && <Account session={session} close={() => { setPending(''); setAccount(false) }} refresh={refresh} />}
      </>}
    </main>
    <footer className="wrap"><nav>{Object.entries(links).map(([name,label]) => <a key={name} href={'/' + name}>{label}</a>)}</nav>
      SeatRush demo · Fictional events and sample occupancy · No real payments</footer>
  </>
}

export default App
