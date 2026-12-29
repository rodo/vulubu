import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../i18n'
import { Scanner } from './Scanner'

// The decoder itself is tested with images (decoder.test.ts); here, the camera's answers.
vi.mock('./decoder', () => ({
  loadReader: () => Promise.resolve({}),
  decodeEan13: () => Promise.resolve(null),
}))

function camera(answer: () => Promise<MediaStream>) {
  Object.defineProperty(navigator, 'mediaDevices', {
    configurable: true,
    value: { getUserMedia: vi.fn(answer) },
  })
}

describe('Scanner', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('en')
  })

  it('asks for the rear camera, without the microphone', async () => {
    camera(() => new Promise(() => {}))
    render(<Scanner onCode={() => {}} onClose={() => {}} />)
    expect(screen.getByRole('dialog', { name: 'Scan the barcode' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Starting the camera…')
    expect(navigator.mediaDevices.getUserMedia).toHaveBeenCalledWith({
      video: { facingMode: { ideal: 'environment' }, width: { ideal: 1280 } },
      audio: false,
    })
  })

  it('explains a refused camera, and closes', async () => {
    camera(() => Promise.reject(new DOMException('no', 'NotAllowedError')))
    const onClose = vi.fn()
    const user = userEvent.setup()
    render(<Scanner onCode={() => {}} onClose={onClose} />)
    expect(await screen.findByRole('alert')).toHaveTextContent('Camera access was refused.')
    await user.click(screen.getByRole('button', { name: 'Close' }))
    expect(onClose).toHaveBeenCalled()
  })

  it('says when there is no camera', async () => {
    camera(() => Promise.reject(new DOMException('none', 'NotFoundError')))
    render(<Scanner onCode={() => {}} onClose={() => {}} />)
    expect(await screen.findByRole('alert')).toHaveTextContent('No camera available.')
  })

  it('closes with Escape', async () => {
    camera(() => new Promise(() => {}))
    const onClose = vi.fn()
    const user = userEvent.setup()
    render(<Scanner onCode={() => {}} onClose={onClose} />)
    await user.keyboard('{Escape}')
    expect(onClose).toHaveBeenCalled()
  })
})
