// Read-only checks for either a local container or a deployed HTTPS service.
import assert from 'node:assert/strict'

const base = new URL(process.argv[2] ?? 'http://127.0.0.1:18080')
assert.ok(base.protocol === 'https:' || (base.protocol === 'http:' && base.hostname === '127.0.0.1'))
assert.equal(base.href, base.origin + '/')

async function get(path, expected = 200) {
  const response = await fetch(new URL(path, base), { redirect: 'manual', signal: AbortSignal.timeout(30000) })
  assert.equal(response.status, expected, path + ' returned ' + response.status)
  return response
}

for (const probe of ['readiness', 'liveness']) {
  const health = await (await get('/actuator/health/' + probe)).json()
  assert.equal(health.status, 'UP')
  assert.equal(health.components, undefined)
  assert.equal(health.details, undefined)
}
const home = await get('/')
assert.match(home.headers.get('content-security-policy') ?? '', /frame-ancestors 'none'/)
assert.equal(home.headers.get('referrer-policy'), 'no-referrer')
assert.equal(home.headers.get('x-content-type-options'), 'nosniff')
const html = await home.text()
const script = html.match(/src="(\/assets\/[^"]+\.js)"/)?.[1]
assert.ok(script, 'Expected the Vite release bundle')
assert.match((await get(script)).headers.get('content-type') ?? '', /javascript/)
for (const route of ['/events/orbit', '/bookings', '/gate', '/admin']) {
  assert.equal(await (await get(route)).text(), html, route)
}
const session = await get('/api/session')
const cookie = session.headers.get('set-cookie') ?? ''
assert.match(cookie, /HttpOnly/i)
assert.match(cookie, /SameSite=Lax/i)
if (base.protocol === 'https:') assert.match(cookie, /; Secure/i)
assert.ok((await session.json()).csrf)
const shows = await (await get('/api/shows?city=Pune')).json()
assert.ok(shows.length > 0, 'Empty Pune demo programme')
for (const path of ['/api/admin/overview', '/api/checkout', '/actuator/env', '/actuator/metrics']) {
  await get(path, 401)
}

for (const path of ['/.env', '/nonexistent-page', '/a/path/that/is/missing']) {
  const missing = await get(path, 404)
  assert.match(await missing.text(), /Back to events/)
}
assert.match(home.headers.get('content-security-policy'), /font-src 'self' data:/)

console.log('SeatRush smoke checks passed on ' + base.origin)
