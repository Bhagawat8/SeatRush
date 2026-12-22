import { useState } from 'react'
import { ArrowRight, CalendarDays, ChevronLeft, ChevronRight, Heart, MapPin } from 'lucide-react'
import { dateLabel, day, price, time, unique, type Listing } from './catalog'

export type SaveProps = { saved: boolean; toggle: () => void }

export function Spotlight({ featured, link }: { featured: Listing[]; link: (slug: string) => string }) {
  const [slide, setSlide] = useState(0)
  const { first, venues } = featured[slide] ?? featured[0]
  function step(by: number) {
    setSlide((slide + by + featured.length) % featured.length)
  }
  return <section className="hero" aria-label="Featured events">
    <img key={first.slug} src={'/images/' + first.image + '.jpg'} alt="" fetchPriority="high" />
    <div className="feature" aria-live="polite">
      <div className="eyebrow"><i /> Spotlight <span>/</span> {first.category}</div>
      <h1>{first.title}</h1>
      <div className="facts">
        <span><CalendarDays />{dateLabel(first)} · {time(first)}</span>
        <span><MapPin />{venues.length === 1 ? first.venue : venues.length + ' theatres'}, {first.city}</span>
      </div>
      <a className="action" href={link(first.slug)}>View details <ArrowRight size={18} /></a>
    </div>
    {featured.length > 1 && <div className="controls">
      <button className="circle" aria-label="Previous event" onClick={() => step(-1)}><ChevronLeft /></button>
      {featured.map(({ first: item }, i) => <button key={item.slug} className="thumb"
        aria-label={'Feature ' + item.title} aria-pressed={slide === i} onClick={() => setSlide(i)}>
        <img src={'/images/' + item.image + '.jpg'} alt="" />
      </button>)}
      <button className="circle" aria-label="Next event" onClick={() => step(1)}><ChevronRight /></button>
    </div>}
  </section>
}

export function EventCard({ listing, href, saved, toggle }: SaveProps & { listing: Listing; href: string }) {
  const { first, venues, minimum, slots } = listing
  const dates = unique(slots.map(day)).length
  return <article>
    <a className="card" href={href}>
      <div className="poster">
        <img src={'/images/' + first.image + '.jpg'} alt="" loading="lazy" />
        <span>{first.category}</span>
      </div>
      <small>{dateLabel(first)}{dates > 1 ? ' + ' + (dates - 1) + (dates === 2 ? ' more date' : ' more dates') : ' · ' + time(first)}</small>
      <strong>{first.title}</strong>
      <span><MapPin size={15} />{first.venue}{venues.length > 1 && ' + ' + (venues.length - 1) + ' more'}</span>
      <b>{price(minimum)} <em>onwards</em></b>
    </a>
    <button className="circle save" onClick={toggle} aria-label={(saved ? 'Unsave ' : 'Save ') + first.title}
      aria-pressed={saved}><Heart fill={saved ? 'currentColor' : 'none'} /></button>
  </article>
}
