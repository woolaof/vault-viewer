package dev.woolaof.vault.app

import android.app.Activity
import android.content.res.Configuration
import android.os.Bundle

/**
 * 主题必须在 setContentView 之前定下来，所以放在基类里。
 * 外观存在 Settings.theme：system / light / dark。
 */
open class ThemedActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(themeRes(this))
        super.onCreate(savedInstanceState)
    }

    companion object {
        const val SYSTEM = "system"
        const val LIGHT = "light"
        const val DARK = "dark"

        fun themeRes(activity: Activity): Int {
            val dark = when (Settings(activity).theme) {
                DARK -> true
                LIGHT -> false
                else -> (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
            }
            return if (dark) R.style.Theme_VaultViewer_Dark else R.style.Theme_VaultViewer
        }
    }
}
