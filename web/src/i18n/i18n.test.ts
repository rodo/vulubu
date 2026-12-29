import { detectLanguage } from '.'

describe('detectLanguage', () => {
  it('picks the first supported language of the browser', () => {
    expect(detectLanguage(['de-DE', 'fr-FR', 'en'])).toBe('fr')
    expect(detectLanguage(['en-GB'])).toBe('en')
  })

  it('falls back to English', () => {
    expect(detectLanguage(['de', 'es'])).toBe('en')
    expect(detectLanguage([])).toBe('en')
  })
})
