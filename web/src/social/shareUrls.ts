/**
 * Issue #127 and the other networks of #126: share URLs of the networks that have one, used by the
 * web app only where the browser has no share sheet (Web Share API). The text, link included, goes
 * URL-encoded.
 */
export const SHARE_NETWORKS = [
  {
    id: 'whatsapp',
    name: 'WhatsApp',
    url: (text: string) => `https://wa.me/?text=${encodeURIComponent(text)}`,
  },
] as const

export type ShareNetwork = (typeof SHARE_NETWORKS)[number]
