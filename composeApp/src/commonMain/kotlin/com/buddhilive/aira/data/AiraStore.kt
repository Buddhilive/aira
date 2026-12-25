package com.buddhilive.aira.data

import com.buddhilive.aira.clearAllConversations
import com.buddhilive.aira.deleteAllConversationAttachments
import com.buddhilive.aira.deleteConversationAttachments
import com.buddhilive.aira.deleteConversationById
import com.buddhilive.aira.loadPersistedState
import com.buddhilive.aira.model.AppSettings
import com.buddhilive.aira.model.Conversation
import com.buddhilive.aira.model.PersistedAppState
import com.buddhilive.aira.saveSettingsAndUi
import com.buddhilive.aira.upsertConversation

object AiraStore {
    fun load(): PersistedAppState? = loadPersistedState()

    fun saveSettings(settings: AppSettings, sidebarCollapsed: Boolean) {
        saveSettingsAndUi(settings, sidebarCollapsed)
    }

    fun saveConversation(conversation: Conversation) {
        upsertConversation(conversation)
    }

    fun deleteConversation(conversationId: String) {
        deleteConversationById(conversationId)
        deleteConversationAttachments(conversationId)
    }

    fun clearAll() {
        clearAllConversations()
        deleteAllConversationAttachments()
    }
}
