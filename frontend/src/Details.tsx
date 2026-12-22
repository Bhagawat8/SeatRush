import { useEffect, useRef, useState } from 'react'
import { ArrowLeft, CalendarPlus, Check, Clock3, Heart, Languages, MapPin, Share2, Ticket, X } from 'lucide-react'
import type { Show } from './api'
import type { SaveProps } from './Events'
import { dateLabel, day, duration, eventLink, matching, price, time, unique } from './catalog'
import { route } from './navigation'
import './Details.css'

function calendar(show: Show) {
  const utc = (date: Date) => date.toISOString().replace(/[-:]/g, '').replace(/\.\d+Z/, 'Z')
  const escape = (text: string) => text.replace(/([\\;,])/g, '\\$1').replace(/[\r\n]+/g, '\\n')
  const start = new Date(show.startsAt)
  const end = new Date(start.getTime() + show.durationMinutes * 60000)
  const lines = ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//SeatRush//Discovery//EN', 'BEGIN:VEVENT',
    'UID:demo-' + show.id + '@seatrush.local', 'DTSTAMP:' + utc(new Date()),
    'DTSTART:' + utc(start), 'DTEND:' + utc(end), 'SUMMARY:SeatRush demo - ' + escape(show.title),
    'LOCATION:' + escape(show.venue + ', ' + show.city), 'DESCRIPTION:Fictional event. No ticket has been booked.',
    'END:VEVENT', 'END:VCALENDAR', '']
  return 'data:text/calendar;charset=utf-8,' + encodeURIComponent(lines.join('\r\n'))
}

function Share({ show, selected }: { show: Show; selected?: Show }) {
  const [status, setStatus] = useState('')
  const url = location.origin + eventLink(show.slug, show.city, selected?.id)
  async function copy() {
    try {
      await navigator.clipboard.writeText(url)
      setStatus('Copied')
      setTimeout(() => setStatus(''), 2200)
    } catch {
      setStatus('manual')
    }
  }
  return <div className="share">
    <button onClick={copy} aria-label="Copy event link"><Share2 size={17} />{status === 'Copied' ? status : 'Share'}</button>
    {status === 'manual' && <input aria-label="Event link" readOnly value={url} onFocus={e => e.target.select()} />}
  </div>
}

function Plan({ selected, minimum, clear }: { selected?: Show; minimum: number; clear: () => void }) {
  return <aside className={'plan' + (selected ? ' chosen' : '')} aria-label="Your plan" aria-live="polite">
    <div className="plan-title"><Ticket size={21} />Your plan
      {selected && <button aria-label="Clear showtime" onClick={clear}><X size={18} /></button>}
    </div>
    {selected ? <>
      <strong>{selected.venue}</strong>
      <div>{dateLabel(selected)} · {time(selected)}</div>
      <div>{selected.language} · {selected.presentation}</div>
      <div className="cost">Per ticket <b>{price(selected.pricePaise)}</b></div>
      <a className="action" href={eventLink(selected.slug, selected.city, selected.id) + '&booking=1'}>
        <Ticket size={17} />{selected.admission === 'RESERVED' ? 'Choose seats' : 'Select tickets'}
      </a>
      {selected.durationMinutes && <a className="calendar-link" download={selected.slug + '.ics'} href={calendar(selected)}>
        <CalendarPlus size={18} />Add to calendar
      </a>}

    </> : <>
      <p>Pick a showtime to see your venue, time and ticket price here.</p>
      <div className="cost">Tickets from <b>{price(minimum)}</b></div>
    </>}
  </aside>
}

