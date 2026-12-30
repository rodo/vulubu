package org.quiedeville.vulubu.ui.entry

import android.content.Context
import android.content.Intent
import kotlinx.serialization.json.JsonObject
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.VulubuJson
import org.quiedeville.vulubu.core.model.ShareMessage
import org.quiedeville.vulubu.core.model.WorkDetails
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.WorkEntity

/**
 * SOC-12 (issue #126): share a work outside vulubu with the standard Android sharing only, no
 * third-party SDK and no shortcut per app: every messaging app installed (WhatsApp, Signal,
 * Snapchat…) shows up in the system share sheet by itself.
 */
object ShareWork {
    /** The message in the app's language, without status, then the link when there is one. */
    fun text(context: Context, work: WorkEntity, url: String?): String {
        val details = WorkDetails.parse(
            WorkType.fromApiValue(work.type),
            VulubuJson.decodeFromString(JsonObject.serializer(), work.detailsJson)
        )
        val message = ShareMessage.build(
            work.title,
            work.year,
            details,
            quoted = { context.getString(R.string.share_work_quoted, it) },
            by = { context.getString(R.string.share_work_by, it) }
        )
        return ShareMessage.text(message, url)
    }

    /** `ACTION_SEND` (`text/plain`) wrapped in the system chooser. */
    fun intent(context: Context, text: String, subject: String): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, subject)
        }
        return Intent.createChooser(send, context.getString(R.string.share_work_chooser))
    }
}
