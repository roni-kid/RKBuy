package com.rkbuy.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Which phone account (SIM) the owner assigned to a catalog network. Stored as id + component. */
data class SimRef(val id: String, val component: String)

/**
 * Settings persisted in DataStore.
 *
 * Network IDs come dynamically from `catalog.json` (e.g. `"${networkId}_account_id"`), preserving
 * existing saved SIM mappings with zero hardcoded network names or USSD codes in code.
 * The mapping is always chosen by the owner; it is never guessed from carrier names.
 */
class SettingsStore(private val context: Context) {

    private fun idKey(networkId: String) = stringPreferencesKey("${networkId}_account_id")
    private fun componentKey(networkId: String) = stringPreferencesKey("${networkId}_account_component")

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
