export type Show = {
  id: number
  slug: string
  title: string
  category: string
  description: string
  image: string
  city: string
  venue: string
  startsAt: string
  admission: 'GENERAL' | 'RESERVED'
  pricePaise: number
  genre: string
  durationMinutes: number
  audience: string
  highlights: string
  area: string
  language: string
  presentation: string
}
export type Session = { name?:string; phone?:string; verified?:boolean; demo?:boolean; google?:boolean; mail?:boolean; role:string; email: string | null; csrf: string; saved: string[] }

export async function read<T>(path: string, signal?: AbortSignal): Promise<T> {
  const response = await fetch('/api/' + path, { signal })
  if (!response.ok) throw new Error('Could not load SeatRush. Please retry.')
  return response.json()
}

export async function change(path: string, csrf: string, method = 'POST', body?: string | URLSearchParams) {
  const headers = new Headers({ 'X-CSRF-TOKEN': csrf })
  if (typeof body === 'string') headers.set('Content-Type', 'application/json')
  const response = await fetch('/api/' + path, { method, body, headers })
  if (response.status === 429) throw new Error('Too many requests. Wait a minute and try again.')
  if (response.status === 409) throw new Error('Email already registered. Please sign in.')
  if (response.status === 401) throw new Error('Check your email and password and try again.')
  if (response.status === 403) throw new Error('Session expired. Reload this page to continue.')
  if (!response.ok) throw new Error('Could not complete the request. Please try again.')
}
