package com.buddhilive.aira.data

import com.buddhilive.aira.model.PersistedAppState
import com.buddhilive.aira.readPersistedStateJson
import com.buddhilive.aira.writePersistedStateJson
import kotlinx.serialization.json.Json

object AiraStore {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(): PersistedAppState? {
        val raw = readPersistedStateJson() ?: return null
        return runCatching {
            json.decodeFromString(PersistedAppState.serializer(), raw)
        }.getOrNull()
    }

    fun save(state: PersistedAppState) {
        val raw = json.encodeToString(PersistedAppState.serializer(), state)
        writePersistedStateJson(raw)
    }
}
