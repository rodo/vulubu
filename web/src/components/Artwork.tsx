import { useState } from 'react'
import { generatedColor } from '../entries/artwork'
import type { Work } from '../entries/types'

/** A work's artwork; VIS-3: a cover drawn from the title and the person when there is no
 *  image, while it loads elsewhere, or when it fails: never a broken image. */
export function Artwork({
  work,
  small = false,
}: {
  work: Pick<Work, 'type' | 'title' | 'people' | 'artwork'>
  small?: boolean
}) {
  const [failed, setFailed] = useState<string | null>(null)
  const url = small ? (work.artwork.thumbnail_url ?? work.artwork.url) : work.artwork.url
  const ratio = work.type === 'video' ? '16 / 9' : '2 / 3'
  const person = work.people[0]
  if (url && work.artwork.status === 'ok' && failed !== url) {
    return (
      <img
        className={small ? 'artwork small' : 'artwork'}
        style={{ aspectRatio: ratio }}
        src={url}
        alt=""
        loading="lazy"
        onError={() => setFailed(url)}
      />
    )
  }
  return (
    <div
      className={small ? 'artwork generated small' : 'artwork generated'}
      style={{ aspectRatio: ratio, background: generatedColor(work.type, work.title) }}
      data-testid="generated-artwork"
      aria-hidden="true"
    >
      <span className="artwork-title">{work.title}</span>
      {person && !small && <span className="artwork-person">{person}</span>}
    </div>
  )
}
