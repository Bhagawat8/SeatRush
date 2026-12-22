export type Config = { mode: 'LOCAL' | 'RAZORPAY_TEST'; keyId: string }
export type Order = {
  id: string
  mode: Config['mode']
  orderId: string | null
  amount: number
  discount: number
  coupon?: string
  state: 'CREATING' | 'OPEN' | 'FAILED' | 'VERIFYING' | 'PAID' | 'REFUND_PENDING' | 'REFUND_FAILED' | 'REFUNDED'
  paymentId: string | null
  refundId: string | null
  reason: 'LATE_CAPTURE' | 'CANCELLED' | null
  title: string
  venue: string
  city: string
  slug: string
  image: string
  showId: number
  startsAt: string
  expiresAt: string
  seats: string
  active: boolean
  cancellable: boolean
}

export const statusLabel = {
  CREATING: 'Checkout started', OPEN: 'Awaiting payment', FAILED: 'Payment failed',
  VERIFYING: 'Verifying payment', PAID: 'Booking confirmed', REFUND_PENDING: 'Refund pending',
  REFUND_FAILED: 'Refund failed', REFUNDED: 'Refunded',
}

export const modeName = (mode: Config['mode']) => mode === 'LOCAL' ? 'Local simulator' : 'Razorpay test mode'

export async function postOrder(csrf: string, id: string, action = '', body?: object): Promise<Order> {
  const response = await fetch('/api/checkout/' + encodeURIComponent(id) + action, {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': csrf },
    body: body && JSON.stringify(body), signal: AbortSignal.timeout(15000),
  })
  if (!response.ok) throw new Error('Check booking status')
  return response.json()
}

type Callback = { razorpay_order_id: string; razorpay_payment_id: string; razorpay_signature: string }
type Options = {
  key: string
  order_id: string
  currency: 'INR'
  amount: number
  name: string
  description: string
  theme: { color: string }
  handler: (payment: Callback) => void
  modal: { ondismiss: () => void }
}
type Gateway = new (options: Options) => { open: () => void }

declare global {
  interface Window { Razorpay?: Gateway }
}

async function loadCheckout() {
  if (window.Razorpay) return window.Razorpay
  await new Promise<void>((resolve, reject) => {
    const script = document.createElement('script')
    const timer = setTimeout(() => { script.remove(); reject() }, 12000)
    script.src = 'https://checkout.razorpay.com/v1/checkout.js'
    script.onload = () => { clearTimeout(timer); resolve() }
    script.onerror = () => { clearTimeout(timer); script.remove(); reject() }
    document.head.append(script)
  })
  return window.Razorpay
}

export async function openRazorpay(key: string, order: Order) {
  const Gateway = await loadCheckout()
  const orderId = order.orderId
  if (!Gateway || !orderId || !key.startsWith('rzp_test_') || order.mode !== 'RAZORPAY_TEST') throw new Error()
  // Dismissal can also follow an interrupted payment. Always ask the server for its status.
  return new Promise<Callback | null>(resolve => {
    new Gateway({
      key, order_id: orderId, amount: order.amount, currency: 'INR',
      name: 'SeatRush', description: order.title, theme: { color: '#6338ef' },
      handler: resolve, modal: { ondismiss: () => resolve(null) },
    }).open()
  })
}

export function includedFees(total:number) {
  const fee = Math.round(total * 0.02)
  return {fee, gst:Math.round(fee * 0.18)}
}
