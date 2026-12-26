package org.quiedeville.vulubu

import android.app.Application
import org.quiedeville.vulubu.data.auth.SecureTokenStore
import org.quiedeville.vulubu.data.local.VulubuDatabase

class VulubuApp : Application() {
    private var current: AppContainer? = null

    /** Built at first use; the tests set their own (no Android Keystore under Robolectric). */
    var container: AppContainer
        get() = current
            ?: AppContainer(this, SecureTokenStore.create(this), VulubuDatabase.build(this)).also {
                current =
                    it
            }
        set(value) {
            current = value
        }
}
