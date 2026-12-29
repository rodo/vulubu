import { useEffect, useId, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { decodeEan13, loadReader } from './decoder'

type ScanState = 'starting' | 'scanning' | 'denied' | 'unavailable' | 'failed'

/** Time between two decoded frames: enough for a phone, without heating it. */
const FRAME_INTERVAL_MS = 200

function stateOf(error: unknown): ScanState {
  const name = error instanceof Error || error instanceof DOMException ? error.name : ''
  if (name === 'NotAllowedError' || name === 'SecurityError') return 'denied'
  if (['NotFoundError', 'OverconstrainedError', 'NotReadableError'].includes(name))
    return 'unavailable'
  return 'failed' // the decoder could not be loaded (network)
}

/**
 * OEU-3: the rear camera, decoded on the device (zxing-wasm, BarcodeDetector is missing
 * in Safari). Calls `onCode` with the first EAN-13 read; the caller applies the book rules.
 */
export function Scanner({
  onCode,
  onClose,
}: {
  onCode: (text: string) => void
  onClose: () => void
}) {
  const { t } = useTranslation()
  const titleId = useId()
  const video = useRef<HTMLVideoElement>(null)
  const cancel = useRef<HTMLButtonElement>(null)
  const report = useRef(onCode)
  const [state, setState] = useState<ScanState>('starting')

  useEffect(() => {
    report.current = onCode
  }, [onCode])

  useEffect(() => {
    cancel.current?.focus()
    let stopped = false
    let stream: MediaStream | null = null
    let timer: ReturnType<typeof setTimeout> | undefined
    const canvas = document.createElement('canvas')
    const context = canvas.getContext('2d', { willReadFrequently: true })

    function stop() {
      stopped = true
      clearTimeout(timer)
      stream?.getTracks().forEach((track) => track.stop())
    }

    async function frame() {
      const element = video.current
      if (stopped || !element || !context) return
      if (element.videoWidth) {
        // The middle band, where the guide is: a smaller image decodes faster.
        const width = element.videoWidth
        const height = Math.round(element.videoHeight / 2)
        canvas.width = width
        canvas.height = height
        context.drawImage(element, 0, height / 2, width, height, 0, 0, width, height)
        try {
          const text = await decodeEan13(context.getImageData(0, 0, width, height))
          if (text && !stopped) {
            stop()
            report.current(text)
            return
          }
        } catch {
          // An unreadable frame: try the next one.
        }
      }
      if (!stopped) timer = setTimeout(frame, FRAME_INTERVAL_MS)
    }

    async function start() {
      try {
        const [media] = await Promise.all([
          navigator.mediaDevices.getUserMedia({
            video: { facingMode: { ideal: 'environment' }, width: { ideal: 1280 } },
            audio: false,
          }),
          loadReader(),
        ])
        if (stopped) {
          media.getTracks().forEach((track) => track.stop())
          return
        }
        stream = media
        const element = video.current!
        element.srcObject = media
        await element.play()
        setState('scanning')
        void frame()
      } catch (error) {
        if (!stopped) setState(stateOf(error))
      }
    }

    void start()
    return stop
  }, [])

  return (
    <div
      className="scanner"
      role="dialog"
      aria-modal="true"
      aria-labelledby={titleId}
      onKeyDown={(event) => {
        if (event.key === 'Escape') onClose()
      }}
    >
      <h2 id={titleId}>{t('scan.title')}</h2>
      {(state === 'starting' || state === 'scanning') && (
        <div className="scanner-view">
          {/* playsInline: otherwise iOS opens the stream full screen. */}
          <video ref={video} playsInline muted aria-hidden="true" />
          <div className="scanner-guide" aria-hidden="true" />
        </div>
      )}
      <p role={state === 'starting' || state === 'scanning' ? 'status' : 'alert'}>
        {t(`scan.states.${state}`)}
      </p>
      <button ref={cancel} type="button" className="outline" onClick={onClose}>
        {state === 'starting' || state === 'scanning' ? t('common.cancel') : t('scan.close')}
      </button>
    </div>
  )
}
