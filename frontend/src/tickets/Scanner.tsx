import { useEffect, useRef, useState } from 'react'
import { Camera, CircleCheck, CircleX, ImageUp, LockKeyhole, ScanLine } from 'lucide-react'
import jsQR from 'jsqr'
import type { Session } from '../api'
import { dateLabel, time } from '../catalog'
import './Tickets.css'

type Show = { id: number; title: string; venue: string; city: string; startsAt: string; admitted: number; total: number }
const verdicts = {
  ADMITTED: 'Admit guest', DUPLICATE: 'Already used', INVALID: 'Invalid ticket', CANCELLED: 'Booking cancelled',
  ENDED: 'Show ended', TOO_EARLY: 'Entry has not opened', WRONG_SHOW: 'Wrong show',
}
type Result = { status: keyof typeof verdicts; label: string | null; admittedAt: string | null }

function decode(source: CanvasImageSource, width: number, height: number, limit: number) {
  const canvas = document.createElement('canvas')
  const factor = Math.min(1, limit / Math.max(width, height))
  canvas.width = Math.round(width * factor)
  canvas.height = Math.round(height * factor)
  const ctx = canvas.getContext('2d')!
  ctx.drawImage(source, 0, 0, canvas.width, canvas.height)
  const pixels = ctx.getImageData(0, 0, canvas.width, canvas.height)
  return jsQR(pixels.data, pixels.width, pixels.height, { inversionAttempts: 'dontInvert' })?.data
}

function CameraFeed({ found, unavailable }: { found: (value: string) => void; unavailable: () => void }) {
  const video = useRef<HTMLVideoElement>(null)
  const handlers = useRef({ found, unavailable })
  useEffect(() => { handlers.current = { found, unavailable } }, [found, unavailable])
  useEffect(() => {
    let stopped = false
    let stream: MediaStream | undefined
    let timer = 0
    const stop = () => {
      stopped = true
      window.clearTimeout(timer)
      stream?.getTracks().forEach(t => t.stop())
    }
    function inspect() {
      const el = video.current
      if (!el || stopped) return
      if (el.readyState >= 2 && el.videoWidth) {
        const value = decode(el, el.videoWidth, el.videoHeight, 720)
        if (value) {
          stop()
          handlers.current.found(value)
          return
        }
      }
      timer = window.setTimeout(inspect, 240)
    }
    async function start() {
      try {
        stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: 'environment' } } })
        if (stopped || !video.current) { stop(); return }
        video.current.srcObject = stream
        await video.current.play()
        inspect()
      } catch {
        if (!stopped) handlers.current.unavailable()
        stop()
      }
    }
    void start()
    return stop
  }, [])
  return <video ref={video} muted playsInline aria-label="Ticket camera" />
}

