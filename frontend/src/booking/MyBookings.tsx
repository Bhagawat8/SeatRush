import { useCallback, useEffect, useState } from 'react'
import { ArrowLeft, Ticket } from 'lucide-react'
import { read, type Session } from '../api'
import { dateLabel, price, time } from '../catalog'
import { Wallet } from '../tickets/Wallet'
import { Dialog } from '../Dialog'
import { path, route } from '../navigation'
import { modeName, postOrder, statusLabel, type Order } from './payments'

function BookingRecord({ initial, csrf }: { initial: Order; csrf: string }) {
  const [order, setOrder] = useState(initial)
  const [wallet, setWallet] = useState(() => initial.state === 'PAID' && new URLSearchParams(location.search).get('open') === initial.id)
  const markUsed = useCallback(() => setOrder(current => current.cancellable ? { ...current, cancellable: false } : current), [])
  const [confirm, setConfirm] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const expired = !order.paymentId && !order.active && order.state !== 'VERIFYING'
  const resume = path(order.city, undefined, false, order.slug) + '&show=' + order.showId + '&booking=1&checkout=' + order.id

  async function change(action: 'sync' | 'cancel' | 'retry-refund') {
    if (busy) return
    setBusy(true)
    setConfirm(false)
    setError('')
    try {
      setOrder(await postOrder(csrf, order.id, '/' + action))
    } catch {
      setError('Booking could not be updated. Reload to check whether a ticket has already been used.')
    } finally {
      setBusy(false)
    }
  }

  return <article className="pay-card booking-record">
    <img src={'/images/' + order.image + '.jpg'} alt="" />
    <div>
      <small>{modeName(order.mode)} · {order.id.slice(0, 8).toUpperCase()}</small>
      <h2>{order.title}</h2>
      <p>{dateLabel(order)} · {time(order)} · {order.venue}, {order.city}</p>
      <b>{order.seats} · {price(order.amount)}</b>
      {order.reason && <p>{order.reason === 'LATE_CAPTURE' ? 'Paid after the hold ended' : 'Booking cancelled'} · Full refund of {price(order.amount)}</p>}
      {order.mode === 'RAZORPAY_TEST' && order.paymentId && <small>Payment {order.paymentId} {order.refundId && '· Refund ' + order.refundId}</small>}
      {error && <p role="alert">{error}</p>}
    </div>
    <div className="record-actions">
      <b role="status">{busy ? 'Updating…' : expired ? 'Hold ended' : statusLabel[order.state]}</b>
      {order.state === 'PAID' && <button className="primary" disabled={busy} onClick={() => setWallet(true)}>View tickets</button>}
      {order.cancellable && <button disabled={busy} onClick={() => setConfirm(true)}>Cancel booking</button>}
      {order.active && order.state !== 'VERIFYING' && !busy && <a className="action" href={resume}>Resume checkout</a>}
      {order.state === 'REFUND_FAILED' && <button disabled={busy} onClick={() => change('retry-refund')}>Retry refund</button>}
      {((order.orderId && !order.paymentId && order.mode === 'RAZORPAY_TEST') || order.state === 'REFUND_PENDING')
        && <button className="link" disabled={busy} onClick={() => change('sync')}>Check status</button>}
    </div>
    {wallet && <Wallet order={order} used={markUsed} close={() => {
      setWallet(false)
      const url = new URL(location.href)
      url.searchParams.delete('open')
      history.replaceState(null, '', url)
    }} />}
    {confirm && <Dialog close={() => setConfirm(false)}>
      <div className="cancel-box">
        <h2 id="dialog-title">Cancel booking?</h2>
        <p>This releases all tickets for {order.title} and requests a full test refund of {price(order.amount)}. This cannot be undone.</p>
        <button className="primary" onClick={() => setConfirm(false)}>Keep booking</button>
        <button onClick={() => change('cancel')}>Confirm cancellation</button>
      </div>
    </Dialog>}
  </article>
}

export function MyBookings({ session, signIn }: { session: Session; signIn: () => void }) {
  const [orders, setOrders] = useState<Order[]>()
  const [error, setError] = useState(false)
  useEffect(() => {
    if (!session.email) return
    let active = true
    read<Order[]>('checkout').then(items => { if (active) setOrders(items) })
      .catch(() => { if (active) setError(true) })
    return () => { active = false }
  }, [session.email])
  return <section className="pay-page">
    <a className="back-link" href={path(route.city)}><ArrowLeft size={16} />Explore events</a>
    <div className="pay-title"><h1>My bookings</h1></div>
    {!session.email ? <button className="primary" onClick={signIn}>Sign in to see bookings</button>
      : error ? <p role="alert">Could not load bookings. <button className="link" onClick={() => location.reload()}>Reload</button></p>
      : !orders ? <p>Loading bookings…</p>
      : !orders.length ? <div className="empty"><Ticket /><p>Your checkouts and refunds will appear here.</p></div>
      : orders.map(order => <BookingRecord key={order.id} initial={order} csrf={session.csrf} />)}
  </section>
}
