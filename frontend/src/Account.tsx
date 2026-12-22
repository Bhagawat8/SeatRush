import { useState, type FormEvent } from 'react'
import { Eye, EyeOff, Sparkles } from 'lucide-react'
import { change, type Session } from './api'
import { Dialog } from './Dialog'

type Props = { session: Session; refresh: () => Promise<void>; close: () => void }

function Password({ label = 'Password', fresh = false }: {label?:string;fresh?:boolean}) {
  const [visible, toggle] = useState(false)
  return <div className="secret"><label>{label}
    <input type={visible?'text':'password'} name="password" autoComplete={fresh?'new-password':'current-password'} maxLength={128} />
  </label><button type="button" aria-label={visible?'Hide password':'Show password'} onClick={()=>toggle(!visible)}>
    {visible?<EyeOff size={18}/>:<Eye size={18}/>}</button></div>
}

export function Account({ session, refresh, close }: Props) {
  const [mode, set] = useState<'signin'|'register'|'recover'|'delete'>('signin')
  const [busy, wait] = useState(false)
  const [note, message] = useState('')
  const [createdEmail, setCreatedEmail] = useState('')
  const signup=mode==='register', forgot=mode==='recover', remove=mode==='delete'
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault()
    if (busy) return
    const action=(e.nativeEvent as SubmitEvent).submitter?.getAttribute('value')
    const form = new FormData(e.currentTarget)
    const email=String(form.get('email') || '').trim()
    const password=String(form.get('password')||'')
    const post=(path:string,data?:object,method='POST')=>change(path, session.csrf, method, data && JSON.stringify(data))
    wait(true)
    message('')
    try {
      if (action==='demo') await post('accounts/demo')
      else if (action==='logout') { await post('logout'); sessionStorage.removeItem('passes') }
      else if (remove) {
        await post('accounts/profile',{password},'DELETE')
        sessionStorage.removeItem('passes')
        location.replace('/')
        return
      } else if (session.email) {
        if(action==='verify') {
          await post('accounts/verify')
          message('Check your inbox for a verification link valid for 20 minutes.')
        } else {
          await post('accounts/profile',{name:form.get('name'),phone:form.get('phone')},'PUT')
          await refresh()
          message('Profile saved.')
        }
        return
      } else {
        if(!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) return message('Enter a valid email address.')
        if(forgot){
          await post('accounts/recover',{email})
          return message('If the account exists, a reset link will arrive by email. It expires in 20 minutes.')
        }
        if(!password || (signup && password.length<12)) return message(signup?'Use at least 12 characters.':'Enter your password.')
        if(signup && createdEmail !== email.toLowerCase()) {
          await post('accounts',{email,password})
          setCreatedEmail(email.toLowerCase())
        }
        await change('login',session.csrf,'POST',new URLSearchParams({email,password}))
        setCreatedEmail('')
      }
      await refresh()
      close()
    } catch(err) {
      message(remove?'Check your password and finish or cancel active bookings before deleting.':
        err instanceof Error?err.message:'Please try again.')
    } finally {wait(false)}
  }
  return <Dialog close={close}>
    <form className="account-form" onSubmit={submit} noValidate>
      <h2 id="dialog-title">{remove?'Delete account?':session.email?'Your account':forgot?'Reset password':signup?'Create account':'Sign in'}</h2>
      {session.email ? remove ? <>
        <p>This permanently removes your profile, access and saved events. Anonymous order records are retained.</p>
        {!session.demo && <Password label="Confirm password" />}
        <button className="primary danger" disabled={busy}>Delete permanently</button>
        <button type="button" className="link" onClick={()=>set('signin')}>Keep account</button>
      </> : <>
        <p>{session.demo?'Temporary demo account · Customer access only':session.email}</p>
        {!session.demo && <>
          <p>{session.verified?'Email verified':'Email unverified'}</p>
          {!session.verified && (session.mail?<button className="link" value="verify" disabled={busy}>Verify email</button>:<small>Email verification needs a configured mail server.</small>)}
          <label>Name<input name="name" defaultValue={session.name} maxLength={80} autoComplete="name" /></label>
          <label>Phone (optional)<input name="phone" type="tel" defaultValue={session.phone} maxLength={20} autoComplete="tel"/></label>
          <button className="primary" disabled={busy}>Save profile</button>
        </>}
        <button className="link" value="logout" disabled={busy}>Sign out</button>
        {session.role==='USER' && <button className="link danger" type="button" onClick={()=>{message('');set('delete')}}>Delete account</button>}
      </> : <>
        {forgot ? <p>{session.mail?'Enter your account email.':'Email recovery needs a configured mail server. For this local demo you can try a temporary account instead.'}</p> :
          <p>{signup?'Use a test email and a unique password of at least 12 characters.':'Save events, hold seats and access your tickets.'}</p>}
        <label>Email<input name="email" type="email" maxLength={254} autoComplete="email" /></label>
        {!forgot && <Password fresh={signup}/>}
        <button className="primary" disabled={busy || (forgot && !session.mail)}>{forgot?'Send reset link':signup?'Create account':'Sign in'}</button>
        {!signup && !forgot && <button className="link" type="button" onClick={()=>{set('recover');message('')}}>Forgot password?</button>}
        <button type="button" className="link" onClick={()=>{ set(signup||forgot?'signin':'register'); message('') }}>
          {signup||forgot?'Already registered? Sign in':'New here? Create account'}
        </button>
        {session.google && <a className="action" href="/oauth2/authorization/google">Continue with Google</a>}
        {!signup && <><button className="demo-login" value="demo" disabled={busy}><Sparkles size={16}/>Try demo account</button>
          <small>Private test session · Simulated payments · No staff access</small></>}
      </>}
      {note && <p role="alert">{note}</p>}
    </form>
  </Dialog>
}

export function Complete({ session, reset }: {session:Session;reset:boolean}) {
  const [note,set]=useState('')
  const [token]=useState(()=>location.hash.slice(1))
  return <form className="info" noValidate onSubmit={async e=>{
    e.preventDefault()
    const password=String(new FormData(e.currentTarget).get('password')||'')
    if(password.length<12) return set('Use at least 12 characters.')
    try {
      await change('accounts/complete',session.csrf,'POST',JSON.stringify({token,password,purpose:reset?'reset':'verify'}))
      location.replace('/?signin=1')
    }catch{set('This link is invalid or has expired. Request a new link.')}
  }}><h1>{reset?'Reset password':'Confirm your email'}</h1>
    <Password label={reset?'New password':'Confirm password'} fresh={reset}/>
    <button className="primary">{reset?'Save password':'Verify email'}</button>
    {note && <p role="alert">{note}</p>}
  </form>
}
