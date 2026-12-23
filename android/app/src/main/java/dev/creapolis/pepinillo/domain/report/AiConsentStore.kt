package dev.creapolis.pepinillo.domain.report

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.creapolis.pepinillo.core.auth.AuthStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

enum class AiConsent { Undecided, Granted, Declined }

/**
 * Permission to send focus statistics to the cloud AI (#618). Stored per
 * account, so signing in with another account asks again. Device-local.
 */
@Singleton
class AiConsentStore(
    private val prefs: SharedPreferences,
    private val authStore: AuthStore,
) {
    @Inject
    constructor(@ApplicationContext context: Context, authStore: AuthStore) :
        this(context.getSharedPreferences("ai_consent", Context.MODE_PRIVATE), authStore)

    private val changes = MutableStateFlow(0)

    val consent: Flow<AiConsent> =
        combine(changes, authStore.isLoggedIn) { _, _ -> current() }.distinctUntilChanged()

    fun current(): AiConsent {
        val key = key() ?: return AiConsent.Undecided
        if (!prefs.contains(key)) return AiConsent.Undecided
        return if (prefs.getBoolean(key, false)) AiConsent.Granted else AiConsent.Declined
    }

    fun set(granted: Boolean) {
        val key = key() ?: return
        prefs.edit().putBoolean(key, granted).apply()
        changes.value++
    }

    private fun key(): String? = authStore.getUserId()?.let { "cloud_ai_$it" }
}
