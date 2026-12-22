import { expect, test, type Page } from '@playwright/test'
import { readFileSync } from 'node:fs'
import { randomUUID } from 'node:crypto'

async function signUp(page: Page) {
  const dialog = page.getByRole('dialog')
  await dialog.getByText('New here? Create account').click()
  await dialog.getByLabel('Email').fill(randomUUID() + '@example.test')
  await dialog.getByLabel('Password',{exact:true}).fill(randomUUID())
  await dialog.getByRole('button', { name: 'Create account', exact: true }).click()
  await expect(dialog).toBeHidden()
}

test('two independent viewers see a hold, release and confirmed booking live', async ({ page, browser }) => {
  test.setTimeout(90000)
  const viewer = await browser.newPage({ viewport: { width: 375, height: 812 } })
  try {
    await page.goto('/events/orbit?city=Pune')
    await page.getByLabel('Show dates').getByRole('button').nth(1).click()
    await page.getByRole('button', { name: /10:00 AM/ }).click()
    await page.getByRole('link', { name: 'Choose seats' }).click()
    await expect(page.getByText('Live availability')).toBeVisible({ timeout: 10000 })
    await viewer.goto(page.url())
    await expect(viewer.getByText('Live availability')).toBeVisible({ timeout: 10000 })
    const seat = page.locator('.seat.available').first()
    const label = (await seat.getAttribute('aria-label'))!.split(' · ')[0]
    const other = viewer.getByRole('button', { name: new RegExp('^' + label + ' ·') })
    await other.click()
    await expect(other).toHaveAccessibleName(/Selected/)
    await seat.click()
    await page.getByText('Sign in to hold').click()
    await signUp(page)
    await page.getByText('Hold for 5 minutes').click()
    await expect(page.getByRole('timer')).toHaveText(/^(5:00|4:\d\d)$/)
    await expect(other).toHaveAccessibleName(/Held/, { timeout: 5000 })
    await expect(other).toBeDisabled()
    await expect(viewer.getByText(/Another viewer took/)).toBeVisible()
    await page.reload()
    await expect(page.getByRole('timer')).toBeVisible()
    await page.getByText('Release hold').click()
    await expect(other).toBeEnabled()
    await page.getByRole('button', { name: new RegExp('^' + label + ' · Available') }).click()
    await page.getByText('Hold for 5 minutes').click()
    await page.getByText('Continue to checkout').click()
    await page.getByRole('button', { name: /RUSH10/ }).click()
    await page.getByText('Simulate failure').click()
    await expect(page.getByRole('alert')).toContainText('Payment failed')
    await expect(other).toHaveAccessibleName(/Held/)
    await page.getByLabel('My bookings').click()
    await page.getByText('Resume checkout').click()
    await expect(page.getByText('RUSH10')).toBeVisible()
    await page.getByText('Simulate success').click()
    await expect(page.getByText('Booking confirmed')).toBeVisible()
    await expect(other).toHaveAccessibleName(/Booked/)
    await expect(other).toBeDisabled()
    await page.reload()
    await expect(page.getByText('Booking confirmed')).toBeVisible()
    await page.getByText('View my bookings').click()
    await expect(page.locator('.booking-record')).toContainText(label)
    const receipt = page.waitForEvent('download')
    await page.getByText('PDF receipt').click()
    expect((await receipt).suggestedFilename()).toMatch(/receipt/)
    await page.getByText('Cancel booking').click()
    await page.getByText('Keep booking').click()
    await expect(other).toBeDisabled()
    await page.getByText('Cancel booking').click()
    await page.getByText('Confirm cancellation').click()
    await expect(page.getByText('Refunded', { exact: true })).toBeVisible()
    await expect(other).toBeEnabled()
    await page.reload()
    await expect(page.getByText('Refunded', { exact: true })).toBeVisible()
    expect(await viewer.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  } finally {
    await viewer.close()
  }
})

test('general admission quantity, limits and release on mobile', async ({ page }) => {
  test.setTimeout(60000)
  await page.setViewportSize({ width: 360, height: 800 })
  await page.goto('/events/afterglow?city=Pune')
  await page.getByRole('button', { name: /7:00 PM/ }).click()
  await page.getByRole('link', { name: 'Select tickets' }).click()
  const add = page.getByLabel('Add ticket')
  for (let i = 1; i < 6; i++) await add.click()
  await expect(add).toBeDisabled()
  await expect(page.getByLabel('Booking summary')).toContainText('₹5,994')
  await page.getByText('Sign in to hold').click()
  await signUp(page)
  await page.getByText('Hold for 5 minutes').click()
  await expect(page.getByRole('timer')).toBeVisible()
  await page.getByText('Continue to checkout').click()
  await page.getByRole('button', { name: /RUSH10/ }).click()
  await expect(page.getByLabel('Payment summary')).toContainText('₹5,394.6')
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(360)
  await page.getByText('Back to tickets').click()
  await page.getByText('Release hold').click()
  await expect(page.getByText('Hold released.')).toBeVisible()
  await expect(page.getByRole('timer')).toHaveCount(0)
})

test('test checkout handles dismissal, forwards signed fields and waits for server verification', async ({ page }) => {
  test.setTimeout(60000)
  await page.goto('/events/afterglow?city=Pune')
  await page.getByRole('button', { name: /7:00 PM/ }).click()
  await page.getByRole('link', { name: 'Select tickets' }).click()
  await page.getByText('Sign in to hold').click()
  await signUp(page)
  await page.getByText('Hold for 5 minutes').click()

  const order = {
    mode: 'RAZORPAY_TEST', amount: 99900, discount: 0, orderId: 'order_123',
    title: 'Afterglow', state: 'OPEN', active: true, seats: '1 × General admission',
  }
  const callback = { razorpay_order_id: order.orderId, razorpay_payment_id: 'pay_123', razorpay_signature: 'fixture' }
  let verified: unknown
  let dismissed = false
  await page.route('**/api/checkout/**', async route => {
    const url = route.request().url()
    if (url.endsWith('/config')) return route.fulfill({ json: { mode: order.mode, keyId: 'rzp_test_example' } })
    if (url.endsWith('/sync')) {
      if (verified) return route.fulfill({ json: { ...order, state: 'PAID', paymentId: 'pay_123', active: false } })
      dismissed = true
    }
    if (url.endsWith('/verify')) {
      verified = route.request().postDataJSON()
      return route.fulfill({ json: { ...order, state: 'VERIFYING' } })
    }
    return route.fulfill({ json: order })
  })
  await page.route('https://checkout.razorpay.com/v1/checkout.js', route => route.fulfill({
    contentType: 'application/javascript',
    body: `let count = 0
      window.Razorpay = class {
        constructor(options) { this.options = options }
        open() {
          const o = this.options
          if (o.key !== 'rzp_test_example' || o.order_id !== 'order_123' || o.amount !== 99900 || o.currency !== 'INR') throw Error()
          if (count++ === 0) o.modal.ondismiss()
          else o.handler(${JSON.stringify(callback)})
        }
      }`,
  }))
  await page.getByText('Continue to checkout').click()
  const pay = page.getByRole('button', { name: /with Razorpay/ })
  await pay.click()
  await expect.poll(() => dismissed).toBeTruthy()
  await pay.click()
  await expect(page.getByRole('status')).toContainText('Waiting for payment confirmation')
  await expect(pay).toHaveCount(0)
  expect(verified).toEqual(callback)
  await page.getByText('Check payment status').click()
  await expect(page.getByText('Booking confirmed')).toBeVisible()
  await page.getByText('Back to tickets').click()
  await page.getByText('Release hold').click()
  await expect(page.getByText('Hold released.')).toBeVisible()
})

test('a downloaded ticket admits once via camera and is rejected on upload', async ({ page, browser }) => {
  test.setTimeout(90000)
  const staffKey = process.env.SEATRUSH_GATE_KEY ?? readFileSync('../.local/p8-gate', 'utf8').trim()
  await page.setViewportSize({ width: 375, height: 812 })
  await page.goto('/events/afterglow?city=Pune')
  await page.getByRole('button', { name: /7:00 PM/ }).click()
  await page.getByRole('link', { name: 'Select tickets' }).click()
  const show = new URL(page.url()).searchParams.get('show')!
  await page.getByText('Sign in to hold').click()
  await signUp(page)
  await page.getByText('Hold for 5 minutes').click()
  await page.getByText('Continue to checkout').click()
  await page.getByText('Simulate success').click()
  await page.getByText('Open digital tickets').click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.locator('canvas:visible')).toBeVisible()
  await dialog.getByText(/Confirmation email/).click()
  await expect(dialog.locator('details')).toContainText('Your SeatRush test booking is confirmed.')
  await dialog.getByText(/Confirmation email/).click()
  await dialog.getByRole('button', { name: 'Save offline in this tab' }).click()
  await expect(dialog.getByRole('status')).toContainText('Saved for this tab only')
  const download = page.waitForEvent('download')
  await dialog.getByText('Download ticket').click()
  const image = await (await download).path()
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  await page.context().setOffline(true)
  await page.goto('/bookings')
  await expect(page.getByRole('heading', { name: 'Offline tickets' })).toBeVisible()
  await expect(page.locator('main img')).toHaveCount(1)
  await page.context().setOffline(false)
  await page.goto('/gate')
  await expect(page.getByText('Staff access required.')).toBeVisible()
  const staff = await browser.newPage({baseURL:new URL(page.url()).origin,viewport:{width:375,height:812}})
  await staff.goto('/gate')
  await staff.getByText('Sign in for staff access').click()
  await staff.getByLabel('Email').fill('staff@staff.seatrush.invalid')
  await staff.getByLabel('Password',{exact:true}).fill(staffKey)
  await staff.getByRole('dialog').getByRole('button',{name:'Sign in',exact:true}).click()
  await staff.getByText('Unlock scanner').click()
  await staff.getByLabel('Showtime').selectOption(show)

  // Deliver the actual downloaded PNG as a synthetic camera stream.
  await staff.evaluate(async src => {
    const frame = new Image()
    frame.src = src
    await frame.decode()
    const canvas = document.createElement('canvas')
    canvas.width = frame.width
    canvas.height = frame.height
    navigator.mediaDevices.getUserMedia = async () => {
      const stream = canvas.captureStream(8)
      const draw = () => {
        if (!stream.active) return
        canvas.getContext('2d')!.drawImage(frame, 0, 0)
        setTimeout(draw, 120)
      }
      draw()
      return stream
    }
  }, 'data:image/png;base64,' + readFileSync(image).toString('base64'))
  await staff.getByText('Start camera').click()
  await expect(staff.getByText('Admit guest')).toBeVisible({ timeout: 12000 })
  await staff.getByLabel('Ticket image').setInputFiles({ name: 'pass.png', mimeType: 'image/png', buffer: readFileSync(image) })
  await expect(staff.getByText('Already used')).toBeVisible()
  await expect(staff.getByText(/Do not admit/)).toBeVisible()
  expect(await staff.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  await staff.getByText('Lock scanner').click()
  await expect(staff.getByText('Sign in for staff access')).toBeVisible()
  await staff.close()
  await page.getByLabel('My bookings').click()
  await expect(page.getByText('Cancel booking')).toHaveCount(0)
  await page.getByText('View tickets').click()
  await expect(dialog.getByText(/Already admitted/)).toBeVisible()
  await expect(dialog.locator('canvas:visible')).toHaveCount(0)
})
