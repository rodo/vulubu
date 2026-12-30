import { useState } from 'react'

/** A user's avatar, or their initial in a circle (no image, or an image that fails). */
export function Avatar({
  pseudo,
  url,
  size = 2.5,
}: {
  pseudo: string
  url: string | null
  /** In rem. */
  size?: number
}) {
  const [failed, setFailed] = useState(false)
  const style = { width: `${size}rem`, height: `${size}rem` }
  if (url && !failed) {
    return (
      <img
        className="avatar"
        style={style}
        src={url}
        alt=""
        loading="lazy"
        onError={() => setFailed(true)}
      />
    )
  }
  return (
    <span
      className="avatar initial"
      style={{ ...style, fontSize: `${size / 2.2}rem` }}
      aria-hidden="true"
    >
      {pseudo.charAt(0).toUpperCase()}
    </span>
  )
}
