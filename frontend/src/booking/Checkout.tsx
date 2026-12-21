import { useEffect, useState } from 'react'
import { ArrowLeft, BadgeCheck, CircleCheck, LockKeyhole, Tag, Ticket, Timer } from 'lucide-react'
import { read, type Session, type Show } from '../api'
import { dateLabel, price, time } from '../catalog'
import { modeName, openRazorpay, postOrder, statusLabel, type Config, type Order } from './payments'
import type { Unit } from './useInventory'
import './Checkout.css'

type Props = {
  id: string
  session: Session
  show: Show
  held: Unit[]
  timer: string
  loading: boolean
  back: () => void
}

export function Checkout({ id, session, show, held, timer, loading, back }: Props) {
  const [config, setConfig] = useState<Config>()
  const [order, setOrder] = useState<Order>()
  const [promo, setPromo] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    let active = true
    Promise.all([read<Config>('checkout/config'), read<Order[]>('checkout')])
      .then(([settings, history]) => {
        if (!active) return
        const previous = history.find(o => o.id === id)
        if (previous && previous.showId !== show.id) throw new Error()
        setConfig(settings)
        setOrder(previous)
      }).catch(() => { if (active) setError('Could not load checkout. Reload to try again.') })
    return () => { active = false }
  }, [id, show.id])

  if (!config || (loading && !order?.paymentId)) return error
    ? <p role="alert">{error} <button className="link" onClick={() => location.reload()}>Reload</button></p>
    : <p role="status">Loading checkout…</p>

  const paid = order?.state === 'PAID'
  const closed = order?.paymentId ? order : undefined
  const expired = !closed && !busy && (!timer || order?.active === false)
  const pending = order?.state === 'VERIFYING'
  const local = config.mode === 'LOCAL'
  const total = order ? order.amount + order.discount : held.reduce((sum, u) => sum + u.pricePaise, 0)
  const discount = order?.discount ?? (promo ? Math.floor(total / 10) : 0)
  const seats = order?.seats ?? (show.admission === 'GENERAL'
    ? held.length + ' × General admission' : held.map(unit => unit.label).join(', '))

  async function submit(action: 'pay' | 'fail' | 'sync') {
    if (!config || busy) return
    const post = (path: string, body?: object) => postOrder(session.csrf, id, path, body)
    setBusy(true)
    setError('')
    try {
      if (action === 'sync') {
        setOrder(await post('/sync'))
        return
      }
      const current = await post('', { coupon: discount ? 'RUSH10' : '' })
      setOrder(current)
      // Another tab might already have opened or completed this checkout.
      if (!current.active || !['OPEN', 'FAILED'].includes(current.state)) return
      if (current.amount !== total - discount || config.mode !== current.mode) {
        setError('Checkout changed. Review your total before continuing.')
        return
      }
      if (local) {
        setOrder(await post('/simulate', { success: action === 'pay' }))
      } else {
        const response = await openRazorpay(config.keyId, current)
        setOrder(response ? await post('/verify', response) : await post('/sync'))
      }
    } catch {
      setError('Could not confirm the result. Check payment status or reload before retrying.')
    } finally {
      setBusy(false)
    }
  }

  return <section className="pay-page">
    <button className="back-link" onClick={back} disabled={busy}><ArrowLeft size={16} />Back to tickets</button>
    <div className="pay-title">
      <h1>{closed ? statusLabel[closed.state] : 'Checkout'}</h1>
      {!closed && timer && <div className="timer"><Timer size={17} />Hold ends in <b role="timer">{timer}</b></div>}
    </div>
    <div className="pay-layout">
      <article className="pay-card ticket-stub">
        <div className="pay-art" style={{ backgroundImage: 'url(/images/' + show.image + '.jpg)' }}>
          <span><Ticket size={16} /> {show.category}</span>
          <h2>{show.title}</h2>
        </div>
        <div className="stub-info">
          <div><b>{dateLabel(show)} · {time(show)}</b><p>{show.venue}, {show.city}</p></div>
          <div><small>{show.language} · {show.presentation}</small><b>{seats}</b></div>
        </div>
        <div className="pay-note"><BadgeCheck size={19} />Full refund before showtime if all tickets are unused</div>
      </article>
      <section className="pay-card pay-summary" aria-label="Payment summary" aria-busy={busy}>
        <div className="pay-mode"><LockKeyhole size={16} />{modeName(order?.mode ?? config.mode)}</div>
        {total > 0 && <>
          <div className="pay-row">Tickets <b>{price(total)}</b></div>
          {!order && !expired && <button className="pay-offer" aria-pressed={promo} disabled={busy} onClick={() => setPromo(!promo)}>
            <Tag size={16} />RUSH10 · 10% off <b>{promo ? 'Remove' : 'Apply'}</b>
          </button>}
          {discount > 0 && <div className="pay-row saving">RUSH10 <b>−{price(discount)}</b></div>}
          <div className="pay-row pay-total">{closed ? 'Paid' : 'Total'} <strong>{price(total - discount)}</strong></div>
        </>}
        {closed ? <>
          <div className="pay-result" role="status">
            <CircleCheck size={20} />{paid ? 'Booking reference' : closed.reason === 'LATE_CAPTURE' ? 'Hold expired' : 'Cancelled'}
            <b>{id.slice(0, 8).toUpperCase()}</b>
          </div>
          {paid && <a className="action" href={'/bookings?open=' + id}>Open digital tickets</a>}
          <a className={paid ? 'manage-link' : 'action'} href={'/bookings?city=' + encodeURIComponent(show.city)}>View my bookings</a>
        </> : <>
          {expired ? <p role="status">Your hold has ended. Any late payment will be refunded.</p>
            : pending ? <p role="status">Waiting for payment confirmation. Check the status before paying again.</p>
            : <>
              {order?.state === 'FAILED' && <p role="alert">Payment failed. Your tickets are still held. You can try again.</p>}
              <button className="primary" disabled={busy} onClick={() => submit('pay')}>
                {busy ? 'Please wait…' : local ? 'Simulate success' : 'Pay ' + price(total - discount) + ' with Razorpay'}
              </button>
              {local && <button className="link" disabled={busy} onClick={() => submit('fail')}>Simulate failure</button>}
            </>}
          {error && <p role="alert">{error}</p>}
          {order?.orderId && <button className="link" disabled={busy} onClick={() => submit('sync')}>Check payment status</button>}
          {expired && <button className="primary" onClick={back} disabled={busy}>Select tickets again</button>}
        </>}
        <small>Test only · No real money moves</small>
      </section>
    </div>
  </section>
}
