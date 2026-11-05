package dev.bogjot.music.account

import android.content.Context
import android.webkit.CookieManager
import dev.bogjot.music.sources.ytm.YtmSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Вход в Google (YouTube Music). Хранится только в памяти приложения на телефоне
 * (личные настройки, другие приложения их не видят) и никуда не отправляется,
 * кроме самого music.youtube.com.
 */
class AccountStore(context: Context) {

    private val prefs = context.getSharedPreferences("ytm_account", Context.MODE_PRIVATE)

    private val _session = MutableStateFlow(load())
    val session: StateFlow<YtmSession?> = _session.asStateFlow()

    /** Когда лайки последний раз подтягивались (мс), 0 — ещё ни разу. */
    var lastLikedSync: Long
        get() = prefs.getLong(KEY_LAST_SYNC, 0)
        set(value) = prefs.edit().putLong(KEY_LAST_SYNC, value).apply()

    fun save(session: YtmSession) {
        prefs.edit()
            .putString(KEY_COOKIE, session.cookie)
            .putString(KEY_VISITOR, session.visitorData)
            .putString(KEY_DATASYNC, session.dataSyncId)
            .putString(KEY_AUTH_USER, session.authUser)
            .putString(KEY_CLIENT_VERSION, session.clientVersion)
            .apply()
        _session.value = session
    }

    /** Выйти: забыть вход и стереть cookie окна входа. */
    fun clear() {
        prefs.edit().clear().apply()
        _session.value = null
        CookieManager.getInstance().apply {
            removeAllCookies(null)
            flush()
        }
    }

    private fun load(): YtmSession? {
        val cookie = prefs.getString(KEY_COOKIE, null)?.takeIf { it.isNotBlank() } ?: return null
        return YtmSession(
            cookie = cookie,
            visitorData = prefs.getString(KEY_VISITOR, null),
            dataSyncId = prefs.getString(KEY_DATASYNC, null),
            authUser = prefs.getString(KEY_AUTH_USER, null) ?: "0",
            clientVersion = prefs.getString(KEY_CLIENT_VERSION, null),
        )
    }

    private companion object {
        const val KEY_COOKIE = "cookie"
        const val KEY_VISITOR = "visitor_data"
        const val KEY_DATASYNC = "data_sync_id"
        const val KEY_AUTH_USER = "auth_user"
        const val KEY_CLIENT_VERSION = "client_version"
        const val KEY_LAST_SYNC = "last_liked_sync"
    }
}
