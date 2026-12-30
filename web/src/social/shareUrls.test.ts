import { SHARE_NETWORKS } from './shareUrls'

describe('share URLs (issue #127)', () => {
  it('builds the WhatsApp URL with the message and its link URL-encoded', () => {
    const whatsapp = SHARE_NETWORKS.find((network) => network.id === 'whatsapp')!
    expect(
      whatsapp.url('« Dune » by Frank Herbert (Chilton, 1965)\nhttps://v.test/s/Ab3dEf7h/'),
    ).toBe(
      'https://wa.me/?text=%C2%AB%20Dune%20%C2%BB%20by%20Frank%20Herbert%20(Chilton%2C%201965)%0Ahttps%3A%2F%2Fv.test%2Fs%2FAb3dEf7h%2F',
    )
    expect(whatsapp.url('a&b=c#d')).toBe('https://wa.me/?text=a%26b%3Dc%23d')
  })
})
