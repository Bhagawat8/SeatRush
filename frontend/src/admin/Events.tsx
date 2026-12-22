import { useState } from 'react'
import { CalendarPlus, ChevronRight, ExternalLink, Pencil, Trash2, X } from 'lucide-react'
import { dateLabel, eventLink, price, time } from '../catalog'
import { Dialog } from '../Dialog'
import { categories, covers, statuses, type EventInfo, type Row, type Save, type Snapshot } from './model'

type Action = { kind: 'new' | 'venue' } | { kind: 'edit' | 'schedule' | 'publish' | 'archive'; event: EventInfo }
  | { kind: 'remove'; event: EventInfo; show: Row }

function Fields({ event }: { event?: EventInfo }) {
  const [image, choose] = useState(event?.image ?? covers[0])
  return <>
    <label className="wide">Event title<input name="title" required maxLength={80} defaultValue={event?.title} readOnly={event?.hasHistory} /></label>
    <label>Category<select name="category" defaultValue={event?.category}>
      {(event?.hasHistory ? [event.category] : categories).map(c => <option key={c}>{c}</option>)}</select></label>
    <label>Genre<input name="genre" required maxLength={48} placeholder="Indie rock" defaultValue={event?.genre} /></label>
    <label>Duration in minutes<input type="number" name="durationMinutes" required min={10} max={720} defaultValue={event?.durationMinutes ?? 120} readOnly={event?.hasShows} /></label>
    <label>Audience<input name="audience" required maxLength={36} defaultValue={event?.audience ?? 'All ages'} /></label>
    <label className="wide">Description<textarea name="description" required maxLength={600} rows={3} defaultValue={event?.description} /></label>
    <label className="wide">Highlights (optional)<textarea name="highlights" maxLength={900} rows={2} defaultValue={event?.highlights} /></label>
    <div className="wide">Cover artwork<div className="ops-covers">
      {covers.map(c => <button key={c} type="button" aria-pressed={image === c} aria-label={'Use ' + c + ' cover'} onClick={() => choose(c)}>
        <img src={'/images/' + c + '.jpg'} alt="" /></button>)}
    </div></div>
    <label className="wide">Or upload a cover · JPEG or PNG, 2 MB max<input name="upload" type="file" accept="image/jpeg,image/png" /></label>
    <input type="hidden" name="image" value={image} />
    {event?.hasShows && <small className="wide">Scheduling locks the duration. A reservation also locks the title and category.</small>}
  </>
}

function Schedule({ data }: { data: Snapshot }) {
  const [reserved, select] = useState(false)
  return <>
    <label className="wide">Venue<select name="venueId" required defaultValue=""><option value="" disabled>Choose a venue</option>
      {data.venues.map(v => <option key={v.id} value={v.id}>{v.name}, {v.city}</option>)}</select></label>
    <label className="wide">Start time (IST)<input name="startsAt" type="datetime-local" required min={data.today + 'T00:00'} /></label>
    <label>Admission<select name="admission" onChange={e => select(e.target.value === 'RESERVED')}>
      <option value="GENERAL">General admission</option><option value="RESERVED">Reserved seating</option></select></label>
    <label>Capacity<input key={String(reserved)} type="number" name="capacity" min={1} max={2000} required defaultValue={reserved ? 80 : 120} /></label>
    <label>Base price (₹)<input type="number" required min={10} max={100000} step=".01" name="price" defaultValue={499} /></label>
    <label>Consecutive days<input type="number" name="repeat" defaultValue={1} min={1} max={14} required /></label>
    <label>Language<input name="language" maxLength={32} required defaultValue="English" /></label>
    <label className="wide">Format<input name="presentation" required maxLength={40} defaultValue="Live" /></label>
    <small className="wide">{reserved ? 'Uses this auditorium’s row width and aisle. Comfort adds ₹50 and Premium adds ₹100. ' : ''}Discovery displays the next 30 days.</small>
  </>
}

const titles = { venue:'Add auditorium', new: 'Create draft', edit: 'Save changes', schedule: 'Add show', publish: 'Publish event', archive: 'Archive event', remove: 'Remove show' }

