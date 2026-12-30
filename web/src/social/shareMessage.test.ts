import i18n from '../i18n'
import { makeWork } from '../test/fixtures'
import { shareMessage, shareText } from './shareMessage'

describe('shareMessage (SOC-12)', () => {
  const t = i18n.t.bind(i18n)

  beforeEach(async () => {
    await i18n.changeLanguage('en')
  })

  it('names the authors, publisher and year of a book', () => {
    const book = makeWork({
      type: 'book',
      title: 'Dune',
      year: 1965,
      details: { authors: ['Frank Herbert'], publisher: 'Chilton' },
    })
    expect(shareMessage(book, t)).toBe('« Dune » by Frank Herbert (Chilton, 1965)')
  })

  it('names all the directors and the year of a film, in French too', async () => {
    const film = makeWork({
      type: 'film',
      title: 'Matrix',
      year: 1999,
      details: { directors: ['Lana Wachowski', 'Lilly Wachowski'] },
    })
    expect(shareMessage(film, t)).toBe('« Matrix » by Lana Wachowski, Lilly Wachowski (1999)')
    await i18n.changeLanguage('fr')
    expect(shareMessage(film, t)).toBe('« Matrix » de Lana Wachowski, Lilly Wachowski (1999)')
  })

  it('leaves a missing field out with its punctuation', () => {
    const noYear = makeWork({ type: 'book', title: 'X', year: null, details: { authors: ['A'] } })
    expect(shareMessage(noYear, t)).toBe('« X » by A')
    const onlyYear = makeWork({ type: 'book', title: 'X', year: 2001, details: { authors: [] } })
    expect(shareMessage(onlyYear, t)).toBe('« X » (2001)')
    const bare = makeWork({ type: 'film', title: 'Alien', year: null, details: {} })
    expect(shareMessage(bare, t)).toBe('« Alien »')
  })

  it('gives only the title of a series, a video or a show', () => {
    for (const type of ['series', 'video', 'show'] as const) {
      const work = makeWork({ type, title: 'Twin Peaks', year: 1990, people: ['David Lynch'] })
      expect(shareMessage(work, t)).toBe('« Twin Peaks »')
    }
  })

  it('puts the link on its own line, when there is one', () => {
    expect(shareText('« Dune »', 'https://v.test/s/abcdefgh/')).toBe(
      '« Dune »\nhttps://v.test/s/abcdefgh/',
    )
    expect(shareText('« Dune »', null)).toBe('« Dune »')
  })
})
