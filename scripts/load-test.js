import http from 'k6/http'
import { check } from 'k6'
import { Counter, Rate, Trend } from 'k6/metrics'

const BASE = (__ENV.API_BASE || 'http://127.0.0.1:18081').replace(/\/$/, '')
const requestedShow = Number(__ENV.SHOW_ID)
const valid = new Rate('seat_race_valid')
const created = new Counter('seat_race_created')
const latency = new Trend('same_seat_latency')

http.setResponseCallback(http.expectedStatuses(200, 204, 409))

export const options = {
  setupTimeout: '2m',
  scenarios: { same_seat: { executor: 'per-vu-iterations', vus: 10, iterations: 1, maxDuration: '45s' } },
  thresholds: {
    seat_race_valid: ['rate==1'],
    seat_race_created: ['count==1'],
    same_seat_latency: ['p(95)<5000'],
  },
}

export function setup() {
  const jar = http.cookieJar()
  const anonymous = http.get(BASE + '/api/session', { tags: { name: 'session-setup' } })
  if (anonymous.status !== 200) throw new Error('Could not load the demo session.')
  if (!anonymous.json('csrf')) throw new Error('The CSRF token is missing.')

  const shows = http.get(BASE + '/api/shows?city=Pune', { tags: { name: 'catalogue-setup' } })
  if (shows.status !== 200) throw new Error('Could not load Pune shows.')
  let selected
  for (const show of shows.json()) {
    if (show.admission !== 'RESERVED' || (requestedShow && show.id !== requestedShow)) continue
    const inventory = http.get(BASE + '/api/shows/' + show.id + '/inventory', { tags: { name: 'inventory-setup' } })
    if (inventory.status !== 200) continue
    const unit = inventory.json('units').find(seat => seat.state === 'AVAILABLE' && !seat.accessible)
    if (unit) { selected = { showId: show.id, unitId: unit.unit }; break }
  }
  if (!selected) throw new Error('No available reserved seat was found in the local demo.')

  const sessions = []
  try {
    for (let i = 0; i < 10; i++) {
      jar.clear(BASE)
      const guest = http.get(BASE + '/api/session', { tags: { name: 'guest-session-setup' } })
      if (guest.status !== 200) throw new Error('Could not start a temporary session.')
      const guestCsrf = guest.json('csrf')
      if (!guestCsrf) throw new Error('The temporary session is missing its CSRF token.')
      const account = http.post(BASE + '/api/accounts/demo', null, {
        headers: { 'X-CSRF-TOKEN': guestCsrf },
        tags: { name: 'demo-setup' },
      })
      if (account.status !== 200 && account.status !== 204) throw new Error('Could not create a temporary user.')
      const cookieName = account.cookies.SEATRUSH?.[0] ? 'SEATRUSH' : 'SESSION'
      const cookie = account.cookies[cookieName]?.[0]?.value
      if (!cookie) throw new Error('The authenticated session cookie is missing.')
      const current = http.get(BASE + '/api/session', { tags: { name: 'authenticated-setup' } })
      if (current.status !== 200) throw new Error('The temporary user could not sign in.')
      sessions.push({ cookieName, cookie, csrf: current.json('csrf') })
    }
  } catch (error) {
    teardown({ sessions })
    throw error
  }
  return { ...selected, sessions }
}

function cleanup(session, data) {
  const cookies = { [session.cookieName]: session.cookie }
  const inventory = http.get(BASE + '/api/shows/' + data.showId + '/inventory', {
    cookies,
    tags: { name: 'cleanup-inventory' },
  })
  if (inventory.status === 200) {
    const ownHold = inventory.json('units').find(unit => unit.unit === data.unitId && unit.mine)
    if (ownHold) {
      const release = http.del(BASE + '/api/holds/' + ownHold.mine, null, {
        cookies,
        headers: { 'X-CSRF-TOKEN': session.csrf },
        tags: { name: 'release-test-hold' },
      })
      check(release, { 'temporary hold released': r => r.status === 200 || r.status === 204 })
    }
  }
  const response = http.del(BASE + '/api/accounts/profile', JSON.stringify({ password: '' }), {
    cookies,
    headers: { 'X-CSRF-TOKEN': session.csrf, 'Content-Type': 'application/json' },
    tags: { name: 'demo-cleanup' },
  })
  if (response.status !== 200 && response.status !== 204) console.log('demo cleanup returned HTTP ' + response.status)
  check(response, { 'temporary user removed': r => r.status === 200 || r.status === 204 })
}

export default function (data) {
  const session = data.sessions[__VU - 1]
  const requestId = '00000000-0000-4000-8000-' + String(__VU).padStart(12, '0')
  const started = Date.now()
  const held = http.post(BASE + '/api/shows/' + data.showId + '/holds',
    JSON.stringify({ requestId, units: [data.unitId], quantity: 0 }), {
      cookies: { [session.cookieName]: session.cookie },
      headers: { 'X-CSRF-TOKEN': session.csrf, 'Content-Type': 'application/json' },
      tags: { name: 'same-seat-hold' },
    })
  latency.add(Date.now() - started)
  const accepted = held.status === 200 || held.status === 409
  if (!accepted) console.log('hold request returned HTTP ' + held.status)
  valid.add(accepted)
  if (!check(held, { 'same-seat contention returns success or conflict': () => accepted })) return
  if (held.status === 200) created.add(1)
}

export function teardown(data) {
  for (const session of data.sessions) cleanup(session, data)
}
