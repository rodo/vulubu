import { useTranslation } from 'react-i18next'
import tmdbLogo from '../assets/tmdb.svg'
import { APP_COMMIT, APP_VERSION } from '../config'

// The Android app on the Play Store (its application id, not a domain of ours).
const PLAY_STORE_URL = 'https://play.google.com/store/apps/details?id=org.quiedeville.vulubu'

/** The data sources and their credits (specifications § 7), in the order of Android's. */
const SOURCES = [
  'openlibrary',
  'googlebooks',
  'bnf',
  'omdb',
  'tvmaze',
  'datatourisme',
  'videos',
] as const

/** "About": version, the Android app, the privacy policy, and the data sources. Public. */
export function AboutPage() {
  const { t, i18n } = useTranslation()
  const language = i18n.language === 'fr' ? 'fr' : 'en'
  return (
    <section className="about">
      <h1>{t('about.title')}</h1>
      <p>{t('about.version', { version: APP_VERSION, commit: APP_COMMIT })}</p>
      <p>{t('about.free')}</p>
      <ul className="about-links">
        <li>
          <a href={PLAY_STORE_URL} target="_blank" rel="noopener noreferrer">
            {t('about.android')}
          </a>
        </li>
        <li>
          {/* A page of the server, in the language of the web app. */}
          <a href={`/accounts/privacy/?lang=${language}`}>{t('about.privacy')}</a>
        </li>
      </ul>

      <h2>{t('about.sources.title')}</h2>
      <div className="tmdb">
        <img src={tmdbLogo} alt="TMDB" width={160} height={21} />
        <p lang="en">This product uses the TMDB API but is not endorsed or certified by TMDB.</p>
      </div>
      <ul className="sources">
        {SOURCES.map((source) => (
          <li key={source}>{t(`about.sources.${source}`)}</li>
        ))}
      </ul>
    </section>
  )
}
