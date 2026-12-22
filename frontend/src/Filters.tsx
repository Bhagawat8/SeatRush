import { useState } from 'react'
import { ArrowUpDown, Clapperboard, Drama, LayoutGrid, Mic, Music, Palette, SlidersHorizontal, Trophy, X } from 'lucide-react'
import { budgets, dateLabel, day, defaults, facets, groupShows, matching, periods, unique, type Filters } from './catalog'
import type { Show } from './api'
import { Dialog } from './Dialog'

const categories = { All: LayoutGrid, Movies: Clapperboard, Concerts: Music, Sports: Trophy, Theatre: Drama, Comedy: Mic, Workshops: Palette }
type Props = { shows: Show[]; filters: Filters; set: (filters: Filters) => void }

function FilterDialog({ shows, filters, set, close }: Props & { close: () => void }) {
  const [draft, edit] = useState(filters)
  const dates = unique(shows.map(day))
  const count = groupShows(matching(shows, draft)).length
  const options = [
    ['period', 'Showtime', periods],
    ['budget', 'Ticket price', Object.keys(budgets)],
    ['language', 'Language', unique(shows.map(s => s.language)).filter(x => x !== 'Live match')],
    ['format', 'Format', unique(shows.map(s => s.presentation))],
  ] as const
  return <Dialog close={close}>
    <div className="filter-panel">
      <h2 id="dialog-title">Filters</h2>
      <div className="filter-scroll"><label>Event date
        <select id="filter-date" name="date" value={draft.date} onChange={e => edit({ ...draft, date: e.target.value })}>
          <option value="">All dates</option>
          {dates.map(d => <option key={d} value={d}>{dateLabel(shows.find(s => day(s) === d)!)}</option>)}
        </select>
      </label>
      {options.map(([key, name, values]) => <fieldset key={key}>
        <legend>{name}</legend>
        {key === 'period' && <p>Before 12 PM · 12–5 PM · 5–9 PM · 9 PM onwards</p>}
        {values.map(value => <button key={value} aria-pressed={draft[key] === value}
          onClick={() => edit({ ...draft, [key]: draft[key] === value ? '' : value })}>{value}</button>)}
      </fieldset>)}
      </div>
      <div className="filter-actions">
        <button className="link" onClick={() => edit({ ...defaults, category: filters.category, q: filters.q, sort: filters.sort })}>Reset filters</button>
        <button className="primary" onClick={() => { set(draft); close() }}>Show {count} {count === 1 ? 'event' : 'events'}</button>
      </div>
    </div>
  </Dialog>
}

export function Toolbar({ filters, set, shows }: Props) {
  const [open, setOpen] = useState(false)
  const active = facets.filter(key => filters[key])
  const dateMatch = shows.find(s => day(s) === filters.date)
  return <>
    <div className="toolbar">
      <div className="filters" role="group" aria-label="Categories">
        {Object.entries(categories).map(([name, Icon]) =>
          <button key={name} aria-pressed={filters.category === name} onClick={() => set({ ...filters, category: name })}>
            <Icon size={17} />{name}
          </button>)}
      </div>
      <div className="tools">
        <button onClick={() => setOpen(true)}><SlidersHorizontal size={17} />Filters{active.length > 0 && <b>{active.length}</b>}</button>
        <label><ArrowUpDown size={16} />{filters.sort}
          <select id="sort-events" name="sort" aria-label="Sort events" value={filters.sort} onChange={e => set({ ...filters, sort: e.target.value })}>
            {['Soonest', 'Lowest price', 'Highest price', 'A–Z'].map(sort => <option key={sort}>{sort}</option>)}
          </select>
        </label>
      </div>
    </div>
    {active.length > 0 && <div className="applied">
      {active.map(key => <button key={key} onClick={() => set({ ...filters, [key]: '' })}>
        {key === 'date' ? (dateMatch ? dateLabel(dateMatch) : filters.date) : filters[key]}<X size={14} />
      </button>)}
      <button className="link" onClick={() => set({ ...defaults, q: filters.q, category: filters.category, sort: filters.sort })}>Clear filters</button>
    </div>}
    {open && <FilterDialog shows={shows} filters={filters} set={set} close={() => setOpen(false)} />}
  </>
}
