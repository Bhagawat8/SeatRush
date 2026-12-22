import { useEffect, useRef, useState } from 'react'
import { ArrowRight, ArrowUp, CalendarDays, MapPin, RotateCcw, Sparkles, Ticket } from 'lucide-react'
import type { Session, Show } from '../api'
import { dateLabel, eventLink, price, time } from '../catalog'
import { Dialog } from '../Dialog'
import './Assistant.css'

type Pick = {
  show: Omit<Show, 'pricePaise' | 'durationMinutes'>
  units: number[]
  labels: string[]
  quantity: number
  totalPaise: number
  available: number
  reason: string
}
type Answer = {
  picks: Pick[]
  message: string
  filters: string[]
  personalized: boolean
  semantic: boolean
  bookings: boolean
}
type Props = { city: string; session: Session }

async function ask(city: string, csrf: string, turns: string[], signal: AbortSignal): Promise<Answer> {
  const response = await fetch('/api/guide', {
    method: 'POST', body: JSON.stringify({ city, turns }),
    headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': csrf },
    signal: AbortSignal.any([signal, AbortSignal.timeout(20000)]),
  })
  if (!response.ok) throw new Error()
  return response.json()
}

function href(pick: Pick) {
  return eventLink(pick.show.slug, pick.show.city, pick.show.id)
}

export function Recommendations({ city, session, ask: open }: Props & { ask: () => void }) {
  const [answer, setAnswer] = useState<Answer>()
  useEffect(() => {
    const controller = new AbortController()
    ask(city, session.csrf, [], controller.signal).then(result => {
      if (!controller.signal.aborted) setAnswer(result)
    }).catch(() => { /* Discovery stays available if recommendations are offline. */ })
    return () => controller.abort()
  }, [city, session.csrf])

  return <section className="picks" aria-label="Recommendations">
    <div className="picks-heading">
      <div><Sparkles size={20} /><h2>{answer?.personalized ? 'Picked for you' : 'Discover something new'}</h2></div>
      <button onClick={open}>Plan with SeatRush <ArrowRight size={16} /></button>
    </div>
    {answer?.picks.length ? <div className="picks-list">
      {answer.picks.map(p => <a key={p.show.id} href={href(p)}>
        <img src={'/images/' + p.show.image + '.jpg'} alt="" loading="lazy" />
        <div><small>{p.reason}</small><strong>{p.show.title}</strong>
          <span>{dateLabel(p.show)} · {time(p.show)}</span><b>{price(p.totalPaise)}</b></div>
      </a>)}
    </div> : <button className="picks-hint" onClick={open}>Tell me your budget, group size and when you want to go.</button>}
  </section>
}

function Option({ pick, more }: { pick: Pick; more?: (prompt: string) => void }) {
  const { show, quantity, totalPaise, labels, units } = pick
  const suggestion = units.length ? units.join(',') : String(quantity)
  return <div className="guide-option">
    <div className="guide-row">
      <img src={'/images/' + show.image + '.jpg'} alt="" />
      <div>
        <small>{show.genre} · {show.language} · {show.presentation}</small>
        <a href={href(pick)}><strong>{show.title}</strong></a>
        <span><CalendarDays />{dateLabel(show)} · {time(show)} IST</span>
        <span><MapPin />{show.venue}, {show.city}</span>
      </div>
    </div>
    <div className="guide-cost">
      <span><Ticket size={16} />{labels.length ? labels.join(', ') : quantity + ' × General admission'}</span>
      <b>{price(totalPaise)} total</b>
    </div>
    <div className="guide-actions">
      {more ? <button onClick={() => more('More like ' + show.title)}>More like this</button>
        : <a href={href(pick)}>All showtimes</a>}
      <a className="action" href={href(pick) + '&booking=1&suggest=' + suggestion}>
        {units.length ? 'Review seats' : 'Review tickets'} <ArrowRight size={15} /></a>
    </div>
  </div>
}

type Message = { prompt: string; answer: Answer }
type Panel = Props & { initial: string; close: () => void; title?: string }