export function Scanner({ session, signIn }: { session: Session; signIn: () => void }) {
  const key = useRef('')
  const file = useRef<HTMLInputElement>(null)
  const [shows, setShows] = useState<Show[]>()
  const [selected, setSelected] = useState(0)
  const [camera, setCamera] = useState(false)
  const [busy, setBusy] = useState(false)
  const [result, setResult] = useState<Result>()
  const [error, setError] = useState('')
  const show = shows?.find(s => s.id === selected)

  function lock() {
    key.current = ''
    setCamera(false)
    setSelected(0)
    setResult(undefined)
    setShows(undefined)
    setError('')
  }

  async function request<T>(action: string, code?: string): Promise<T> {
    const response = await fetch('/api/gate/' + action, {
      method: code ? 'POST' : 'GET',
      headers: { 'X-Gate-Key': key.current, 'Content-Type': 'application/json', 'X-CSRF-TOKEN': session.csrf },
      body: code ? JSON.stringify({ showId: selected, code }) : undefined,
      signal: AbortSignal.timeout(10000),
    })
    if (response.status === 401 || response.status === 403) lock()
    if (!response.ok) throw new Error()
    return response.json()
  }

  async function unlock(candidate: string) {
    key.current = candidate.trim()
    setError('')
    setBusy(true)
    try {
      setShows(await request<Show[]>('shows'))
    } catch {
      lock()
      setError('Access denied or unavailable. Check your staff key and session.')
    } finally { setBusy(false) }
  }

  async function scan(code: string) {
    setCamera(false)
    setBusy(true)
    setResult(undefined)
    setError('')
    try {
      if (!/^SR1:[a-f0-9]{64}$/.test(code)) {
        setError('This QR code is not a SeatRush ticket.')
        return
      }
      const outcome = await request<Result>('scan', code)
      setResult(outcome)
      if (outcome.status === 'ADMITTED') {
        setShows(previous => previous?.map(s => s.id === selected ? { ...s, admitted: s.admitted + 1 } : s))
      }
    } catch {
      setError('Entry unconfirmed. Keep the gate closed and verify the ticket again.')
    } finally { setBusy(false) }
  }

  async function upload(image: File) {
    setBusy(true)
    setError('')
    setResult(undefined)
    try {
      if (image.size > 12 * 1024 * 1024) throw new Error()
      const bitmap = await createImageBitmap(image)
      let code
      try { code = decode(bitmap, bitmap.width, bitmap.height, 1600) }
      finally { bitmap.close() }
      if (!code) throw new Error()
      await scan(code)
    } catch {
      setError('Could not read a QR code. Try a clear ticket image under 12 MB.')
    } finally { setBusy(false) }
  }

  return <section className="gate">
    <div className="pay-title"><h1>Gate scanner</h1>
      {shows && <button disabled={busy} onClick={lock}><LockKeyhole size={16} />Lock scanner</button>}
    </div>
    {!session.email ? <button className="primary" onClick={signIn}>Sign in for staff access</button>
      : !shows ? <form className="pay-card" onSubmit={e => {
        e.preventDefault()
        const form = e.currentTarget
        void unlock(String(new FormData(form).get('key')))
        form.reset()
      }}>
        <ScanLine size={36} />
        <h2>Staff access</h2>
        <p>Enter the private key for this gate. It stays in this tab until you lock or reload.</p>
        <label>Staff key<input type="password" name="key" autoComplete="off" required /></label>
        <button className="primary" disabled={busy}>Unlock scanner</button>
      </form> : <>
        <label className="gate-select">Showtime
          <select value={selected} disabled={busy || camera} onChange={e => {
            setSelected(Number(e.target.value)); setResult(undefined); setError('')
          }}>
            <option value={0}>Choose a show to check tickets</option>
            {shows.map(s => <option key={s.id} value={s.id}>#{s.id} · {s.title} · {dateLabel(s)}, {time(s)} · {s.venue}, {s.city}</option>)}
          </select>
        </label>
        {show && <article className="pay-card gate-panel">
          <div className="gate-show"><strong>{show.title}</strong><b>{show.admitted} / {show.total} admitted</b></div>
          <p>{show.venue}, {show.city} · {dateLabel(show)} · {time(show)} IST</p>
          <div className="viewfinder">
            {camera ? <CameraFeed found={scan} unavailable={() => {
              setCamera(false); setError('Camera unavailable. Allow camera access or upload a ticket image.')
            }} /> : result ? <div role="status" className={result.status === 'ADMITTED' ? 'valid-pass' : 'rejected-pass'}>
              {result.status === 'ADMITTED' ? <CircleCheck /> : <CircleX />}
              <h2>{verdicts[result.status]}</h2>
              {result.label && <strong>{result.label}</strong>}
              <span>{result.status === 'ADMITTED' ? 'Entry recorded' : 'Do not admit'}
                {result.admittedAt && ' · ' + time({ startsAt: result.admittedAt }) + ' IST'}</span>
            </div> : <div><ScanLine /><b>{busy ? 'Checking ticket…' : 'Ready to scan'}</b>
              <span>A valid scan immediately records entry.</span></div>}
          </div>
          <div className="gate-controls">
            <button className="primary" disabled={busy} onClick={() => {
              setCamera(!camera); setError(''); setResult(undefined)
            }}><Camera size={17} />{camera ? 'Stop camera' : result ? 'Scan next' : 'Start camera'}</button>
            <button disabled={busy || camera} onClick={() => file.current?.click()}><ImageUp size={17} />Upload ticket</button>
            <input hidden aria-label="Ticket image" type="file" ref={file} accept="image/png,image/jpeg,image/webp"
              onChange={e => { const image = e.target.files?.[0]; e.target.value = ''; if (image) void upload(image) }} />
          </div>
        </article>}
      </>}
    {error && <p role="alert">{error}</p>}
  </section>
}
