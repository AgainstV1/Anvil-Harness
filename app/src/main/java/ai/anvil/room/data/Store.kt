package ai.anvil.room.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import ai.anvil.room.model.AppState
import ai.anvil.room.model.defaultState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.roomStore by preferencesDataStore(name = "anvil_room")

/**
 * Everything lives in one JSON blob in app-private storage.
 * Simple on purpose: one file, one write, no migration machinery yet.
 */
class Store(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val key = stringPreferencesKey("state")

    val state: Flow<AppState> = context.roomStore.data.map { prefs ->
        val raw = prefs[key]
        if (raw.isNullOrBlank()) {
            defaultState()
        } else {
            runCatching { json.decodeFromString(AppState.serializer(), raw) }
                .getOrElse { defaultState() }
        }
    }

    suspend fun load(): AppState = state.first()

    suspend fun save(state: AppState) {
        context.roomStore.edit { prefs ->
            prefs[key] = json.encodeToString(AppState.serializer(), state)
        }
    }
}