function Editor({ action, data, close, save, done }: { action: Action; data: Snapshot; close: () => void; save: Save; done: (slug: string) => void }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const event = 'event' in action ? action.event : undefined
  const kind = action.kind
  async function submit(form: HTMLFormElement) {
    if (busy) return
    setBusy(true)
    setError('')
    const fields = Object.fromEntries(new FormData(form))
    const route = 'events/' + event?.slug
    const version = '?revision=' + event?.revision
    try {
      let slug: string
      if (kind === 'new' || kind === 'edit') {
        const upload = fields.upload
        delete fields.upload
        if(upload instanceof File && upload.size) {
          if (upload.size>2097152) throw new Error('Choose an image under 2 MB.')
          const body = new FormData()
          body.set('file',upload)
          fields.image = await save('covers','POST',body)
        }
        slug = await save(kind === 'new' ? 'events' : route + version, kind === 'new' ? 'POST' : 'PUT',
          { ...fields, durationMinutes: Number(fields.durationMinutes) })
      } else if (kind === 'schedule') {
        const { price: rupees, repeat, ...schedule } = fields
        slug = await save(route + '/shows' + version + '&repeat=' + repeat, 'POST', { ...schedule,
          venueId: Number(fields.venueId), capacity: Number(fields.capacity), startsAt: fields.startsAt + ':00+05:30',
          pricePaise: Math.round(Number(rupees) * 100) })
      } else if (kind === 'venue') {
        await save('venues','POST',{...fields,width:Number(fields.width),aisle:Number(fields.aisle)})
        slug = ''
      } else if (action.kind === 'remove') {
        slug = await save(route + '/shows/' + action.show.id + version, 'DELETE')
      } else {
        slug = await save(route + '/visibility' + version + '&live=' + (kind === 'publish'), 'PUT')
      }
      done(slug)
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Please check your connection.')
      setBusy(false)
    }
  }

  return <Dialog close={() => { if (!busy) close() }}>
    <form className="ops-editor" onSubmit={e => { e.preventDefault(); void submit(e.currentTarget) }}>
      <h2 id="dialog-title">{kind === 'new' ? 'New event' : kind === 'edit' ? 'Edit event' : titles[kind]}</h2>
      {event && <p>{event.title}</p>}
      <div className="ops-fields">
        {(kind === 'new' || kind === 'edit') && <Fields event={event} />}
        {kind === 'venue' && <>
          <label>City<input required name="city" maxLength={48}/></label>
          <label>Neighbourhood<input required name="area" maxLength={80}/></label>
          <label>Venue name<input required name="name" maxLength={80}/></label>
          <label>Auditorium or stand<input required name="auditorium" maxLength={40}/></label>
          <label>Seats per row<input required type="number" min={4} max={24} name="width" defaultValue={12}/></label>
          <label>Aisle after seat (0 for none)<input required type="number" min={0} max={23} name="aisle" defaultValue={6}/></label>
        </>}
        {kind === 'schedule' && <Schedule data={data} />}
      </div>
      {kind === 'publish' && <p>Publish this event and open ticket sales for scheduled shows.</p>}
      {kind === 'archive' && <p>This hides the event and closes sales. Scheduled times stay reserved until you remove the shows.</p>}
      {action.kind === 'remove' && <p>Remove the {time(action.show)} show on {dateLabel(action.show)} at {action.show.venue.name}? This cannot be undone.</p>}
      {error && <p role="alert">{error}</p>}
      <button className="primary" disabled={busy}>{busy ? 'Saving…' : titles[kind]}</button>
    </form>
  </Dialog>
}

export function Events({ data, slots, save, creating, stop }: {
  data: Snapshot; slots: Row[]; save: Save; creating: boolean; stop: () => void
}) {
  const [action, setAction] = useState<Action>()
  const [open, select] = useState('')
  const [search, filter] = useState('')
  const [status, visibility] = useState('')
  const [notice, notify] = useState('')
  const items = data.events.filter(e => (!status || status === e.visibility) &&
    (e.title + ' ' + e.category).toLowerCase().includes(search.trim().toLowerCase()))
  function close() { stop(); setAction(undefined) }
  const modal = creating ? { kind: 'new' as const } : action
  return <>
    <div className="ops-tools">
      <input type="search" aria-label="Search catalogue" placeholder="Find an event" value={search} onChange={e => filter(e.target.value)} />
      <select aria-label="Publication status" value={status} onChange={e => visibility(e.target.value)}>
        <option value="">All statuses</option>
        {Object.entries(statuses).map(([key, name]) => <option key={key} value={key}>{name}</option>)}
      </select>
      <button onClick={()=>setAction({kind:'venue'})}>Add auditorium</button>
      <span>{items.length} events</span>
    </div>
    {notice && <div role="status" className="ops-toast">{notice}<button aria-label="Dismiss" onClick={() => notify('')}><X size={15} /></button></div>}
    {!items.length && <p>No events found.</p>}
    {items.sort((a, b) => Number(b.slug === open) - Number(a.slug === open)).map(event => {
      const shows = slots.filter(s => s.slug === event.slug)
      const expanded = event.slug === open
      const live = event.visibility === 'LIVE'
      return <article key={event.slug} className="ops-card ops-event">
        <button className="ops-trigger" aria-expanded={expanded} onClick={() => { select(expanded ? '' : event.slug); notify('') }}>
          <img src={'/images/' + event.image + '.jpg'} alt="" />
          <span><b>{event.title}</b><small>{event.category} · {shows.length} active or upcoming</small></span>
          <span className={'ops-state ' + event.visibility}>{statuses[event.visibility]}</span><ChevronRight size={18} />
        </button>
        {expanded && <div className="ops-detail">
          <div className="ops-tools">
            <button className="primary" onClick={() => setAction({ kind: 'schedule', event })}><CalendarPlus size={16} />Add show</button>
            <button onClick={() => setAction({ kind: 'edit', event })}><Pencil size={14} />Edit details</button>
            <button onClick={() => setAction({ kind: live ? 'archive' : 'publish', event })}>
              {live ? 'Archive event' : 'Publish event'}</button>
          </div>
          {!shows.length && <p>Schedule a show to open ticket sales.</p>}
          {shows.map(s => <div className="ops-performance" key={s.id}>
            <div><b>{dateLabel(s)} · {time(s)} IST</b><small>{s.venue.name}, {s.venue.city}</small></div>
            <div>#{s.id} · {price(s.pricePaise)}<small>{s.sold} of {s.capacity} sold · {s.held} held</small></div>
            <div className="ops-tools">
              {live && Date.parse(s.startsAt) > Date.parse(data.asOf) && Date.parse(s.startsAt) - Date.parse(data.asOf) < 30 * 86400000 &&
                <a href={eventLink(s.slug, s.venue.city, s.id)} target="_blank" rel="noreferrer" aria-label={'Preview show ' + s.id}><ExternalLink size={17} /></a>}
              {s.removable && <button aria-label={'Remove show ' + s.id} onClick={() => setAction({ kind: 'remove', event, show: s })}><Trash2 size={17} /></button>}
            </div>
          </div>)}
        </div>}
      </article>
    })}
    {modal && <Editor action={modal} data={data} save={save} close={close}
      done={slug => { close(); filter(''); visibility(''); select(slug); notify('Changes saved.') }} />}
  </>
}
