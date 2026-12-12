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

/** Which phone account (SIM) the owner assigned to a network. Stored as id + component. */
data class SimRef(val id: String, val component: String)

data class SimMapping(val telecel: SimRef?, val mtn: SimRef?)

enum class Network(val displayName: String, val testCode: String) {
    TELECEL("Telecel", "*700#"),
    MTN("MTN", "*170#"),
}

/**
 * Settings persisted in DataStore. Phase 0 only stores the SIM mapping.
 * The mapping is always chosen by the owner; it is never guessed from carrier names.
 */
class SettingsStore(private val context: Context) {

    private object Keys {
        val TELECEL_ID = stringPreferencesKey("telecel_account_id")
        val TELECEL_COMPONENT = stringPreferencesKey("telecel_account_component")
        val MTN_ID = stringPreferencesKey("mtn_account_id")
        val MTN_COMPONENT = stringPreferencesKey("mtn_account_component")
    }

    val simMapping: Flow<SimMapping> = context.dataStore.data.map { p ->
        SimMapping(
            telecel = ref(p[Keys.TELECEL_ID], p[Keys.TELECEL_COMPONENT]),
            mtn = ref(p[Keys.MTN_ID], p[Keys.MTN_COMPONENT]),
        )
    }

    private fun ref(id: String?, component: String?): SimRef? =
        if (id != null && component != null) SimRef(id, component) else null

    /** Assigns [sim] to [network]. If that SIM was assigned to the other network, that assignment is cleared. */
    suspend fun assign(network: Network, sim: SimRef) {
        context.dataStore.edit { p ->
            val (idKey, compKey, otherIdKey, otherCompKey) = when (network) {
                Network.TELECEL -> listOf(Keys.TELECEL_ID, Keys.TELECEL_COMPONENT, Keys.MTN_ID, Keys.MTN_COMPONENT)
                Network.MTN -> listOf(Keys.MTN_ID, Keys.MTN_COMPONENT, Keys.TELECEL_ID, Keys.TELECEL_COMPONENT)
            }
            p[idKey] = sim.id
            p[compKey] = sim.component
            if (p[otherIdKey] == sim.id && p[otherCompKey] == sim.component) {
                p.remove(otherIdKey)
                p.remove(otherCompKey)
            }
        }
    }

    suspend fun clear(network: Network) {
        context.dataStore.edit { p ->
            when (network) {
                Network.TELECEL -> { p.remove(Keys.TELECEL_ID); p.remove(Keys.TELECEL_COMPONENT) }
                Network.MTN -> { p.remove(Keys.MTN_ID); p.remove(Keys.MTN_COMPONENT) }
            }
        }
    }
}
