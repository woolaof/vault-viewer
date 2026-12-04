package dev.woolaof.vault.app

import android.content.Context
import dev.woolaof.vault.core.SyncEngine

/** 设置存在 app 私有目录，不需要额外权限。 */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)

    var owner: String
        get() = prefs.getString("owner", "woolaof") ?: "woolaof"
        set(value) = prefs.edit().putString("owner", value.trim()).apply()

    var repo: String
        get() = prefs.getString("repo", "obsidian_vault") ?: "obsidian_vault"
        set(value) = prefs.edit().putString("repo", value.trim()).apply()

    var branch: String
        get() = prefs.getString("branch", "main") ?: "main"
        set(value) = prefs.edit().putString("branch", value.trim()).apply()

    var token: String
        get() = prefs.getString("token", "") ?: ""
        set(value) = prefs.edit().putString("token", value.trim()).apply()

    /** system / light / dark */
    var theme: String
        get() = prefs.getString("theme", ThemedActivity.SYSTEM) ?: ThemedActivity.SYSTEM
        set(value) = prefs.edit().putString("theme", value).apply()

    val configured: Boolean
        get() = token.isNotBlank() && owner.isNotBlank() && repo.isNotBlank()
}

/** 工作区和状态文件的位置。 */
object VaultStore {
    fun root(context: Context) = java.io.File(context.filesDir, "vault")

    fun stateFile(context: Context) = java.io.File(context.filesDir, "vault-state.json")

    fun engine(context: Context, settings: Settings): SyncEngine {
        val api = dev.woolaof.vault.core.GitHubApi(
            owner = settings.owner,
            repo = settings.repo,
            branch = settings.branch,
            token = settings.token,
        )
        return SyncEngine(api, root(context), stateFile(context))
    }
}
