import { useState } from 'react'
import { Armchair, ArrowRight, Banknote, Download, IndianRupee, ScanLine, Ticket, Undo2, Wallet } from 'lucide-react'
import { day as localDay, dateLabel, price, time, unique } from '../catalog'
import { net, number, percent, sum, type Cash, type EventInfo, type Row } from './model'

function exportReport(records: Cash[], events: EventInfo[], days: string[]) {
  const names = new Map(events.map(e => [e.slug, e.title]))
  const money = (n: number) => (n / 100).toFixed(2)
  function cell(value: string) {
    // Escape CSV quotes and prevent spreadsheet formulas in admin-entered names.
    const safe = /^[=+@-]/.test(value.trimStart()) ? "'" + value : value
    return '"' + safe.replaceAll('"', '""') + '"'
  }
  const lines = ['Date (IST),Event,City,Source,Orders,Captured INR,Refunded INR,Net INR,Refunds due INR']
  for (const r of records) {
    lines.push([r.day, cell(names.get(r.slug) ?? r.slug), cell(r.city), r.mode, r.orders,
      money(r.gross), money(r.refunded), money(net(r)), money(r.pending)].join(','))
  }
  const link = document.createElement('a')
  link.href = URL.createObjectURL(new Blob(['\uFEFF' + lines.join('\r\n')], { type: 'text/csv;charset=utf-8' }))
  link.download = 'SeatRush-revenue-' + days[0] + '-to-' + days.at(-1) + '.csv'
  link.click()
  window.setTimeout(() => URL.revokeObjectURL(link.href), 1000)
}

export function Income({ cash, days, events, full, expand }: {
  cash: Cash[]; days: string[]; events: EventInfo[]; full: boolean; expand: () => void
}) {
  const [highlight, setHighlight] = useState('')
  const series = days.map(day => {
    const items = cash.filter(item => item.day === day)
    return { day, gross: sum(items, c => c.gross), refunded: sum(items, c => c.refunded) }
  })
  const peak = Math.max(1, ...series.map(d => Math.max(d.gross, d.refunded)))
  const active = series.find(d => d.day === highlight) ?? series.at(-1)!
  const ranking = events.map(event => {
    const records = cash.filter(c => c.slug === event.slug)
    return { event, gross: sum(records, c => c.gross), refunded: sum(records, c => c.refunded),
      net: sum(records, net), orders: sum(records, c => c.orders) }
  }).filter(r => r.gross || r.refunded).sort((a, b) => b.net - a.net)
  return <>
    <article className="ops-card income">
      <div className="ops-line"><h2>Revenue trend</h2>
        {full ? <button className="link" onClick={() => exportReport(cash, events, days)}><Download size={15} />Export CSV</button> :
          <button className="link" onClick={expand}>View report <ArrowRight size={15} /></button>}
      </div>
      <div className="ops-line chart-legend">
        <span><i />Captured</span><span><i />Refunded</span>
        <b>{dateLabel({ startsAt: active.day })} · {price(active.gross - active.refunded)} net</b>
      </div>
      <div className="ops-series" aria-label="Daily captured payments and refunds in rupees" onMouseLeave={() => setHighlight('')}>
        <div className="ops-axis">{[1, .5, 0].map(n => <span key={n}>{price(Math.round(n * Math.max(peak, 10000)))}</span>)}</div>
        <div className="ops-bars">
          {series.map((d, i) => {
            const label = dateLabel({ startsAt: d.day }, { month: 'short', day: 'numeric' })
            const value = label + ' · Captured ' + price(d.gross) + ' · Refunded ' + price(d.refunded)
            return <button key={d.day} title={value} aria-label={value} className={active.day === d.day ? 'active' : ''}
              onFocus={() => setHighlight(d.day)} onMouseEnter={() => setHighlight(d.day)} onClick={() => setHighlight(d.day)}>
              <i style={{ height: d.gross * 100 / Math.max(peak, 10000) + '%' }} />
              <i style={{ height: d.refunded * 100 / Math.max(peak, 10000) + '%' }} />
              {(days.length === 7 || i % Math.ceil(days.length / 5) === 0) && <small>{label}</small>}
            </button>
          })}
          {!ranking.length && <span className="chart-empty">No payments in this period</span>}
        </div>
      </div>
    </article>
    {full && <article className="ops-card ops-ranking"><h2>Revenue by event</h2>
      <p>Payments and processed refunds by transaction date in India. All amounts are test data.</p>
      {!ranking.length && <p>No transactions to show.</p>}
      {ranking.map(r => <div key={r.event.slug} className="ops-ranked">
        <div className="ops-name"><img src={'/images/' + r.event.image + '.jpg'} alt="" />
          <div><b>{r.event.title}</b><small>{r.orders} paid orders</small></div></div>
        <span>Captured <b>{price(r.gross)}</b></span><span>Refunded <b>{price(r.refunded)}</b></span>
        <span>Net revenue <strong>{price(r.net)}</strong></span>
      </div>)}
    </article>}
  </>
}

