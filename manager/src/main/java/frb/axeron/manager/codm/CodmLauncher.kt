package frb.axeron.manager.codm

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

internal object CodmLauncher {
    private val packages = listOf(
        "com.activision.callofduty.shooter",
        "com.garena.game.codm",
        "com.tencent.tmgp.kr.codm",
        "com.vng.codmvn",
    )

    fun open(context: Context): Boolean {
        for (packageName in packages) {
            try {
                val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: continue
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: ActivityNotFoundException) {
                // The app may have been disabled or removed since resolving the intent.
            } catch (_: SecurityException) {
                // A device policy may block launching this edition.
            }
        }
        return false
    }
}
