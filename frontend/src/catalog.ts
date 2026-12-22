import type { Show } from './api'

const zone = 'Asia/Kolkata'
const dayFormat = new Intl.DateTimeFormat('en-CA', { timeZone: zone, year: 'numeric', month: '2-digit', day: '2-digit' })
const timeFormat = new Intl.DateTimeFormat('en-IN', { timeZone: zone, hour: 'numeric', minute: '2-digit', hour12: true })
const hourFormat = new Intl.DateTimeFormat('en-GB', { timeZone: zone, hour: '2-digit', hourCycle: 'h23' })
const currency = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: 0 })
const exactCurrency = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: 2, maximumFractionDigits: 2 })

export const day = (s: Pick<Show, 'startsAt'>) => dayFormat.format(new Date(s.startsAt))
export const time = (s: Pick<Show, 'startsAt'>) => timeFormat.format(new Date(s.startsAt)).toUpperCase()
export const price = (paise: number) => currency.format(paise / 100)
export const money = (paise: number) => exactCurrency.format(paise / 100)
export const unique = (values: string[]) => [...new Set(values.filter(Boolean))]
export const duration = (minutes: number) => [Math.floor(minutes / 60) && Math.floor(minutes / 60) + 'h',
  minutes % 60 && minutes % 60 + 'm'].filter(Boolean).join(' ')

export function dateLabel(s: Pick<Show, 'startsAt'>, options: Intl.DateTimeFormatOptions = { weekday: 'short', day: 'numeric', month: 'short' }) {
  return new Date(s.startsAt).toLocaleDateString('en-IN', { timeZone: zone, ...options })
}

export const defaults = { q: '', category: 'All', date: '', budget: '', period: '', language: '', format: '', sort: 'Soonest' }
export type Filters = typeof defaults
export const facets = ['date', 'budget', 'period', 'language', 'format'] as const
export const periods = ['Morning', 'Afternoon', 'Evening', 'Night']
export const budgets: Record<string, number> = { 'Up to ₹200': 200, 'Up to ₹300': 300, 'Up to ₹500': 500, 'Up to ₹1,000': 1000 }

export function matching(shows: Show[], f: Filters) {
  const words = f.q.toLowerCase().trim().split(/\s+/)
  return shows.filter(s => {
    if (f.category !== 'All' && f.category !== s.category) return false
    if (f.date && day(s) !== f.date) return false
    if (f.budget && s.pricePaise > budgets[f.budget] * 100) return false
    if (f.language && f.language !== s.language) return false
    if (f.format && f.format !== s.presentation) return false
    if (f.period) {
      const hour = Number(hourFormat.format(new Date(s.startsAt)))
      if (periods[hour < 12 ? 0 : hour < 17 ? 1 : hour < 21 ? 2 : 3] !== f.period) return false
    }
    const text = [s.title, s.genre, s.venue, s.area, s.category, s.language, s.presentation].join(' ').toLowerCase()
    return words.every(word => text.includes(word))
  })
}

export function groupShows(shows: Show[], sort = 'Soonest') {
  const grouped = new Map<string, Show[]>()
  for (const show of shows) {
    const group = grouped.get(show.slug)
    if (group) group.push(show)
    else grouped.set(show.slug, [show])
  }
  const results = [...grouped.values()].map(slots => ({
    first: slots[0],
    slots,
    minimum: Math.min(...slots.map(s => s.pricePaise)),
    venues: unique(slots.map(s => s.venue)),
  }))
  if (sort === 'Lowest price') results.sort((a, b) => a.minimum - b.minimum)
  if (sort === 'Highest price') results.sort((a, b) => b.minimum - a.minimum)
  if (sort === 'A–Z') results.sort((a, b) => a.first.title.localeCompare(b.first.title))
  return results
}

export type Listing = ReturnType<typeof groupShows>[number]

export function eventLink(slug: string, city: string, showId?: number) {
  const url = new URL('/events/' + encodeURIComponent(slug), window.location.origin)
  url.searchParams.set('city', city)
  if (showId) url.searchParams.set('show', String(showId))
  return url.pathname + url.search
}
