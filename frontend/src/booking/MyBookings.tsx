import { useCallback, useEffect, useState } from 'react'
import { ArrowLeft, Ticket } from 'lucide-react'
import { read, type Session } from '../api'
import { dateLabel, price, time } from '../catalog'
import { Wallet } from '../tickets/Wallet'
import { Dialog } from '../Dialog'
import { path, route } from '../navigation'
import { modeName, postOrder, statusLabel, type Order } from './payments'

function BookingRecord({ initial, csrf, update }: { update:(o:Order)=>void; initial: Order; csrf: string }) {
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
      const next = await postOrder(csrf, order.id, '/' + action)
      setOrder(next)
      update(next)
      if (next.reason) sessionStorage.removeItem('passes')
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
      <b role="status" className={'status-' + (expired ? 'expired' : order.state)}>{busy ? 'Updating…' : expired ? 'Hold ended' : statusLabel[order.state]}</b>
      {order.state === 'PAID' && <button className="primary" disabled={busy} onClick={() => setWallet(true)}>View tickets</button>}
      {order.paymentId && <button onClick={()=>import('./receipt').then(r=>r.receipt(order)).catch(()=>setError('Could not download your receipt.'))}>PDF receipt</button>}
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
  const [tab, setTab] = useState('All')
  const [term, setTerm] = useState('')
  const [now, setNow] = useState(Date.now)
  useEffect(()=>{
    const timer=setInterval(()=>setNow(Date.now()),30000)
    return ()=>clearInterval(timer)
  },[])
  const filtered = orders?.filter(o => {
    const group = o.reason ? 'Cancelled' : Date.parse(o.startsAt) <= now || (!o.paymentId && !o.active) ? 'Past' : 'Upcoming'
    return (tab==='All' || tab===group) && (o.id+' '+o.title).toLowerCase().includes(term.trim().toLowerCase())
  })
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
      : !orders.length ? <div className="empty"><Ticket /><p>Your checkouts and refunds will appear here.</p><a href="/" className="action">Explore events</a></div>
      : <><div className="history-tools">
        {['All','Upcoming','Past','Cancelled'].map(label=><button key={label} aria-pressed={tab===label} onClick={()=>setTab(label)}>{label}</button>)}
        <input id="booking-search" name="bookingSearch" type="search" placeholder="Search by reference or event" aria-label="Search bookings" value={term} onChange={e=>setTerm(e.target.value)}/>
      </div>
      {!filtered?.length && <p>No matching bookings.</p>}
      {filtered?.map(order => <BookingRecord key={order.id} initial={order} csrf={session.csrf}
        update={item=>setOrders(items=>items?.map(o=>o.id===item.id?item:o))} />)}</>}
  </section>
}
