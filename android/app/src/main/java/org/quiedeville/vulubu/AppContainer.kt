package org.quiedeville.vulubu

import android.content.Context
import android.os.Build
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.quiedeville.vulubu.core.api.ApiClient
import org.quiedeville.vulubu.core.api.ClientVersion
import org.quiedeville.vulubu.core.api.VulubuApi
import org.quiedeville.vulubu.core.auth.SecureTokenStore
import org.quiedeville.vulubu.data.local.SyncMetaEntity
import org.quiedeville.vulubu.data.local.VulubuDatabase
import org.quiedeville.vulubu.data.repo.AuthRepository
import org.quiedeville.vulubu.data.repo.CatalogRepository
import org.quiedeville.vulubu.data.repo.EntryRepository
import org.quiedeville.vulubu.data.repo.ShowRepository
import org.quiedeville.vulubu.data.repo.SocialRepository
import org.quiedeville.vulubu.sync.ArtworkStore
import org.quiedeville.vulubu.sync.SyncScheduler
import org.quiedeville.vulubu.sync.Syncer
import org.quiedeville.vulubu.ui.entries.EntryTypesStore

/**
 * Hand-made dependency container: one per process. The tests build one with
 * an in-memory database, plain preferences, a fake API and no WorkManager.
 */
class AppContainer(
    context: Context,
    val tokens: SecureTokenStore,
    val db: VulubuDatabase,
    baseUrl: String = BuildConfig.API_BASE_URL,
    http: OkHttpClient? = null,
    api: VulubuApi? = null,
    private val scheduler: Scheduler? = null
) {
    /** Starts syncs; WorkManager in the app. */
    interface Scheduler {
        fun requestNow()

        fun schedulePeriodic()

        fun cancel()
    }

    private val appContext = context.applicationContext
    private val sched = scheduler ?: object : Scheduler {
        override fun requestNow() = SyncScheduler.requestNow(appContext)

        override fun schedulePeriodic() = SyncScheduler.schedulePeriodic(appContext)

        override fun cancel() = SyncScheduler.cancel(appContext)
    }
    private val artworkDir = File(appContext.filesDir, "artwork")

    val http: OkHttpClient = http ?: ApiClient.okHttp(
        tokens,
        baseUrl,
        clientVersion = releaseClientVersion()
    )
    val api: VulubuApi = api ?: ApiClient.create(baseUrl, this.http)

    /** #37: only the release build sends its versions at login; debug builds send nothing. */
    private fun releaseClientVersion(): ClientVersion? = if (BuildConfig.DEBUG) {
        null
    } else {
        ClientVersion(
            BuildConfig.VERSION_NAME,
            Build.VERSION.SDK_INT
        )
    }

    fun requestSync() = sched.requestNow()

    val entries by lazy { EntryRepository(db) { requestSync() } }
    val catalog by lazy { CatalogRepository(this.api, db) }
    val shows by lazy { ShowRepository(this.api, db) { requestSync() } }

    /** Issue #96: the type buttons pressed in "My entries", kept on the phone. */
    val entryTypes by lazy {
        EntryTypesStore(appContext.getSharedPreferences(EntryTypesStore.FILE, Context.MODE_PRIVATE))
    }

    val social by lazy {
        SocialRepository(this.api, tokens) {
            sched.cancel()
            clearLocalData()
        }
    }
    val artwork by lazy { ArtworkStore(artworkDir, db.works(), this.http) }
    val syncer by lazy { Syncer(this.api, db, artwork) }
    val auth by lazy {
        AuthRepository(
            this.api,
            tokens,
            onLoggedIn = { email ->
                // The local data of another account (refused refresh, then a new login) goes.
                val owner = db.syncMeta().get(ACCOUNT)
                if (owner != null && owner != email) clearLocalData()
                db.syncMeta().put(SyncMetaEntity(ACCOUNT, email))
                sched.schedulePeriodic()
                sched.requestNow()
            },
            onLoggedOut = {
                sched.cancel()
                clearLocalData()
            }
        )
    }

    private suspend fun clearLocalData() = withContext(Dispatchers.IO) {
        db.clearAllTables()
        artworkDir.deleteRecursively()
    }

    companion object {
        private const val ACCOUNT = "account"
    }
}
