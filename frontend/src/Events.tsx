import { ArrowRight, AudioLines, CalendarDays, ChevronLeft, ChevronRight, Heart, MapPin } from 'lucide-react'
import type { Show } from './api'
import { Dialog } from './Dialog'

function when(show: Show, time = false) {
  return new Date(show.startsAt).toLocaleString('en-IN', {
    weekday: 'short', day: 'numeric', month: 'short', timeZone: 'Asia/Kolkata',
    ...(time ? { hour: 'numeric', minute: '2-digit', hour12: true } as const : {}),
  })
}

function price(show: Show) {
  return (show.pricePaise / 100).toLocaleString('en-IN', {
    style: 'currency', currency: 'INR', minimumFractionDigits: 0,
  })
}

type Props = { show: Show; open: () => void }
type SaveProps = { saved: boolean; toggle: () => void }

export function Spotlight({ show, open, step, slide, count }: Props & {
  step: (n: number) => void; slide: number; count: number
}) {
  return <section className="hero" aria-label="Featured events">
    <img src={'/images/' + show.image + '.jpg'} alt="" fetchPriority="high" />
    <div className="feature" aria-live="polite">
      <div className="eyebrow"><AudioLines size={17} /> Featured &nbsp;/&nbsp; {show.category}</div>
      <h1>{show.title}</h1>
      <div className="facts"><span><CalendarDays />{when(show, true)}</span><span><MapPin />{show.venue}</span></div>
      <button className="primary" onClick={open}>View details <ArrowRight size={18} /></button>
    </div>
    {count > 1 && <div className="controls">
      <span>0{slide + 1} <b>/ 0{count}</b></span>
      <button className="circle" aria-label="Previous event" onClick={() => step(-1)}><ChevronLeft /></button>
      <button className="circle" aria-label="Next event" onClick={() => step(1)}><ChevronRight /></button>
    </div>}
  </section>
}

export function EventCard({ show, open, saved, toggle }: Props & SaveProps) {
  return <article>
    <button className="card" onClick={open}>
      <img src={'/images/' + show.image + '.jpg'} alt="" loading="lazy" />
      <small>{when(show)} · {show.category}</small>
      <strong>{show.title}</strong>
      <span>{show.venue}</span>
      <b>{price(show)} onwards</b>
    </button>
    <button className="circle save" onClick={toggle} aria-label={(saved ? 'Unsave ' : 'Save ') + show.title}
      aria-pressed={saved}><Heart fill={saved ? 'currentColor' : 'none'} /></button>
  </article>
}

export function Details({ show, saved, toggle, close }: SaveProps & { show: Show; close: () => void }) {
  return <Dialog close={close}>
    <img className="cover" src={'/images/' + show.image + '.jpg'} alt="" />
    <div className="details">
      <small>{show.category} · {show.admission === 'GENERAL' ? 'General admission' : 'Reserved seating'}</small>
      <h2 id="dialog-title">{show.title}</h2>
      <p>{show.description}</p>
      <div className="facts"><span><CalendarDays />{when(show, true)}</span><span><MapPin />{show.venue}, {show.city}</span></div>
      <p>From {price(show)} · Demo event, sales closed</p>
      <button className="primary" onClick={toggle}><Heart size={18} fill={saved ? 'currentColor' : 'none'} />
        {saved ? 'Remove from saved' : 'Save event'}</button>
    </div>
  </Dialog>
}
