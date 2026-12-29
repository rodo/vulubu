/** The camera can be used: a browser with getUserMedia, on HTTPS (or localhost). Otherwise
 *  the scan button is hidden and the ISBN field stays (OEU-3, rule 6). */
export function canScan(): boolean {
  return (
    typeof window !== 'undefined' &&
    window.isSecureContext &&
    typeof navigator.mediaDevices?.getUserMedia === 'function'
  )
}
