import { ArrowLeft } from 'lucide-react'
import { useEffect, useState } from 'react'
import { read } from './api'
import { path } from './navigation'

const pages: Record<string, [string, string][]> = {
  about: [['About SeatRush', 'Discover events, pick seats with friends and try the full booking journey. Events, schedules, sample attendance and venues are fictional. Payments are simulated or use test mode. Tickets do not grant real admission.']],
  help: [['Help & FAQ', 'Quick answers for booking, QR tickets and checkout recovery.'], ['How do I book?', 'Select a showtime and up to six tickets. Sign in or try a demo account. Once you hold tickets you have up to five minutes to finish checkout.'], ['Where is my QR code?', 'Open My bookings and choose View tickets after checkout. Each ticket can be scanned once.'], ['What if checkout fails?', 'Check My bookings before retrying. Resume checkout during the hold. If the hold ends, select tickets again.']],
  refunds: [['Refund policy', 'Cancel an unused booking from My bookings at least two hours before showtime. Cancellation applies to the entire group. We refund the full test amount, including fees. A ticket that has already been scanned makes the booking ineligible.'], ['How do I check the result?', 'Your booking shows the refund status. No real payments are processed.']],
  privacy: [['Privacy', 'Use a test email and a unique password. We store account details, saved events, reservations and payment references securely on our server database. A session cookie keeps you signed in. Search suggestions use local AI. Search terms may appear in your browser history.'], ['Your choices', 'Optional details can be removed in Account. Keep downloaded tickets private and clear local copies on shared devices. Contact support for help with your data.']],
  terms: [['Terms of use', 'SeatRush is a portfolio demonstration. Use test data only. Do not submit real card details, share access codes, automate reservations or interfere with other visitors. Demo shows may change and the service may be reset.']],
  contact: [['Contact support', 'Include your booking reference if relevant. Never send a password, payment details or QR code.']],
}
export function Info({ name, city }: { name: string; city: string }) {
  const [contact, set] = useState('')
  useEffect(() => {
    if (name === 'contact') read<{email:string}>('support').then(r => set(r.email)).catch(() => set(''))
  }, [name])
  return <section className="info">
    <a href={path(city)} className="back-link"><ArrowLeft size={16} />Back to events</a>
    {(pages[name] ?? [['Page not found','We couldn’t find that page.']]).map(([title, copy], i) =>
      <div key={title}>{i ? <h2>{title}</h2> : <h1>{title}</h1>}<p>{copy}</p></div>)}
    {name === 'contact' && (contact ? <a className="action" href={'mailto:' + contact}>{contact}</a> : <a href="/help" className="link">Visit the help centre</a>)}
  </section>
}
