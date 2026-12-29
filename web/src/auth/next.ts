/** The `next` parameter, only when it is a path of the web app (no open redirect). */
export function safeNext(search: string): string {
  const next = new URLSearchParams(search).get('next')
  return next && next.startsWith('/') && !next.startsWith('//') ? next : '/'
}
