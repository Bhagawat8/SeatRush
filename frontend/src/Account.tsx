import { useState, type FormEvent } from 'react'
import { change, type Session } from './api'
import { Dialog } from './Dialog'

type Props = { session: Session; refresh: () => Promise<void>; close: () => void }

export function Account({ session, refresh, close }: Props) {
  const [signup, setSignup] = useState(false)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    setBusy(true)
    setError('')
    try {
      if (session.email) {
        await change('logout', session.csrf)
      } else {
        const email = String(data.get('email')).trim().toLowerCase()
        const password = String(data.get('password'))
        if (signup) await change('accounts', session.csrf, 'POST', JSON.stringify({ email, password }))
        await change('login', session.csrf, 'POST', new URLSearchParams({ email, password }))
      }
      await refresh()
      close()
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Please try again.')
    } finally {
      setBusy(false)
    }
  }

  return <Dialog close={close}>
    <form onSubmit={submit}>
      <h2 id="dialog-title">{session.email ? 'Your account' : signup ? 'Create account' : 'Sign in'}</h2>
      {session.email ? <p>{session.email}</p> : <>
        <p>Save events to plan your next outing.</p>
        <label>Email<input name="email" type="email" autoComplete="email" maxLength={254} required /></label>
        <label>Password<input name="password" type="password" minLength={12} maxLength={128}
          placeholder="At least 12 characters" autoComplete={signup ? 'new-password' : 'current-password'} required /></label>
      </>}
      {error && <p role="alert">{error}</p>}
      <button className="primary" disabled={busy}>{session.email ? 'Sign out' : signup ? 'Create account' : 'Sign in'}</button>
      {!session.email && <button className="link" type="button" disabled={busy}
        onClick={() => { setSignup(!signup); setError('') }}>
        {signup ? 'Already registered? Sign in' : 'New here? Create account'}
      </button>}
    </form>
  </Dialog>
}
