import { Check, Clock3, Minus, Plus, X } from 'lucide-react'
import { price, unique } from '../catalog'
import type { Unit } from './useInventory'

type SeatProps = {
  units: Unit[]
  selected: number[]
  toggle: (id: number) => void
  locked: boolean
  front: string
}

export function SeatMap({ units, selected, toggle, locked, front }: SeatProps) {
  return <div className="auditorium">
    <div className="legend">
      {['Available', 'Selected', 'Held', 'Booked'].map(state =>
        <span key={state}><i className={state.toLowerCase()} />{state}</span>)}
    </div>
    <div className="screen">{front}</div>
    {unique(units.map(u => u.tier)).map(tier => {
      const section = units.filter(u => u.tier === tier)
      return <section className="tier" key={tier} aria-label={tier}>
        <h3>{tier} <span>· {price(section[0].pricePaise)}</span></h3>
        {unique(section.map(u => u.label[0])).map(row =>
          <div className="seat-row" key={row}>
            <b>{row}</b>
            {section.filter(u => u.label[0] === row).map(unit => {
              const picked = selected.includes(unit.unit)
              const booked = unit.state === 'BOOKED'
              const held = unit.state === 'HELD'
              const state = picked ? 'Selected' : booked ? 'Booked' : held ? 'Held' : 'Available'
              return <button key={unit.unit} className={'seat ' + state.toLowerCase()}
                disabled={locked || held || booked || (!picked && selected.length >= 6)}
                aria-pressed={picked} aria-label={unit.label + ' · ' + state + ' · ' + price(unit.pricePaise)}
                onClick={() => toggle(unit.unit)}>
                {picked ? <Check /> : held ? <Clock3 /> : booked ? <X /> : unit.label.slice(1)}
              </button>
            })}
            <b aria-hidden="true">{row}</b>
          </div>)}
      </section>
    })}
  </div>
}

export function Quantity({ count, left, set, locked, cost }: {
  count: number; left: number; set: (n: number) => void; locked: boolean; cost: number
}) {
  return <section className="quantity">
    <h3>General admission</h3>
    <p>Unassigned entry · {price(cost)} per person</p>
    <div>
      <button aria-label="Remove ticket" disabled={locked || count <= 1} onClick={() => set(count - 1)}><Minus /></button>
      <strong>{count}</strong>
      <button aria-label="Add ticket" disabled={locked || count >= Math.min(left, 6)} onClick={() => set(count + 1)}><Plus /></button>
    </div>
  </section>
}
