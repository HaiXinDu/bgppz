type App = 'portal' | 'table'

// Docker serves both apps under path prefixes, while Vite uses separate dev ports.
export function appBaseUrl(app: App, configured: string | undefined, origin: string, dev: boolean): string {
  const fallback = dev ? `http://127.0.0.1:${app === 'portal' ? 5173 : 5174}` : origin
  const url = new URL(configured?.trim() || fallback, origin)
  const path = url.pathname.replace(/\/+$/, '') || `/${app}`
  return `${url.origin}${path}/`
}
