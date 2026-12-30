import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useRegisterSW } from 'virtual:pwa-register/react'
import { clearDataCaches } from './caches'
import { ARTWORK_CACHE } from './cacheNames'
import { InstallBanner } from './InstallBanner'
import { rememberDismissal, wasDismissedRecently } from './install'
import { OfflineBanner } from './OfflineBanner'
import { UpdateBanner } from './UpdateBanner'

const IPHONE =
  'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1'
const IPHONE_CHROME = IPHONE.replace('Version/18.0', 'CriOS/131.0')
const ANDROID =
  'Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36'
const DESKTOP =
  'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36'

function asBrowser(userAgent: string, standalone = false) {
  vi.spyOn(navigator, 'userAgent', 'get').mockReturnValue(userAgent)
  vi.stubGlobal(
    'matchMedia',
    vi.fn((query: string) => ({ matches: standalone && query.includes('standalone') })),
  )
}

/** Chrome's beforeinstallprompt, with the user's answer. */
function installPrompt(outcome: 'accepted' | 'dismissed') {
  const event = Object.assign(new Event('beforeinstallprompt', { cancelable: true }), {
    prompt: vi.fn(() => Promise.resolve()),
    userChoice: Promise.resolve({ outcome }),
  })
  act(() => {
    window.dispatchEvent(event)
  })
  return event
}

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  localStorage.clear()
})

describe('install banner', () => {
  it('explains Share → Add to Home Screen on Safari iOS, and stays away 30 days once dismissed', async () => {
    asBrowser(IPHONE)
    const { unmount } = render(<InstallBanner />)
    const banner = screen.getByRole('complementary', { name: 'Install vulubu' })
    expect(banner).toHaveTextContent('tap Share, then “Add to Home Screen”')
    expect(banner).toHaveTextContent('You will log in again in the installed app.')

    await userEvent.click(screen.getByRole('button', { name: 'Not now' }))
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
    unmount()
    render(<InstallBanner />)
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
  })

  it('comes back after 30 days', () => {
    const now = Date.now()
    rememberDismissal(now - 31 * 24 * 60 * 60 * 1000)
    expect(wasDismissedRecently(now)).toBe(false)
    rememberDismissal(now - 29 * 24 * 60 * 60 * 1000)
    expect(wasDismissedRecently(now)).toBe(true)
  })

  it('is not shown once installed, nor in another iOS browser', () => {
    asBrowser(IPHONE, true)
    const { unmount } = render(<InstallBanner />)
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
    unmount()
    asBrowser(IPHONE_CHROME)
    render(<InstallBanner />)
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
  })

  it('offers Chrome’s install prompt on Android, with the Play Store app', async () => {
    asBrowser(ANDROID)
    render(<InstallBanner />)
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()

    const event = installPrompt('accepted')
    expect(event.defaultPrevented).toBe(true)
    expect(screen.getByRole('link', { name: 'Or get the Android app' })).toHaveAttribute(
      'href',
      'https://play.google.com/store/apps/details?id=org.quiedeville.vulubu',
    )
    await userEvent.click(screen.getByRole('button', { name: 'Install' }))
    expect(event.prompt).toHaveBeenCalled()
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
    expect(wasDismissedRecently()).toBe(false)
  })

  it('on a computer: the install prompt, no Play Store link; refusing it counts as dismissing', async () => {
    asBrowser(DESKTOP)
    render(<InstallBanner />)
    installPrompt('dismissed')
    expect(screen.queryByRole('link')).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Install' }))
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
    expect(wasDismissedRecently()).toBe(true)
  })
})

describe('update banner', () => {
  // The mock of src/test/setup.ts (no new version), put back after each test.
  const noUpdate = vi.mocked(useRegisterSW).getMockImplementation()
  afterEach(() => {
    if (noUpdate) vi.mocked(useRegisterSW).mockImplementation(noUpdate)
  })

  it('waits for “Reload” to switch to the new version', async () => {
    const updateServiceWorker = vi.fn()
    const setNeedRefresh = vi.fn()
    vi.mocked(useRegisterSW).mockReturnValue({
      needRefresh: [true, setNeedRefresh],
      offlineReady: [false, vi.fn()],
      updateServiceWorker,
    })
    render(<UpdateBanner />)
    expect(screen.getByRole('status')).toHaveTextContent('A new version of vulubu is available.')
    expect(updateServiceWorker).not.toHaveBeenCalled()

    await userEvent.click(screen.getByRole('button', { name: 'Later' }))
    expect(setNeedRefresh).toHaveBeenCalledWith(false)
    await userEvent.click(screen.getByRole('button', { name: 'Reload' }))
    expect(updateServiceWorker).toHaveBeenCalledWith(true)
  })

  it('shows nothing without a new version', () => {
    render(<UpdateBanner />)
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
  })
})

describe('offline banner', () => {
  it('follows the network', () => {
    const online = vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(true)
    render(<OfflineBanner />)
    expect(screen.queryByRole('status')).not.toBeInTheDocument()

    online.mockReturnValue(false)
    act(() => {
      window.dispatchEvent(new Event('offline'))
    })
    expect(screen.getByRole('status')).toHaveTextContent('No connection')

    online.mockReturnValue(true)
    act(() => {
      window.dispatchEvent(new Event('online'))
    })
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
  })
})

describe('caches', () => {
  it('empties the artwork cache, and only it', async () => {
    const remove = vi.fn(() => Promise.resolve(true))
    vi.stubGlobal('caches', { delete: remove })
    await clearDataCaches()
    expect(remove).toHaveBeenCalledWith(ARTWORK_CACHE)
    expect(remove).toHaveBeenCalledTimes(1)
  })
})
