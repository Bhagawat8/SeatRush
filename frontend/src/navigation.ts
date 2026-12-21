import { defaults, type Filters } from './catalog'

const initial = new URL(window.location.href)
export const route = {
  slug: initial.pathname.match(/^\/events\/([^/]+)\/?$/)?.[1] ?? '',
  city: initial.searchParams.get('city') || 'Pune',
  selected: Number(initial.searchParams.get('show')),
  savedOnly: initial.searchParams.has('saved'),
  filters: Object.fromEntries(Object.entries(defaults).map(([key, value]) =>
    [key, initial.searchParams.get(key) || value])) as Filters,
}

export function path(city: string, filters: Filters = defaults, saved = false, slug = '') {
  const params = new URLSearchParams({ city })
  if (saved) params.set('saved', '1')
  for (const field of Object.keys(defaults) as (keyof Filters)[]) {
    if (filters[field] !== defaults[field]) params.set(field, filters[field])
  }
  return (slug ? '/events/' + encodeURIComponent(slug) : '/') + '?' + params.toString()
}
