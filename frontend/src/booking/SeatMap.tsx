import { useState } from 'react'
import { Accessibility, Check, Clock3, Minus, Plus, X } from 'lucide-react'
import { price, unique } from '../catalog'
import type { Unit } from './useInventory'

type SeatProps = {
  units: Unit[]
  selected: number[]
  toggle: (id: number) => void
  pick: (ids:number[])=>void
  locked: boolean
  front: string
}

const rowOf = (u:Unit) => u.label.replace(/\d+$/, '')

export function SeatMap({ units, selected, toggle, locked, front, pick }: SeatProps) {
  const [group, setGroup] = useState(2)
  const best = units.map((_,i)=>units.slice(i,i+group)).filter(block=>block.length===group
    && block.every((seat,i)=>seat.state==='AVAILABLE' && !seat.accessible && (!i ||
      (!seat.aisleBefore && rowOf(seat)===rowOf(block[0]) && seat.unit===block[0].unit+i))))
    .sort((a,b)=>a[0].pricePaise-b[0].pricePaise || Math.abs(a[0].centerOffset+group-1)-Math.abs(b[0].centerOffset+group-1))[0]
  return <div className="auditorium">
    <div className="legend">
      {['Available', 'Selected', 'Held', 'Booked'].map(state =>
        <span key={state}><i className={state.toLowerCase()} />{state}</span>)}
    </div>
    <div className="best-seats">
      <label>Group size <select value={group} disabled={locked} onChange={e=>setGroup(Number(e.target.value))}>
        {[1,2,3,4,5,6].map(n=><option key={n}>{n}</option>)}</select></label>
      <button className="link" disabled={locked || !best} onClick={()=>pick(best.map(u=>u.unit))}>Best available</button>
      <small><Accessibility size={16} /> Wheelchair space</small>
    </div>
    {!best && !locked && <p role="status">No adjacent block for this group. Try a smaller group.</p>}
    {selected.length===6 && <p role="status">Maximum 6 seats per booking reached.</p>}
    <div className="screen">{front}</div>
    {unique(units.map(u => u.tier)).map(tier => {
      const section = units.filter(u => u.tier === tier)
      return <section className="tier" key={tier} aria-label={tier}>
        <h3>{tier} <span>· {price(section[0].pricePaise)}</span></h3>
        {unique(section.map(rowOf)).map(row =>
          <div className="seat-row" key={row}>
            <b>{row}</b>
            {section.filter(u => rowOf(u) === row).map(unit => {
              const picked = selected.includes(unit.unit)
              const booked = unit.state === 'BOOKED'
              const held = unit.state === 'HELD'
              const state = picked ? 'Selected' : booked ? 'Booked' : held ? 'Held' : 'Available'
              return <button key={unit.unit} className={'seat ' + state.toLowerCase() + (unit.aisleBefore ? ' aisle' : '')}
                disabled={locked || held || booked || (!picked && selected.length >= 6)}
                aria-pressed={picked} aria-label={unit.label + ' · ' + state + ' · ' + price(unit.pricePaise) + (unit.accessible ? ' · Wheelchair space' : '')}
                onClick={() => toggle(unit.unit)}>
                {picked ? <Check /> : held ? <Clock3 /> : booked ? <X /> : unit.accessible ? <Accessibility size={16} /> : unit.label.slice(row.length)}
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
