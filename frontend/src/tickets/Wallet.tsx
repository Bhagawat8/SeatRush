import { useEffect, useRef, useState } from 'react'
import { QRCodeCanvas } from 'qrcode.react'
import { ChevronLeft, ChevronRight, Download, Mail, Ticket } from 'lucide-react'
import { read } from '../api'
import type { Order } from '../booking/payments'
import { dateLabel, time } from '../catalog'
import { Dialog } from '../Dialog'
import './Tickets.css'

type Pass = { label: string; tier: string; code: string | null; admittedAt: string | null; ended: boolean }
type Confirmation = { subject: string; body: string; recipient: string; state: keyof typeof mailStatus }
type Data = { passes: Pass[]; mail: Confirmation | null }

const mailStatus = {
  SENT: 'Confirmation sent', PREVIEW: 'Confirmation email · Local preview',
  FAILED: 'Email failed · View a copy', PENDING: 'Confirmation queued', SKIPPED: 'Email skipped',
}

function ticketImage(qr: HTMLCanvasElement, order: Order, pass: Pass) {
  const canvas = document.createElement('canvas')
  canvas.width = 900
  canvas.height = 1280
  const pen = canvas.getContext('2d')!
  pen.fillStyle = '#ffffff'
  pen.fillRect(0, 0, 900, 1280)
  pen.fillStyle = '#4923be'
  pen.fillRect(0, 0, 900, 265)
  function line(value: string, y: number, size: number, color = '#171623') {
    pen.textAlign = 'center'
    pen.fillStyle = color
    pen.font = 'bold ' + size + 'px sans-serif'
    pen.fillText(value, 450, y, 810)
  }
  line('SeatRush   /   DEMO TICKET', 70, 27, '#ece3ff')
  line(order.title, 153, 53, 'white')
  line(dateLabel(order, { dateStyle: 'full' }) + ' · ' + time(order) + ' IST', 219, 32, 'white')
  line(order.venue + ', ' + order.city, 346, 34)
  line(pass.tier + '   /   ' + pass.label, 427, 47)
  pen.drawImage(qr, 130, 460, 640, 640)
  line('Show ' + order.showId + '   ·   Ref ' + order.id.slice(0, 8).toUpperCase(), 1152, 31)
  line('Single entry only. Keep this code private.', 1212, 28, '#595765')
  return canvas.toDataURL('image/png')
}

function saveTicket(qr: HTMLCanvasElement, order: Order, pass: Pass) {
  const link = document.createElement('a')
  link.download = 'SeatRush-' + order.slug + '-' + pass.label + '.png'
  link.href = ticketImage(qr,order,pass)
  link.click()
}

export function Wallet({ order, close, used }: { order: Order; close: () => void; used: () => void }) {
  const [data, setData] = useState<Data>()
  const [index, setIndex] = useState(0)
  const [error, setError] = useState(false)
  const canvas = useRef<HTMLCanvasElement>(null)
  const group = useRef<HTMLDivElement>(null)
  const [note, setNote] = useState('')
  const valid = data?.passes.filter(p=>p.code) ?? []
  async function save(offline:boolean) {
    try {
      const pages = valid.map((p,i)=>ticketImage(group.current!.querySelectorAll('canvas')[i],order,p))
      if(!offline) return await (await import('../booking/receipt')).bundle(pages,order.id)
      await navigator.serviceWorker.register('/sw.js')
      await navigator.serviceWorker.ready
      const saved = JSON.parse(sessionStorage.getItem('passes') || '{}')
      saved[order.id] = {pages, until:Date.parse(order.startsAt)+12*3600000}
      sessionStorage.setItem('passes',JSON.stringify(saved))
      setNote('Saved for this tab only. Keep it open. Revisit My bookings offline.')
    } catch { setNote('Could not save tickets. Try downloading each ticket separately.') }
  }
  const pass = data?.passes[index]
  const mail = data?.mail

  useEffect(() => {
    let active = true
    let timer = 0
    async function refresh() {
      try {
        const next = await read<Data>('checkout/' + order.id + '/tickets')
        if (!active) return
        setError(false)
        setData(next)
        if(next.passes.some(p=>!p.code)) {
          const saved=JSON.parse(sessionStorage.getItem('passes') || '{}')
          if(saved[order.id] && saved[order.id].pages.length!==next.passes.filter(p=>p.code).length){
            delete saved[order.id]
            sessionStorage.setItem('passes',JSON.stringify(saved))
            setNote('')
          }
        }
        if (next.passes.some(p => p.admittedAt)) used()
      } catch {
        if (active) setError(true)
      }
      if (active) timer = window.setTimeout(refresh, 8000)
    }
    void refresh()
    return () => { active = false; clearTimeout(timer) }
  }, [order.id, used])

  return <Dialog close={close}>
    <div className="wallet">
      <div className="pass-head" style={{ backgroundImage: 'linear-gradient(100deg, #191132f5, #22144491), url(/images/' + order.image + '.jpg)' }}>
        <span><Ticket size={16} />SeatRush · Demo ticket</span>
        <h2 id="dialog-title">{order.title}</h2>
        <b>{dateLabel(order)} · {time(order)} IST</b>
        <div>{order.venue}, {order.city} · Show {order.showId}</div>
      </div>
      {error ? <p role="alert">Ticket unavailable. Close and refresh My bookings.</p> :
        !data || !pass ? <p role="status">Loading tickets…</p> :
        <div className="pass-body">
          <div className="pass-switch">
            <button className="circle" aria-label="Previous ticket" disabled={!index} onClick={() => setIndex(index - 1)}><ChevronLeft /></button>
            <div aria-live="polite"><small>Ticket {index + 1} of {data.passes.length}</small>
              <strong>{pass.tier} · {pass.label}</strong></div>
            <button className="circle" aria-label="Next ticket" disabled={index + 1 === data.passes.length} onClick={() => setIndex(index + 1)}><ChevronRight /></button>
          </div>
          {pass.code ? <>
            <QRCodeCanvas ref={canvas} value={pass.code} level="M" marginSize={4} size={640} title="Single entry QR code" />
            <small>One entry only · Keep this code private</small>
            <button className="primary" onClick={() => canvas.current && saveTicket(canvas.current, order, pass)}>
              <Download size={17} />Download ticket
            </button>
          </> : <div className="pass-ended" role="status">{pass.admittedAt ? 'Already admitted · ' + time({ startsAt: pass.admittedAt }) + ' IST' : 'Show ended'}</div>}
          {!!valid.length && <div className="pass-extra">
            <div hidden ref={group}>{valid.map(p=><QRCodeCanvas key={p.label} value={p.code!} level="M" marginSize={4} size={640}/>)}</div>
            {valid.length>1 && <button className="link" onClick={()=>save(false)}>Download all (PDF)</button>}
            {'serviceWorker' in navigator && <button className="link" onClick={()=>save(true)}>Save offline in this tab</button>}
            {note && <small role="status">{note}</small>}
          </div>}
          {mail && <details>
            <summary><Mail size={15} />{mailStatus[mail.state]}</summary>
            <div><b>{mail.subject}</b><p>To {mail.recipient}</p>{mail.body}</div>
          </details>}
        </div>}
    </div>
  </Dialog>
}
