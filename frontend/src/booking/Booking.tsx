import { useRef, useState } from 'react'
import { ArrowLeft, ArrowRight, Clock3, LockKeyhole, Ticket, Timer } from 'lucide-react'
import type { Session, Show } from '../api'
import { dateLabel, price, time, unique } from '../catalog'
import { Checkout } from './Checkout'
import { Quantity, SeatMap } from './SeatMap'
import { mutate, useInventory } from './useInventory'
import './Booking.css'

function countdown(seconds: number) {
  return Math.floor(seconds / 60) + ':' + String(seconds % 60).padStart(2, '0')
}

export function Booking({ show, session, signIn }: { show: Show; session: Session; signIn: () => void }) {

  const suggestion = useRef(new URLSearchParams(location.search).get('suggest'))
  const [selected, select] = useState<number[]>([])
  const [quantity, setQuantity] = useState(1)
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)
  const [checkout, setCheckout] = useState(() => new URL(location.href).searchParams.get('checkout'))
  const request = useRef({ key: '', id: '' })
  const general = show.admission === 'GENERAL'
  const back = new URL(location.href)
  back.searchParams.delete('booking')
  back.searchParams.delete('checkout')
  back.searchParams.delete('suggest')

  function goToCheckout(id: string | null) {
    const url = new URL(location.href)
    if (id) url.searchParams.set('checkout', id)
    else url.searchParams.delete('checkout')
    history.replaceState(null, '', url)
    setCheckout(id)
    setMessage('')
    void refresh()
  }

  const lastHold = useRef<string | null>(null)
  const { units, live, offline, refresh, now } = useInventory(show.id, session.email, next => {
    const current = next.find(u => u.mine && u.state === 'HELD')?.mine
    if (suggestion.current) {
      const suggested = suggestion.current.split(',').map(Number)
      suggestion.current = null
      const url = new URL(location.href)
      url.searchParams.delete('suggest')
      history.replaceState(null, '', url)
      if (!current) {
        const valid = general ? suggested.length === 1 && Number.isInteger(suggested[0]) && suggested[0] >= 1
          && suggested[0] <= Math.min(6, next.filter(u => u.state === 'AVAILABLE').length)
          : suggested.length <= 6 && new Set(suggested).size === suggested.length
            && suggested.every(n => next.some(u => u.unit === n && u.state === 'AVAILABLE'))
        if (valid) {
          if (general) setQuantity(suggested[0])
          else select(suggested)
          setMessage('SeatRush suggestion · Review before placing your hold.')
        } else setMessage('Those tickets are no longer available together. Choose again.')
      }
    }
    if (current) {
      if (selected.length) select([])
      request.current.key = ''
    } else {
      const valid = selected.filter(n => next.some(u => u.unit === n && u.state === 'AVAILABLE'))
      if (valid.length !== selected.length) {
        select(valid)
        setMessage('Another viewer took a selected seat. Please review your choices.')
      }
      if (!busy && lastHold.current && !next.some(u => u.mine === lastHold.current)) {
        setMessage('Your hold has ended. Select again to continue.')
      }
    }
    lastHold.current = current || null
  })

  const held = units?.filter(u => session.email && u.mine && u.state === 'HELD') ?? []
  const holdId = held[0]?.mine
  const available = units?.filter(u => u.state === 'AVAILABLE') ?? []
  const sold = units?.filter(u => session.email && u.mine && u.state === 'BOOKED') ?? []
  const seconds = held.length ? Math.max(0, Math.ceil((Date.parse(held[0].expiresAt!) - now) / 1000)) : 0

  function toggle(id: number) {
    select(prev => prev.includes(id) ? prev.filter(n => n !== id) : [...prev, id])
    setMessage('')
  }

  const count = Math.min(quantity, available.length)
  const chosen = holdId ? held : general ? available.slice(0, count) : available.filter(u => selected.includes(u.unit))
  const total = chosen.reduce((sum, u) => sum + u.pricePaise, 0)

  async function submit(action: 'hold' | 'release') {
    if (!session.email) { signIn(); return }
    if (busy || offline || (!general && action === 'hold' && chosen.length !== selected.length)) return
    setBusy(true)
    setMessage('')
    try {
      if (action === 'hold') {
        const payload = { units: general ? [] : selected, quantity: general ? count : 0 }
        const key = JSON.stringify(payload)
        if (key !== request.current.key) request.current = { key, id: crypto.randomUUID() }
        const result = await mutate('shows/' + show.id + '/holds', session.csrf, { ...payload, requestId: request.current.id })
        request.current.key = ''
        select([])
        if (result.state !== 'HELD') setMessage('That request has ended. Please select again.')
      } else if (holdId) {
        await mutate('holds/' + holdId, session.csrf, undefined, 'DELETE')
        setMessage('Hold released.')
        lastHold.current = null
        select([])
        setQuantity(1)
      }
    } catch (error) {
      setMessage(error instanceof Error ? error.message : 'Please check availability before retrying.')
    } finally {
      await refresh()
      setBusy(false)
    }
  }

  const front = show.category === 'Movies' ? 'Screen' : show.category === 'Sports' ? 'Pitch' : 'Stage'
  if (checkout && session.email) return <Checkout key={checkout} id={checkout} session={session}
    show={show} back={() => goToCheckout(null)} loading={!units && !offline}
    held={holdId === checkout ? held : []} timer={seconds && holdId === checkout ? countdown(seconds) : ''} />
  return <div className="booking">
    <a className="back-link" href={back.pathname + back.search}><ArrowLeft size={17} />Change showtime</a>
    <div className="booking-heading">
      <div><h1>{general ? 'Select tickets' : 'Choose your seats'}</h1>
        <p>{show.title} · {show.venue}, {show.city}</p></div>
      <span className={'connection' + (offline || !live ? ' waiting' : '')}>
        <i />{offline ? 'Offline' : live ? 'Live availability' : 'Connecting'}
      </span>
    </div>
    {offline && <p role="alert">Inventory unavailable. <button className="link" onClick={refresh}>Try again</button></p>}
    {!units && !offline && <p>Loading availability…</p>}
    {units && <div className="booking-layout">
      <div className="layout-panel">
        {general ? <Quantity count={held.length || count} left={available.length} cost={units[0].pricePaise}
          set={n => { setQuantity(n); setMessage('') }} locked={!!holdId || busy || offline} /> :
          <SeatMap pick={ids=>{ select(ids); setMessage('Seats selected together. Review before holding.') }} units={units} selected={chosen.map(u => u.unit)} locked={!!holdId || busy || offline} toggle={toggle} front={front} />}
        <div className="capacity">{available.length} of {units.length} available · Up to 6 per booking{available.length > 0 && available.length / units.length <= .1 ? ' · Almost sold out' : ''}</div>
      </div>
      <aside aria-label="Booking summary" className="summary">
        <div className="summary-heading"><Ticket size={21} />Booking summary</div>
        <div className="summary-meta">
          <img src={'/images/' + show.image + '.jpg'} alt="" />
          <div><strong>{show.title}</strong><span>{dateLabel(show)} · {time(show)}</span>
            <span>{show.language} · {show.presentation}</span></div>
        </div>
        {message && <p role="status">{message}</p>}
        {holdId && <div className="timer"><Timer size={18} />Held for you <b role="timer">{countdown(seconds)}</b></div>}
        <div className="choice">
          <b>{general ? 'Tickets' : 'Seats'}</b>
          <span>{general ? chosen.length : chosen.map(u => u.label).join(', ') || 'None selected'}</span>
        </div>
        <div className="amount">Total <strong>{price(total)}</strong></div>
        {holdId ? <>
          <button className="primary" disabled={busy || offline || !seconds} onClick={() => goToCheckout(holdId)}>
            Continue to checkout <ArrowRight size={17} />
          </button>
          <button className="link release" disabled={busy || offline} onClick={() => submit('release')}>Release hold</button>
        </> : <button className="primary" disabled={busy || offline || !chosen.length} onClick={() => submit('hold')}>
          <LockKeyhole size={16} />{!available.length ? 'Sold out' : session.email ? 'Hold for 5 minutes' : 'Sign in to hold'}
        </button>}
        <small><Clock3 size={14} />{holdId ? 'Test checkout · No real charges' : 'Only held tickets are reserved'}</small>
      </aside>
      {!!sold.length && <section className="receipts"><h3>Your bookings for this show</h3>
        {unique(sold.map(u => u.mine!)).map(id => {
          const items = sold.filter(u => u.mine === id)
          return <div key={id}><b>{id.slice(0, 8).toUpperCase()}</b>
            <span>{general ? items.length + ' tickets' : items.map(u => u.label).join(', ')}</span>
            <a className="manage-link" href="/bookings">Manage booking</a></div>
        })}
      </section>}
    </div>}
  </div>
}