export function Details({ shows, back, saved, toggle }: SaveProps & { shows: Show[]; back: string }) {
  const event = shows[0]
  const cinema = event.category === 'Movies'
  const initial = shows.find(s => s.id === route.selected)
  const [selected, select] = useState(initial)
  const filtered = matching(shows, route.filters)
  const [limited, setLimited] = useState(!initial && !!filtered.length && filtered.length < shows.length)
  const slots = limited ? filtered : shows
  const [date, setDate] = useState(day(initial ?? slots[0]))
  const [venue, setVenue] = useState('')
  const [stale, setStale] = useState(!!route.selected && !initial)
  const dates = unique(slots.map(day))
  const onDate = slots.filter(s => day(s) === date)
  const venues = unique(onDate.map(s => s.venue))
  const dateStrip = useRef<HTMLDivElement>(null)
  useEffect(() => {
    const strip = dateStrip.current
    const active = strip?.querySelector<HTMLElement>('[aria-pressed=true]')
    if (strip && active) {
      strip.scrollLeft = active.offsetLeft - (strip.clientWidth - active.clientWidth) / 2
    }
  }, [date, limited])

  const admission = event.admission === 'RESERVED' ? 'Reserved seating' : 'General admission'
  const languages = unique(shows.map(s => s.language)).join(' / ')

  function choose(show?: Show) {
    select(show)
    setStale(false)
    const url = new URL(location.href)
    if (show) url.searchParams.set('show', String(show.id))
    else url.searchParams.delete('show')
    history.replaceState(null, '', url)
  }

  return <>
    <nav className="crumb">
      <a href={back}><ArrowLeft size={17} />Back to events</a>
      <button onClick={toggle} aria-pressed={saved}><Heart size={17} fill={saved ? 'currentColor' : 'none'} />{saved ? 'Saved' : 'Save'}</button>
      <Share key={selected?.id} show={event} selected={selected} />
    </nav>
    <section className="hero detail-hero">
      <img src={'/images/' + event.image + '.jpg'} alt="" />
      <div className="feature">
        <div className="eyebrow"><i />{event.category}<span>/</span>{event.genre}</div>
        <h1>{event.title}</h1>
        <div className="facts">
          {event.durationMinutes && <span><Clock3 />{duration(event.durationMinutes)}</span>}
          {languages && <span><Languages />{languages}</span>}
          <span>{event.audience}</span>
        </div>
        <p>{event.description}</p>
      </div>
    </section>
    <div className="schedule">
      <div className="times">
        <div className="heading"><h2>{cinema ? 'Showtimes' : 'Dates & venues'} in {event.city}</h2><span>{admission}</span></div>
        {stale && <p role="status">That show is unavailable. Please pick another time.</p>}
        {limited && <p className="limited">Showing matching times. <button className="link" onClick={() => {
          setLimited(false); setVenue(''); choose()
        }}>Show all times</button></p>}
        <div className="dates" ref={dateStrip} role="group" aria-label="Show dates">
          {dates.map(d => {
            const s = slots.find(slot => day(slot) === d)!
            return <button key={d} aria-pressed={d === date} aria-label={dateLabel(s)}
              onClick={() => { if (d !== date) { setDate(d); setVenue(''); choose() } }}>
              {dateLabel(s, { weekday: 'short' })}<b>{dateLabel(s, { day: '2-digit' })}</b>{dateLabel(s, { month: 'short' })}
            </button>
          })}
        </div>
        <div className="venue-picker">
          <select aria-label={cinema ? 'Choose theatre' : 'Choose venue'} value={venue}
            onChange={e => { setVenue(e.target.value); choose() }}>
            <option value="">{cinema ? 'All theatres' : 'All venues'} ({venues.length})</option>
            {venues.map(v => <option key={v}>{v}</option>)}
          </select>
          <span>All times IST</span>
        </div>
        {venues.filter(v => !venue || v === venue).map(v => {
          const times = onDate.filter(slot => slot.venue === v)
          return <section className="venue" key={v} aria-label={v}>
            <div><h3>{v}</h3><span><MapPin size={14} />{times[0].area}, {event.city}</span></div>
            <div className="slots">{times.map(slot =>
              <button key={slot.id} aria-pressed={slot.id === selected?.id} onClick={() => choose(slot)}>
                <b>{slot.id === selected?.id && <Check size={14} />}{time(slot)}</b>
                <span>{slot.language} · {slot.presentation}</span>{price(slot.pricePaise)}
              </button>)}</div>
          </section>
        })}
        <section className="about"><h2>About {event.title}</h2><p>{event.highlights || event.description}</p></section>
      </div>
      <Plan selected={selected} minimum={(() => {
        const prices = onDate.filter(s => !venue || s.venue === venue).map(s => s.pricePaise)
        return prices.length ? Math.min(...prices) : 0
      })()}
        clear={() => choose()} />
    </div>
  </>
}
