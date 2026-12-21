import type { Show } from '../api'

export type EventInfo = Pick<Show, 'slug' | 'title' | 'category' | 'image' | 'genre' | 'durationMinutes' | 'audience' | 'description' | 'highlights'> & {
  visibility: 'DRAFT' | 'LIVE' | 'ARCHIVED'
  revision: number
  hasShows: boolean
  hasHistory: boolean
}
type Venue = { id: number; name: string; city: string }
type Slot = Pick<Show, 'id' | 'startsAt' | 'admission' | 'pricePaise' | 'language' | 'presentation' | 'slug'> & {
  venueId: number
  capacity: number
  sold: number
  held: number
  admitted: number
  removable: boolean
}
export type Cash = { day: string; slug: string; city: string; mode: string; gross: number; refunded: number; pending: number; orders: number }
type ServiceMetrics = {
  uptimeSeconds: number; requests: number; errors: number; limited: number
  meanMillis: number; heapUsedMb: number; heapMaxMb: number
}
export type Snapshot = { service?: ServiceMetrics; asOf: string; today: string; events: EventInfo[]; venues: Venue[]; shows: Slot[]; cash: Cash[] }
export type Row = Slot & { event: EventInfo; venue: Venue }
export type Save = (path: string, method: string, body?: object) => Promise<string>

export function rows(data: Snapshot): Row[] {
  const venues = new Map(data.venues.map(v => [v.id, v]))
  const events = new Map(data.events.map(e => [e.slug, e]))
  return data.shows.map(s => ({ ...s, venue: venues.get(s.venueId)!, event: events.get(s.slug)! }))
}

export function calendar(today: string, count: number) {
  return Array.from({ length: count }, (_, i) => {
    const date = new Date(today + 'T00:00:00Z')
    date.setUTCDate(date.getUTCDate() + i + 1 - count)
    return date.toISOString().slice(0, 10)
  })
}

export const sum = <T,>(items: T[], field: (item: T) => number) => items.reduce((total, row) => total + field(row), 0)
export const number = (n: number) => n.toLocaleString('en-IN')
export const percent = (part: number, total: number) => total ? Math.round(part * 1000 / total) / 10 : 0
export const net = (item: Cash) => item.gross - item.refunded
export const statuses = { DRAFT: 'Draft', LIVE: 'Published', ARCHIVED: 'Archived' }
export const categories = ['Movies', 'Concerts', 'Sports', 'Theatre', 'Comedy', 'Workshops']
export const covers = ['gig', 'space', 'cricket', 'stage', 'clay', 'mic', 'festival', 'live', 'night']
