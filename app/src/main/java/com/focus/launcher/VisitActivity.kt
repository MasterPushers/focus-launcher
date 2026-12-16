package com.focus.launcher

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focus.launcher.data.darkFor
import com.focus.launcher.service.FocusAccessibilityService
import com.focus.launcher.ui.block.VisitCard
import com.focus.launcher.ui.block.VisitRequest
import com.focus.launcher.ui.block.VisitScreen
import com.focus.launcher.ui.launchOptions
import com.focus.launcher.ui.launchTarget
import com.focus.launcher.ui.start
import com.focus.launcher.ui.theme.FocusTheme
import com.focus.launcher.ui.theme.applyCardWindow
import com.focus.launcher.ui.theme.systemDark

/**
 * The visit card ("pause before opening", issues 65-67), a see-through window over the app or the
 * home screen. Raised by the launch gate when an app with a timer is opened from Focus, or by the
 * timer service over an app opened from elsewhere, at the end of a visit, and after a lock.
 *
 * Like the wall ([BlockActivity]) it never lingers: once out of sight it is gone. Except when the
 * screen turns off: then it stays, because after unlocking the app underneath is back in front
 * without a window event, and the card would not come back. Off and on again is no way past it.
 */
class VisitActivity : ComponentActivity() {
    private var request by mutableStateOf<VisitRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        request = parse(intent)
        if (request == null) {
            finish()
            return
        }
        applyCardWindow(Graph.settings.value.darkFor(systemDark()))
        setContent {
            val settings by Graph.settings.flow.collectAsStateWithLifecycle()
            FocusTheme(settings, fill = false) {
                request?.let { current ->
                    VisitScreen(
                        request = current,
                        settings = settings,
                        onClose = { close(current) },
                        onChoose = { minutes -> choose(current, minutes) },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parse(intent)?.let { request = it }
    }

    override fun onStop() {
        super.onStop()
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        if (!isChangingConfigurations && screenOn) finish()
    }

    /** Close, Go back, Back, or a tap beside the card: the app does not open (or goes away). */
    private fun close(current: VisitRequest) {
        if (current.overApp && !current.preview) {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }

    private fun choose(current: VisitRequest, minutes: Int) {
        val pkg = current.packageName
        if (current.preview) {
            if (current.card != VisitCard.PAUSE) {
                finish()
                return
            }
            // The preview goes on to show how the visit would end, as set.
            val lock = Graph.settings.value.lockAfterVisitMin
            request = current.copy(
                card = if (lock > 0) VisitCard.LOCKED else VisitCard.ENDED,
                visitMinutes = minutes,
                lockedUntil = System.currentTimeMillis() + lock * 60_000L,
            )
            return
        }
        when (current.card) {
            VisitCard.PAUSE -> Graph.limits.startVisit(pkg, minutes)
            VisitCard.ENDED -> Graph.limits.extendVisit(pkg, minutes)
            VisitCard.LOCKED -> return
        }
        if (current.overApp) {
            // The app is right underneath and was never left; the service takes it from here.
            FocusAccessibilityService.backTo(pkg)
        } else {
            val entry = launchTarget(current.appKey, pkg)
            if (entry != null) start(this, entry)
            else packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it, launchOptions(this)) }
        }
        finish()
    }

    private fun parse(intent: Intent?): VisitRequest? {
        val pkg = intent?.getStringExtra(EXTRA_PACKAGE) ?: return null
        val card = VisitCard.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_CARD) } ?: return null
        val preview = intent.getBooleanExtra(EXTRA_PREVIEW, false)
        val limits = Graph.limits
        val settings = Graph.settings.value
        return VisitRequest(
            card = card,
            packageName = pkg,
            label = if (preview) "Example app" else Graph.apps.labelForPackage(pkg),
            appKey = intent.getStringExtra(EXTRA_APP_KEY),
            overApp = intent.getBooleanExtra(EXTRA_OVER_APP, false),
            // A preview opened straight on the end or the lock shows it with settings' numbers.
            visitMinutes = if (preview) settings.visitOptions.minOrNull() ?: 0 else limits.visitMinutes(pkg),
            leftMs = intent.getLongExtra(EXTRA_LEFT, -1L),
            lockedUntil = if (preview) {
                System.currentTimeMillis() + (settings.lockAfterVisitMin.takeIf { it > 0 } ?: 5) * 60_000L
            } else {
                limits.lockedUntil(pkg)
            },
            preview = preview,
        )
    }

    companion object {
        private const val EXTRA_CARD = "card"
        private const val EXTRA_PACKAGE = "package"
        private const val EXTRA_APP_KEY = "app_key"
        private const val EXTRA_OVER_APP = "over_app"
        private const val EXTRA_LEFT = "left"
        private const val EXTRA_PREVIEW = "preview"

        fun intent(
            context: Context,
            card: VisitCard,
            packageName: String,
            overApp: Boolean,
            appKey: String? = null,
            leftMs: Long = -1L,
            preview: Boolean = false,
        ): Intent = Intent(context, VisitActivity::class.java)
            .putExtra(EXTRA_CARD, card.name)
            .putExtra(EXTRA_PACKAGE, packageName)
            .putExtra(EXTRA_APP_KEY, appKey)
            .putExtra(EXTRA_OVER_APP, overApp)
            .putExtra(EXTRA_LEFT, leftMs)
            .putExtra(EXTRA_PREVIEW, preview)
    }
}
