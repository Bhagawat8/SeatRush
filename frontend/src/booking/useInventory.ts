import { useCallback, useEffect, useRef, useState } from 'react'

export type Unit = {
  unit: number
  label: string
  tier: string
  pricePaise: number
  accessible:boolean
  aisleBefore:boolean
  centerOffset:number
  state: 'AVAILABLE' | 'HELD' | 'BOOKED'
  mine: string | null
  expiresAt: string | null
}
type Inventory = { units: Unit[]; serverTime: string }

export function useInventory(show: number, account: string | null, onUpdate: (units: Unit[]) => void) {
  const [snapshot, setSnapshot] = useState<Inventory>()
  const [live, setLive] = useState(false)
  const [offline, setOffline] = useState(false)
  const [now, setNow] = useState(Date.now)
  const listener = useRef(onUpdate)
  useEffect(() => { listener.current = onUpdate }, [onUpdate])
  const offset = useRef(0)
  const version = useRef(0)
  const invalidate = useCallback(() => { ++version.current }, [])
  const path = '/api/shows/' + show

  // Never allow an old response to replace a newer inventory snapshot.
  const refresh = useCallback(async () => {
    const request = ++version.current
    try {
      const response = await fetch(path + '/inventory', { cache: 'no-store', signal: AbortSignal.timeout(8000) })
      if (!response.ok) throw new Error()
      const data: Inventory = await response.json()
      if (request !== version.current) return
      offset.current = Date.parse(data.serverTime) - Date.now()
      setNow(Date.now() + offset.current)
      setOffline(false)
      setSnapshot(data)
      listener.current(data.units)
    } catch {
      if (request === version.current) setOffline(true)
    }
  }, [path])

  useEffect(() => {
    const stream = new EventSource(path + '/stream')
    stream.addEventListener('refresh', () => { setLive(true); void refresh() })
    stream.onerror = () => setLive(false)
    void refresh()
    window.addEventListener('focus', refresh)
    const fallback = window.setInterval(() => {
      if (stream.readyState !== EventSource.OPEN) void refresh()
    }, 12000)
    const tick = window.setInterval(() => setNow(Date.now() + offset.current), 500)
    return () => {
      invalidate()
      stream.close()
      clearInterval(fallback)
      clearInterval(tick)
      window.removeEventListener('focus', refresh)
    }
  }, [refresh, path, account, invalidate])

  useEffect(() => {
    if (!snapshot) return
    const expiry = Math.min(...snapshot.units.filter(u => u.expiresAt).map(u => Date.parse(u.expiresAt!)))
    if (!Number.isFinite(expiry)) return
    const timer = setTimeout(refresh, Math.max(100, expiry - Date.now() - offset.current + 75))
    return () => clearTimeout(timer)
  }, [snapshot, refresh])

  return { units: snapshot?.units, refresh, live, offline, now }
}

export async function mutate(path: string, csrf: string, body?: object, method = 'POST') {
  const response = await fetch('/api/' + path, {
    method, headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': csrf },
    body: body ? JSON.stringify(body) : undefined,
    signal: AbortSignal.timeout(12000),
  })
  if (response.status === 403 || response.status === 401) throw new Error('Session expired. Reload to sign in again.')
  if (response.status === 409) throw new Error('Availability changed or your hold expired. Check the updated selection.')
  if (!response.ok) throw new Error('Could not complete this request. Check the latest availability.')
  return await response.json() as { id: string; state: string; totalPaise: number }
}
