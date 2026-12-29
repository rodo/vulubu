/** An unsigned JWT that expires in `seconds` (the web app only reads `exp`). */
export function fakeJwt(seconds: number, name = 'token'): string {
  const encode = (value: object) =>
    btoa(JSON.stringify(value)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
  const exp = Math.floor(Date.now() / 1000) + seconds
  return `${encode({ alg: 'none' })}.${encode({ exp, name })}.sig`
}
