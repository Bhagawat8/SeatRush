import { useEffect, useState } from 'react'
import { ChevronDown, Clapperboard, Drama, Heart, LayoutGrid, MapPin, Mic, Music, Palette, Search, UserRound, Volleyball } from 'lucide-react'
import { Account } from './Account'
import { change, read, type Session, type Show } from './api'
import { Details, EventCard, Spotlight } from './Events'
import './App.css'

const filters = { All: LayoutGrid, Movies: Clapperboard, Concerts: Music, Sports: Volleyball, Theatre: Drama, Comedy: Mic, Workshops: Palette }

function App() {
  const [shows, setShows] = useState<Show[]>([])
  const [session, setSession] = useState<Session>()
  const [error, setError] = useState('')
  const [query, setQuery] = useState('')
  const [city, setCity] = useState('Pune')
  const [category, setCategory] = useState('All')
  const [slide, setSlide] = useState(0)
  const [savedOnly, setSavedOnly] = useState(false)
  const [account, setAccount] = useState(false)
  const [detail, setDetail] = useState<Show>()
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    let active = true
    Promise.all([read<Show[]>('shows'), read<Session>('session')])
      .then(([items, user]) => {
        if (!active) return
        setShows(items)
        setSession(user)
        setCity(items[0]?.city ?? 'Pune')
      })
      .catch(() => { if (active) setError('SeatRush is unavailable. Please check your connection.') })
    return () => { active = false }
  }, [])

  async function refresh() {
    const user = await read<Session>('session')
    setSession(user)
    if (!user.email) setSavedOnly(false)
  }

  async function toggle(slug: string) {
    if (!session?.email) { setAccount(true); return }
    if (saving) return
    setSaving(true)
    try {
      await change('saved/' + slug, session.csrf, session.saved.includes(slug) ? 'DELETE' : 'PUT')
      await refresh()
    } catch {
      setError('Unable to update saved events. Reload and sign in again.')
    } finally {
      setSaving(false)
    }
  }

  function reset() {
    setSavedOnly(false)
    setQuery('')
    setCategory('All')
    setSlide(0)
  }

  const cities = [...new Set(shows.map(s => s.city))]
  const local = shows.filter(s => s.city === city)
  const featured = local.slice(0, 3)
  const search = query.toLowerCase().trim()
  const matches = local.filter(s =>
    (category === 'All' || category === s.category) &&
    (!savedOnly || session?.saved.includes(s.slug)) &&
    [s.title, s.category, s.venue].some(text => text.toLowerCase().includes(search)))
  const hero = !search && !savedOnly && category === 'All' ? featured[slide] : undefined
  const cards = hero && matches.length > 1 ? matches.filter(s => s.id !== hero.id) : matches

  return <>
    <header><div className="wrap bar">
      <button className="brand" onClick={reset}><img src="/favicon.svg" alt="" />Seat<span>Rush</span></button>
      <label className="search"><Search size={19} />
        <input type="search" aria-label="Search events" placeholder="Search events, movies, venues" value={query}
          onChange={e => setQuery(e.target.value)} />
      </label>
      <label className="city"><MapPin size={18} />{city}<ChevronDown size={16} />
        <select aria-label="City" value={city} onChange={e => { reset(); setCity(e.target.value) }}>
          {cities.map(c => <option key={c}>{c}</option>)}
        </select>
      </label>
      <button className="saved" disabled={!session} aria-label="Saved events" aria-pressed={savedOnly}
        onClick={() => { if (!session?.email) setAccount(true); else { reset(); setSavedOnly(!savedOnly) } }}>
        <Heart size={19} /><span>Saved</span>
      </button>
      <button className="primary login" disabled={!session} onClick={() => setAccount(true)}>
        {session?.email ? <><UserRound size={16} /> Account</> : 'Sign in'}
      </button>
    </div></header>
    <main className="wrap">
      {error && <p role="alert">{error} <button className="link" onClick={() => location.reload()}>Reload</button></p>}
      {!session && !error && <p role="status">Loading events…</p>}
      {session && <>
        {hero && <Spotlight show={hero} open={() => setDetail(hero)} slide={slide} count={featured.length}
          step={n => setSlide((slide + n + featured.length) % featured.length)} />}
        <h2>{savedOnly ? 'Saved events' : search ? 'Search results' : 'Explore events'} in {city}</h2>
        <div className="filters" aria-label="Categories">
          {Object.entries(filters).map(([name, Icon]) =>
            <button key={name} aria-pressed={category === name} onClick={() => setCategory(name)}>
              <Icon size={17} />{name}
            </button>)}
        </div>
        <div className="grid">
          {cards.map(show => <EventCard key={show.id} show={show} open={() => setDetail(show)}
            saved={session.saved.includes(show.slug)} toggle={() => toggle(show.slug)} />)}
        </div>
        {!cards.length && <div className="empty"><p>{savedOnly ? 'No saved events here yet.' : 'No events match these filters.'}</p>
          <button className="link" onClick={reset}>Explore all events</button></div>}
        {account && <Account session={session} close={() => setAccount(false)} refresh={refresh} />}
        {detail && !account && <Details show={detail} saved={session.saved.includes(detail.slug)}
          toggle={() => toggle(detail.slug)} close={() => setDetail(undefined)} />}
      </>}
    </main>
    <footer className="wrap">SeatRush demo · Fictional events and venues · No ticket sales</footer>
  </>
}

export default App