export function Assistant({ city, session, initial, close, title }: Panel) {
  const [messages, setMessages] = useState<Message[]>([])
  const [pending, setPending] = useState(initial)
  const [draft, edit] = useState('')
  const [failed, setFailed] = useState(false)
  const [retry, setRetry] = useState(0)
  const thread = useRef<HTMLDivElement>(null)
  const next = useRef<HTMLDivElement>(null)
  const last = messages.at(-1)?.answer
  const limit = messages.length >= 8
  useEffect(() => {
    if (!pending) return
    const controller = new AbortController()
    ask(city, session.csrf, [...messages.map(m => m.prompt), pending], controller.signal)
      .then(answer => {
        if (controller.signal.aborted) return
        setMessages([...messages, { prompt: pending, answer }])
        setPending('')
      }).catch(() => { if (!controller.signal.aborted) setFailed(true) })
    return () => controller.abort()
  }, [pending, messages, retry, city, session.csrf])

  useEffect(() => {
    if (thread.current && next.current) thread.current.scrollTop = next.current.offsetTop - 12
  }, [messages, pending, failed])

  function send(value: string) {
    if (pending || limit || !value.trim()) return
    setPending(value.trim())
    edit('')
  }
  function reset() {
    setMessages([])
    setPending('')
    setFailed(false)
    edit('')
  }
  const starters = [title ? 'Two tickets for ' + title : 'Hindi movies for two under ₹600 total',
    'Something creative to do with my hands', 'Concerts this weekend', 'How do refunds work?']
  const activeFilters = last?.filters ?? []
  const displayCity = activeFilters[0] || city
  const hasPartyTwo = activeFilters.includes('2 tickets')
  const hasAfterSix = activeFilters.some(f => f.toLowerCase() === 'after 6 pm')
  const hasBudget = activeFilters.some(f => /^(Under|Up to) ₹/.test(f))
  const hasDate = activeFilters.some(f => /^\d{4}-\d{2}-\d{2}$|^Weekend ·/.test(f))
  const hasTime = activeFilters.some(f => /^(Morning|Afternoon|Evening|Night|After |Before |From |At )/.test(f))
  const followUps = last?.picks.length
    ? [!hasPartyTwo && 'For two', !activeFilters.includes('Lowest price') && 'Cheapest first', !hasAfterSix && 'After 6 pm'].filter(Boolean) as string[]
    : [hasDate && 'Any date', hasTime && 'Any time', hasBudget && 'Any budget'].filter(Boolean) as string[]
  return <Dialog close={close}>
    <div className="guide">
      <div className="guide-title"><div><Sparkles size={22} /></div>
        <div><h2 id="dialog-title">Ask SeatRush</h2><small>Booking assistant · {displayCity}</small></div>
      </div>
      <div className="guide-thread" ref={thread}>
        {!messages.length && !pending && <div className="guide-welcome">
          <h3>What are you in the mood for?</h3>
          <p>Tell me where, when and how many people. I’ll look for available tickets and seats together.</p>
          {starters.map(prompt => <button key={prompt} onClick={() => send(prompt)}>{prompt}<ArrowRight size={16} /></button>)}
          <small>Search runs locally. Keep personal and payment details out of your message.</small>
        </div>}
        {messages.map(({ prompt, answer }, i) => {
          const current = i === messages.length - 1 && !pending
          return <div key={i} className="guide-turn" ref={current ? next : undefined}>
            <div className="guide-you">{prompt}</div>
            <p>{answer.message}</p>
            {!!answer.filters.length && <div className="guide-tags">{answer.filters.map((f, j) => <span key={j}>{f}</span>)}</div>}
            {answer.bookings && <a className="action" href={'/bookings?city=' + encodeURIComponent(city)}>My bookings <ArrowRight size={15} /></a>}
            {current ? answer.picks.map(p => <Option key={p.show.id} pick={p} more={limit ? undefined : send} />)
              : <small>{answer.picks.map(p => p.show.title).join(' · ')}</small>}
            {current && !!answer.picks.length && <small>{answer.semantic ? 'Local AI matching' : 'Catalogue filters'} · Availability can change until held.</small>}
          </div>
        })}
        {pending && <div className="guide-turn" ref={next}>
          <div className="guide-you">{pending}</div>
          {failed ? <p role="alert">I couldn’t reach SeatRush. <button className="link" onClick={() => { setFailed(false); setRetry(retry + 1) }}>Try again</button></p> :
            <p role="status">Checking showtimes and seats…</p>}
        </div>}
      </div>
      <form onSubmit={e => { e.preventDefault(); send(draft) }}>
        {(!!messages.length || pending) && <div className="guide-chips">
          <button type="button" onClick={reset}><RotateCcw size={13} />New search</button>
          {last && !pending && !limit && !last.bookings && followUps.map(s => <button key={s} type="button" onClick={() => send(s)}>{s}</button>)}
        </div>}
        <div><input id="guide-prompt" name="prompt" aria-label="Ask about events" maxLength={240} value={draft} disabled={limit}
          onChange={e => edit(e.target.value)} placeholder={limit ? 'Start a new search' : 'Ask about events, seats or tickets…'} />
          <button className="primary" disabled={!!pending || !draft.trim() || limit} aria-label="Send message"><ArrowUp size={18} /></button></div>
      </form>
    </div>
  </Dialog>
}