export function Metrics({ cash, shows, finance }: { cash: Cash[]; shows: Row[]; finance: boolean }) {
  const sold = sum(shows, s => s.sold)
  const admitted = sum(shows, s => s.admitted)
  const capacity = sum(shows, s => s.capacity)
  const cards = [
    { Icon: IndianRupee, label: 'Net revenue', value: price(sum(cash, net)), hint: 'After processed refunds' },
    ...(finance ? [
      { Icon: Banknote, label: 'Captured', value: price(sum(cash, c => c.gross)), hint: number(sum(cash, c => c.orders)) + ' paid orders' },
      { Icon: Undo2, label: 'Refunded', value: price(sum(cash, c => c.refunded)), hint: 'Processed in this period' },
      { Icon: Wallet, label: 'Refunds due', value: price(sum(cash, c => c.pending)), hint: 'On payments in this period' },
    ] : [
      { Icon: Ticket, label: 'Tickets sold', value: number(sold), hint: number(shows.length) + ' upcoming or active shows' },
      { Icon: Armchair, label: 'On hold', value: number(sum(shows, s => s.held)), hint: number(capacity) + ' total places' },
      { Icon: ScanLine, label: 'Checked in', value: number(admitted), hint: percent(admitted, sold) + '% of tickets sold' },
    ]),
  ]
  return <div className="ops-metrics">{cards.map(({ Icon, label, value, hint }) =>
    <div className="ops-card" key={label}><div><Icon size={18} />{label}</div><strong>{value}</strong><small>{hint}</small></div>)}</div>
}

export function Activity({ shows }: { shows: Row[] }) {
  const [picked, select] = useState(0)
  const show = shows.find(s => s.id === picked) ?? shows[0]
  if (!show) return <article className="ops-card"><h2>Live occupancy</h2><p>No published shows here.</p></article>
  const sold = percent(show.sold, show.capacity)
  const taken = percent(show.held + show.sold, show.capacity)
  return <article className="ops-card ops-pulse">
    <h2>Live occupancy</h2>
    <select aria-label="Featured show" value={show.id} onChange={e => select(Number(e.target.value))}>
      {shows.map(s => <option key={s.id} value={s.id}>{s.event.title} · #{s.id} · {dateLabel(s)} · {time(s)}</option>)}
    </select>
    <div className="ops-breakdown">
      <div className="ops-ring" style={{ background: 'conic-gradient(#6843eb ' + sold + '%, #efa445 0 ' + taken + '%, #eeedf6 0)' }}>
        <div><strong>{sold}%</strong><small>Sold</small></div>
      </div>
      <div>{[['Sold', show.sold], ['Held', show.held], ['Available', show.capacity - show.sold - show.held]].map(([name, n]) =>
        <span key={name}><i />{name} <b>{n}</b></span>)}</div>
    </div>
    <div className="ops-line ops-checks"><ScanLine size={17} />{show.admitted} of {show.sold} checked in</div>
  </article>
}

export function Occupancy({ shows, compact, expand }: { shows: Row[]; compact: boolean; expand: () => void }) {
  const [search, change] = useState('')
  const [day, setDay] = useState('')
  const [limit, setLimit] = useState(12)
  const matches = shows.filter(s => (!day || localDay(s) === day) &&
    [s.event.title, s.venue.name, '#' + s.id].join(' ').toLowerCase().includes(search.trim().toLowerCase()))
  return <article className="ops-card ops-occupancy">
    <div className="ops-line"><h2>Show activity</h2>
      {compact ? <button className="link" onClick={expand}>All shows <ArrowRight size={15} /></button> :
        <div className="ops-tools"><input type="search" aria-label="Find show" placeholder="Event, venue or #ID" value={search} onChange={e => change(e.target.value)} />
          <select aria-label="Show date" value={day} onChange={e => setDay(e.target.value)}><option value="">All dates</option>
            {unique(shows.map(localDay)).sort().map(d => <option key={d} value={d}>{dateLabel({startsAt: d + "T12:00:00+05:30"})}</option>)}</select></div>}
    </div>
    {!matches.length && <p>No matching published shows.</p>}
    {matches.slice(0, compact ? 5 : limit).map(s => <div key={s.id} className="ops-slot">
      <div className="ops-name"><img src={'/images/' + s.event.image + '.jpg'} alt="" />
        <div><b>{s.event.title} · #{s.id}</b><small>{s.venue.name}, {s.venue.city}</small></div></div>
      <div><b>{dateLabel(s)}</b><small>{time(s)} IST</small></div>
      <div className="ops-fill"><div className="ops-line"><b>{s.sold} / {s.capacity} sold</b><span>{percent(s.sold, s.capacity)}%</span></div>
        <div><i style={{ width: s.sold * 100 / s.capacity + '%' }} /><i style={{ width: s.held * 100 / s.capacity + '%' }} /></div></div>
      <div><b>{s.held} held</b><small>{s.capacity - s.sold - s.held} available</small></div>
      <span className="ops-tag"><ScanLine size={15} />{s.admitted} checked in</span>
    </div>)}
    {!compact && matches.length > limit && <button className="link" onClick={() => setLimit(limit + 12)}>Load more shows</button>}
  </article>
}
