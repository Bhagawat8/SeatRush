import { defaults, type Filters } from './catalog'

export function currentRoute() {
  const initial = new URL(window.location.href)
  return {
  slug: initial.pathname.match(/^\/events\/([^/]+)\/?$/)?.[1] ?? '',
  city: initial.searchParams.get('city') || 'Pune',
  selected: Number(initial.searchParams.get('show')),
  savedOnly: initial.searchParams.has('saved'),
  filters: Object.fromEntries(Object.entries(defaults).map(([key, value]) =>
    [key, initial.searchParams.get(key) || value])) as Filters,
  }
}

export let route = currentRoute()

export function navigate(href: string) {
  history.pushState(null, '', href)
  window.dispatchEvent(new PopStateEvent('popstate'))
}

export function listen(onChange: () => void) {
  function follow(e: MouseEvent) {
    if (e.defaultPrevented || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button !== 0) return
    const a = e.target instanceof Element && e.target.closest('a')
    if (!a || a.target || a.hasAttribute('download') || a.origin !== location.origin || a.hash
      || !/^\/(?:events\/[^/]+\/?|about|help|contact|privacy|terms|refunds|bookings|admin|gate)?$/.test(a.pathname)) return
    e.preventDefault()
    navigate(a.href)
  }
  function changed() {
    route = currentRoute()
    onChange()
    window.scrollTo(0,0)
  }
  window.addEventListener('popstate',changed)
  document.addEventListener('click',follow)
  return () => {
    window.removeEventListener('popstate',changed)
    document.removeEventListener('click',follow)
  }
}

export function path(city: string, filters: Filters = defaults, saved = false, slug = '') {
  const params = new URLSearchParams({ city })
  if (saved) params.set('saved', '1')
  for (const field of Object.keys(defaults) as (keyof Filters)[]) {
    if (filters[field] !== defaults[field]) params.set(field, filters[field])
  }
  return (slug ? '/events/' + encodeURIComponent(slug) : '/') + '?' + params.toString()
}
