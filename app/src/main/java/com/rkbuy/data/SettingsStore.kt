package com.rkbuy.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Which phone account (SIM) the owner assigned to a catalog network. Stored as id + component. */
data class SimRef(val id: String, val component: String)

/**
 * Settings persisted in DataStore:
 * - Dynamic SIM assignments keyed by catalog `networkId` (never guessed from carrier names).
 * - [dryRunEnabled]: defaults to `true` so a fresh install is safe by default.
 * - [maxRepeatCap]: hard repeat cap per Section 10, defaults to [DEFAULT_MAX_REPEAT_CAP] (`5`),
 *   clamped to [MIN_REPEAT_CAP]..[MAX_REPEAT_CAP_LIMIT] (`1..20`).
 */
class SettingsStore(private val context: Context) {

    companion object {
        const val DEFAULT_DRY_RUN_ENABLED = true
        const val DEFAULT_MAX_REPEAT_CAP = 5
        const val MIN_REPEAT_CAP = 1
        const val MAX_REPEAT_CAP_LIMIT = 20

        const val DEFAULT_SMS_TIMEOUT_SECONDS = 90
        const val MIN_SMS_TIMEOUT_SECONDS = 30
        const val MAX_SMS_TIMEOUT_SECONDS = 180

        const val DEFAULT_DARK_THEME = true

        private val KEY_DRY_RUN_ENABLED = booleanPreferencesKey("dry_run_enabled")
        private val KEY_MAX_REPEAT_CAP = intPreferencesKey("max_repeat_cap")
        private val KEY_SMS_TIMEOUT_SECONDS = intPreferencesKey("sms_confirmation_timeout_seconds")
        private val KEY_DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    private fun idKey(networkId: String) = stringPreferencesKey("${networkId}_account_id")
    private fun componentKey(networkId: String) = stringPreferencesKey("${networkId}_account_component")

    val dryRunEnabled: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_DRY_RUN_ENABLED] ?: DEFAULT_DRY_RUN_ENABLED
    }

    val maxRepeatCap: Flow<Int> = context.dataStore.data.map { prefs ->
        (prefs[KEY_MAX_REPEAT_CAP] ?: DEFAULT_MAX_REPEAT_CAP)
            .coerceIn(MIN_REPEAT_CAP, MAX_REPEAT_CAP_LIMIT)
    }

    val smsConfirmationTimeoutSeconds: Flow<Int> = context.dataStore.data.map { prefs ->
        (prefs[KEY_SMS_TIMEOUT_SECONDS] ?: DEFAULT_SMS_TIMEOUT_SECONDS)
            .coerceIn(MIN_SMS_TIMEOUT_SECONDS, MAX_SMS_TIMEOUT_SECONDS)
    }

    val darkTheme: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_DARK_THEME] ?: DEFAULT_DARK_THEME
    }

    suspend fun setDryRunEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_DRY_RUN_ENABLED] = enabled
        }
    }

    suspend fun setMaxRepeatCap(cap: Int) {
        val clamped = cap.coerceIn(MIN_REPEAT_CAP, MAX_REPEAT_CAP_LIMIT)
        context.dataStore.edit { prefs ->
            prefs[KEY_MAX_REPEAT_CAP] = clamped
        }
    }

    suspend fun setSmsConfirmationTimeoutSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(MIN_SMS_TIMEOUT_SECONDS, MAX_SMS_TIMEOUT_SECONDS)
        context.dataStore.edit { prefs ->
            prefs[KEY_SMS_TIMEOUT_SECONDS] = clamped
        }
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_DARK_THEME] = dark
        }
    }

    /** Observes SIM assignments for the given catalog [networkIds]. */
    fun simMapping(networkIds: Collection<String>): Flow<Map<String, SimRef>> =
        context.dataStore.data.map { prefs ->
            buildMap {
                for (networkId in networkIds) {
                    val id = prefs[idKey(networkId)]
                    val component = prefs[componentKey(networkId)]
                    if (id != null && component != null) {
                        put(networkId, SimRef(id, component))
                    }
                }
            }
        }

    /**
     * Assigns [sim] to [networkId]. If [sim] was assigned to another network in [allNetworkIds],
     * that other assignment is cleared so one SIM cannot be mapped to two networks at once.
     */
    suspend fun assign(networkId: String, allNetworkIds: Collection<String>, sim: SimRef) {
        context.dataStore.edit { prefs ->
            for (otherId in allNetworkIds) {
                if (otherId != networkId &&
                    prefs[idKey(otherId)] == sim.id &&
                    prefs[componentKey(otherId)] == sim.component
                ) {
                    prefs.remove(idKey(otherId))
                    prefs.remove(componentKey(otherId))
                }
            }
            prefs[idKey(networkId)] = sim.id
            prefs[componentKey(networkId)] = sim.component
        }
    }

    suspend fun clear(networkId: String) {
        context.dataStore.edit { prefs ->
            prefs.remove(idKey(networkId))
            prefs.remove(componentKey(networkId))
        }
    }
}
