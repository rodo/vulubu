package org.quiedeville.vulubu.testing

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.quiedeville.vulubu.AppContainer
import org.quiedeville.vulubu.VulubuApp
import org.quiedeville.vulubu.data.auth.SecureTokenStore
import org.quiedeville.vulubu.data.local.VulubuDatabase

/** Counts the sync requests instead of using WorkManager. */
class RecordingScheduler : AppContainer.Scheduler {
    var now = 0
    var periodic = 0
    var cancelled = 0

    override fun requestNow() {
        now++
    }

    override fun schedulePeriodic() {
        periodic++
    }

    override fun cancel() {
        cancelled++
    }
}

class TestEnv(loggedIn: Boolean = true) {
    val context: Context = ApplicationProvider.getApplicationContext()
    val api = FakeApi()
    val scheduler = RecordingScheduler()

    // Synchronous Room: under Robolectric, a query resumed on the paused main
    // looper from Room's own threads never completes in Compose tests.
    val db: VulubuDatabase = Room.inMemoryDatabaseBuilder(context, VulubuDatabase::class.java)
        .allowMainThreadQueries()
        .setQueryExecutor { it.run() }
        .setTransactionExecutor { it.run() }
        .build()
    val tokens =
        SecureTokenStore(
            context.getSharedPreferences("test-session", Context.MODE_PRIVATE).also {
                it.edit().clear().commit()
            }
        )
    val container =
        AppContainer(
            context,
            tokens,
            db,
            baseUrl = "http://localhost/api/v1/",
            api = api,
            scheduler = scheduler
        )

    init {
        if (loggedIn) tokens.save(org.quiedeville.vulubu.core.api.TokenPair("access", "refresh"))
        (context as VulubuApp).container = container
    }

    fun close() = db.close()
}
