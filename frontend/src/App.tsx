import { lazy, Suspense, useEffect, useState } from 'react'
import { ChevronDown, Heart, MapPin, Search, SearchX, Sparkles, Ticket, UserRound } from 'lucide-react'
import { Assistant, Recommendations } from './guide/Assistant'
import { Account } from './Account'
import { change, read, type Session, type Show } from './api'
import { defaults, facets, groupShows, matching, type Filters } from './catalog'
import { EventCard, Spotlight } from './Events'
import { MyBookings } from './booking/MyBookings'
import { Booking } from './booking/Booking'
import { Details } from './Details'
import { Toolbar } from './Filters'
import { path, route } from './navigation'
import './App.css'
import './Discovery.css'

const Scanner = lazy(() => import('./tickets/Scanner').then(module => ({ default: module.Scanner })))

const Admin = lazy(() => import('./admin/Admin'))

function App() {
  return location.pathname === '/admin'
    ? <Suspense fallback={<p>Opening dashboard…</p>}><Admin /></Suspense>
    : <Storefront />
}

function Storefront() {
  const [data, setData] = useState<{ shows: Show[]; cities: string[] }>()
  const [session, setSession] = useState<Session>()
  const [error, setError] = useState('')
  const [filters, setFilters] = useState(route.filters)
  const [savedOnly, setSavedOnly] = useState(route.savedOnly)
  const [prompt, setPrompt] = useState<string>()
  const [account, setAccount] = useState(false)
  const [saving, setSaving] = useState(false)
  const [pending, setPending] = useState('')
  const { city, slug } = route
  const gate = location.pathname === '/gate'
  const historyPage = location.pathname === '/bookings'
  const shows = data?.shows ?? []
  const cities = data?.cities ?? [city]

  useEffect(() => {
    let active = true
    const params = new URLSearchParams({ city, slug })
    Promise.all([read<Show[]>('shows?' + params), read<Session>('session'), read<string[]>('cities')])
      .then(([items, user, locations]) => {
        if (!active) return
        setData({ shows: items, cities: locations })
        setSession(user)
        if (slug && items.length) document.title = items[0].title + ' in ' + city + ' | SeatRush'
      })
      .catch(() => { if (active) setError('SeatRush is unavailable. Please check your connection.') })
    return () => { active = false }
  }, [city, slug])

  function update(next: Filters, saved = savedOnly) {
    setFilters(next)
    setSavedOnly(saved)
    if (!slug && !historyPage && !gate) history.replaceState(null, '', path(city, next, saved))
  }

  async function refresh() {
    let user = await read<Session>('session')
    if (user.email && pending) {
      await change('saved/' + pending, user.csrf, 'PUT')
      user = await read<Session>('session')
    }
    setSession(user)
    if (!user.email) update(filters, false)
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
    if (slug || historyPage || gate) location.assign(path(city, defaults, true))
    else update(defaults, !savedOnly)
  }

  const booking = new URLSearchParams(location.search).has('booking') && shows.find(s => s.id === route.selected)
  const visible = savedOnly && !slug ? shows.filter(s => session?.saved.includes(s.slug)) : shows
  const groups = groupShows(matching(visible, filters), filters.sort)
  const exploring = !savedOnly && !filters.q && filters.category === 'All'
    && !facets.some(k => filters[k]) && filters.sort === defaults.sort
  const featured = exploring ? ['afterglow', 'orbit', 'derby'].flatMap(key =>
    groups.filter(g => g.first.slug === key)) : []
  const link = (key: string) => path(city, filters, savedOnly, key)
  const back = path(city, route.filters, route.savedOnly)
  const save = (key: string) => ({ saved: !!session?.saved.includes(key), toggle: () => toggle(key) })

  return <>
    <header><div className="wrap bar">
      <a className="brand" href={path(city)}><img src="/favicon.svg" alt="" />Seat<span>Rush</span></a>
      <label className="search"><Search size={19} />
        <input type="search" aria-label="Search events" placeholder="Search or ask for a plan" maxLength={240}
          value={filters.q} onChange={e => update({ ...filters, q: e.target.value })}
          onKeyDown={e => {
            if (e.key === 'Enter' && !e.nativeEvent.isComposing) {
              e.preventDefault()
              setPrompt(e.currentTarget.value.trim())
            }
          }} />
        <button className="ask-launch" aria-label="Ask SeatRush" disabled={!session} onClick={() => setPrompt(filters.q.trim())}>
          <Sparkles size={15} />Ask AI
        </button>
      </label>
      <label className="city"><MapPin size={18} />{city}<ChevronDown size={16} />
        <select aria-label="City" value={city} onChange={e => location.assign(path(e.target.value, defaults, false, slug))}>
          {!cities.includes(city) && <option disabled>{city}</option>}
          {cities.map(c => <option key={c}>{c}</option>)}
        </select>
      </label>
      <button className="saved" disabled={!session} aria-label="Saved events" aria-pressed={savedOnly && !slug} onClick={seeSaved}>
        <Heart size={19} /><span>Saved</span>
      </button>
      <a className="saved tickets-nav" aria-label="My bookings" href={'/bookings?city=' + encodeURIComponent(city)}>
        <Ticket size={20} /><span>My bookings</span>
      </a>
      <button className="primary login" disabled={!session} onClick={() => setAccount(true)}>
        {session?.email ? <><UserRound size={16} /> Account</> : 'Sign in'}
      </button>
    </div></header>
    <main className="wrap">
      {error && <p role="alert">{error} <button className="link" onClick={() => location.reload()}>Reload</button></p>}
      {!session && !error && <p role="status">Loading events…</p>}
      {session && <>
        {gate ? <Suspense fallback={<p>Loading scanner…</p>}>
          <Scanner key={session.email} session={session} signIn={() => setAccount(true)} />
        </Suspense> : historyPage ? <MyBookings key={session.email} session={session} signIn={() => setAccount(true)} /> : booking ? <Booking show={booking} session={session} signIn={() => setAccount(true)} /> : slug ? (shows.length ? <Details shows={shows} back={back} {...save(slug)} /> :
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
        </>}
        {prompt !== undefined && <Assistant city={city} session={session} initial={prompt} title={slug ? shows[0]?.title : undefined}
          close={() => setPrompt(undefined)} />}
        {account && <Account session={session} close={() => { setPending(''); setAccount(false) }} refresh={refresh} />}
      </>}
    </main>
    <footer className="wrap">SeatRush demo · Fictional events and venues · No real payments · <a className="manage-link" href="/gate">Staff scanner</a> · <a href="/admin" className="manage-link">Admin</a></footer>
  </>
}

export default App
