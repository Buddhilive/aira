package com.buddhilive.aira.data

import com.buddhilive.aira.model.AppSettings
import com.buddhilive.aira.model.AttachedFile
import com.buddhilive.aira.model.AttachmentKind
import com.buddhilive.aira.model.ChatError
import com.buddhilive.aira.model.ChatMessage
import com.buddhilive.aira.model.ContextCompactionState
import com.buddhilive.aira.model.Conversation
import com.buddhilive.aira.model.MessageRole
import com.buddhilive.aira.model.PersistedAppState
import com.buddhilive.aira.model.PubMedGrounding
import kotlinx.serialization.json.Json
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.Types

object AiraDatabase {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val lock = Any()
    private var initialized = false

    private fun airaDir(): File {
        val home = System.getProperty("user.home") ?: "."
        return File(home, ".aira").apply { if (!exists()) mkdirs() }
    }

    private fun dbFile(): File = File(airaDir(), "aira.db")

    private fun legacyStateFile(): File = File(airaDir(), "state.json")

    private fun openConnection(): Connection {
        val conn = DriverManager.getConnection("jdbc:sqlite:${dbFile().absolutePath}")
        conn.createStatement().use { st ->
            st.execute("PRAGMA foreign_keys = ON")
            st.execute("PRAGMA busy_timeout = 5000")
        }
        return conn
    }

    private fun ensureInitialized() {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            openConnection().use { conn ->
                conn.createStatement().use { st ->
                    st.execute("PRAGMA journal_mode = WAL")
                    st.execute(
                        """
                        CREATE TABLE IF NOT EXISTS app_state (
                            key TEXT PRIMARY KEY,
                            value TEXT NOT NULL
                        )
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        CREATE TABLE IF NOT EXISTS conversations (
                            id TEXT PRIMARY KEY,
                            title TEXT NOT NULL,
                            updated_at_ms INTEGER NOT NULL,
                            compaction_json TEXT,
                            context_tokens INTEGER,
                            pubmed_enabled INTEGER NOT NULL DEFAULT 0
                        )
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        CREATE TABLE IF NOT EXISTS messages (
                            id TEXT PRIMARY KEY,
                            conversation_id TEXT NOT NULL,
                            seq INTEGER NOT NULL,
                            role TEXT NOT NULL,
                            content TEXT NOT NULL,
                            reasoning TEXT NOT NULL DEFAULT '',
                            is_thinking_done INTEGER NOT NULL DEFAULT 0,
                            is_stopped INTEGER NOT NULL DEFAULT 0,
                            error_json TEXT,
                            pubmed_json TEXT,
                            timestamp_ms INTEGER NOT NULL,
                            FOREIGN KEY(conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
                        )
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        CREATE TABLE IF NOT EXISTS attachments (
                            id TEXT PRIMARY KEY,
                            message_id TEXT NOT NULL,
                            conversation_id TEXT NOT NULL,
                            name TEXT NOT NULL,
                            size_bytes INTEGER NOT NULL,
                            kind TEXT NOT NULL,
                            mime_type TEXT NOT NULL,
                            local_path TEXT NOT NULL,
                            duration_seconds REAL,
                            width_px INTEGER,
                            height_px INTEGER,
                            FOREIGN KEY(message_id) REFERENCES messages(id) ON DELETE CASCADE,
                            FOREIGN KEY(conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
                        )
                        """.trimIndent(),
                    )
                    st.execute("CREATE INDEX IF NOT EXISTS idx_messages_conv ON messages(conversation_id, seq)")
                    st.execute("CREATE INDEX IF NOT EXISTS idx_attachments_msg ON attachments(message_id)")
                }

                ensureConversationCompactionColumns(conn)
                ensurePubMedColumns(conn)
                migrateLegacySettingsIfNeeded(conn)
            }
            initialized = true
        }
    }

    private fun ensureConversationCompactionColumns(conn: Connection) {
        val existingColumns = mutableSetOf<String>()
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(conversations)").use { rs ->
                while (rs.next()) {
                    existingColumns += rs.getString("name").lowercase()
                }
            }
        }
        if ("compaction_json" !in existingColumns) {
            conn.createStatement().use { st ->
                st.execute("ALTER TABLE conversations ADD COLUMN compaction_json TEXT")
            }
        }
        if ("context_tokens" !in existingColumns) {
            conn.createStatement().use { st ->
                st.execute("ALTER TABLE conversations ADD COLUMN context_tokens INTEGER")
            }
        }
    }

    private fun ensurePubMedColumns(conn: Connection) {
        val convColumns = mutableSetOf<String>()
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(conversations)").use { rs ->
                while (rs.next()) {
                    convColumns += rs.getString("name").lowercase()
                }
            }
        }
        if ("pubmed_enabled" !in convColumns) {
            conn.createStatement().use { st ->
                st.execute("ALTER TABLE conversations ADD COLUMN pubmed_enabled INTEGER NOT NULL DEFAULT 0")
            }
        }

        val msgColumns = mutableSetOf<String>()
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(messages)").use { rs ->
                while (rs.next()) {
                    msgColumns += rs.getString("name").lowercase()
                }
            }
        }
        if ("pubmed_json" !in msgColumns) {
            conn.createStatement().use { st ->
                st.execute("ALTER TABLE messages ADD COLUMN pubmed_json TEXT")
            }
        }
    }

    private fun migrateLegacySettingsIfNeeded(conn: Connection) {
        val hasSettings = conn.prepareStatement("SELECT 1 FROM app_state WHERE key = 'settings' LIMIT 1").use { ps ->
            ps.executeQuery().use { rs -> rs.next() }
        }
        if (hasSettings) return

        val legacyFile = legacyStateFile()
        if (!legacyFile.exists() || !legacyFile.isFile) return

        val legacyState = runCatching {
            json.decodeFromString(PersistedAppState.serializer(), legacyFile.readText(Charsets.UTF_8))
        }.getOrNull() ?: return

        val migratedSettings = AppSettings(
            themeMode = legacyState.settings.themeMode,
            hfToken = legacyState.settings.hfToken,
            medGemmaDownloaded = legacyState.settings.medGemmaDownloaded,
        )
        putAppStateValue(conn, "settings", json.encodeToString(AppSettings.serializer(), migratedSettings))
        putAppStateValue(conn, "sidebar_collapsed", legacyState.sidebarCollapsed.toString())
    }

    private fun putAppStateValue(conn: Connection, key: String, value: String) {
        conn.prepareStatement(
            """
            INSERT INTO app_state(key, value) VALUES (?, ?)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, key)
            ps.setString(2, value)
            ps.executeUpdate()
        }
    }

    fun load(): PersistedAppState? = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                var settingsJson: String? = null
                var sidebarCollapsed = false

                conn.prepareStatement("SELECT key, value FROM app_state").use { ps ->
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            when (rs.getString("key")) {
                                "settings" -> settingsJson = rs.getString("value")
                                "sidebar_collapsed" -> sidebarCollapsed = rs.getString("value").toBoolean()
                            }
                        }
                    }
                }

                val settings = settingsJson?.let { raw ->
                    runCatching { json.decodeFromString(AppSettings.serializer(), raw) }.getOrNull()
                } ?: AppSettings()

                val attachmentsByMsg = mutableMapOf<String, MutableList<AttachedFile>>()
                conn.prepareStatement(
                    """
                    SELECT id, message_id, name, size_bytes, kind, mime_type, local_path,
                           duration_seconds, width_px, height_px
                    FROM attachments
                    """.trimIndent(),
                ).use { ps ->
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            val msgId = rs.getString("message_id")
                            val kind = runCatching {
                                AttachmentKind.valueOf(rs.getString("kind"))
                            }.getOrDefault(AttachmentKind.IMAGE)
                            val dur = rs.getDouble("duration_seconds").let { if (rs.wasNull()) null else it }
                            val w = rs.getInt("width_px").let { if (rs.wasNull()) null else it }
                            val h = rs.getInt("height_px").let { if (rs.wasNull()) null else it }

                            attachmentsByMsg.getOrPut(msgId) { mutableListOf() }.add(
                                AttachedFile(
                                    id = rs.getString("id"),
                                    name = rs.getString("name"),
                                    sizeBytes = rs.getLong("size_bytes"),
                                    kind = kind,
                                    mimeType = rs.getString("mime_type"),
                                    localPath = rs.getString("local_path"),
                                    durationSeconds = dur,
                                    widthPx = w,
                                    heightPx = h,
                                ),
                            )
                        }
                    }
                }

                val messagesByConv = mutableMapOf<String, MutableList<ChatMessage>>()
                conn.prepareStatement(
                    """
                    SELECT id, conversation_id, role, content, reasoning, is_thinking_done,
                           is_stopped, error_json, pubmed_json, timestamp_ms
                    FROM messages
                    ORDER BY conversation_id, seq ASC
                    """.trimIndent(),
                ).use { ps ->
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            val convId = rs.getString("conversation_id")
                            val msgId = rs.getString("id")
                            val role = runCatching {
                                MessageRole.valueOf(rs.getString("role"))
                            }.getOrDefault(MessageRole.USER)
                            val errJson = rs.getString("error_json")
                            val error = errJson?.let { raw ->
                                runCatching { json.decodeFromString(ChatError.serializer(), raw) }.getOrNull()
                            }
                            val pubmedJson = rs.getString("pubmed_json")
                            val pubmedGrounding = pubmedJson?.let { raw ->
                                runCatching { json.decodeFromString(PubMedGrounding.serializer(), raw) }.getOrNull()
                            }

                            messagesByConv.getOrPut(convId) { mutableListOf() }.add(
                                ChatMessage(
                                    id = msgId,
                                    role = role,
                                    content = rs.getString("content"),
                                    timestampMs = rs.getLong("timestamp_ms"),
                                    attachments = attachmentsByMsg[msgId].orEmpty(),
                                    reasoning = rs.getString("reasoning"),
                                    isThinkingDone = rs.getInt("is_thinking_done") != 0,
                                    isStopped = rs.getInt("is_stopped") != 0,
                                    error = error,
                                    pubmedGrounding = pubmedGrounding,
                                ),
                            )
                        }
                    }
                }

                val conversations = mutableListOf<Conversation>()
                conn.prepareStatement(
                    "SELECT id, title, updated_at_ms, compaction_json, context_tokens, pubmed_enabled FROM conversations ORDER BY updated_at_ms DESC",
                ).use { ps ->
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            val convId = rs.getString("id")
                            val compactionJson = rs.getString("compaction_json")
                            val compaction = compactionJson?.let { raw ->
                                runCatching {
                                    json.decodeFromString(ContextCompactionState.serializer(), raw)
                                }.getOrNull()
                            }
                            val contextTokens = rs.getInt("context_tokens").let { if (rs.wasNull()) null else it }
                            val pubmedEnabled = rs.getInt("pubmed_enabled") != 0
                            conversations.add(
                                Conversation(
                                    id = convId,
                                    title = rs.getString("title"),
                                    messages = messagesByConv[convId].orEmpty(),
                                    updatedAtMs = rs.getLong("updated_at_ms"),
                                    compaction = compaction,
                                    contextTokens = contextTokens,
                                    pubmedEnabled = pubmedEnabled,
                                ),
                            )
                        }
                    }
                }

                PersistedAppState(
                    conversations = conversations,
                    settings = settings,
                    sidebarCollapsed = sidebarCollapsed,
                )
            }
        }.getOrNull()
    }

    fun saveSettingsAndUi(settings: AppSettings, sidebarCollapsed: Boolean) = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.autoCommit = false
                try {
                    putAppStateValue(conn, "settings", json.encodeToString(AppSettings.serializer(), settings))
                    putAppStateValue(conn, "sidebar_collapsed", sidebarCollapsed.toString())
                    conn.commit()
                } catch (e: Exception) {
                    conn.rollback()
                    throw e
                }
            }
        }
    }

    fun upsertConversation(conversation: Conversation) = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.autoCommit = false
                try {
                    conn.prepareStatement(
                        """
                        INSERT INTO conversations(id, title, updated_at_ms, compaction_json, context_tokens, pubmed_enabled)
                        VALUES (?, ?, ?, ?, ?, ?)
                        ON CONFLICT(id) DO UPDATE SET
                            title = excluded.title,
                            updated_at_ms = excluded.updated_at_ms,
                            compaction_json = excluded.compaction_json,
                            context_tokens = excluded.context_tokens,
                            pubmed_enabled = excluded.pubmed_enabled
                        """.trimIndent(),
                    ).use { ps ->
                        ps.setString(1, conversation.id)
                        ps.setString(2, conversation.title)
                        ps.setLong(3, conversation.updatedAtMs)
                        if (conversation.compaction != null) {
                            ps.setString(
                                4,
                                json.encodeToString(ContextCompactionState.serializer(), conversation.compaction),
                            )
                        } else {
                            ps.setNull(4, Types.VARCHAR)
                        }
                        if (conversation.contextTokens != null) {
                            ps.setInt(5, conversation.contextTokens)
                        } else {
                            ps.setNull(5, Types.INTEGER)
                        }
                        ps.setInt(6, if (conversation.pubmedEnabled) 1 else 0)
                        ps.executeUpdate()
                    }

                    // Replace messages & attachments cleanly so regenerate / metadata updates stay exact
                    conn.prepareStatement("DELETE FROM attachments WHERE conversation_id = ?").use { ps ->
                        ps.setString(1, conversation.id)
                        ps.executeUpdate()
                    }
                    conn.prepareStatement("DELETE FROM messages WHERE conversation_id = ?").use { ps ->
                        ps.setString(1, conversation.id)
                        ps.executeUpdate()
                    }

                    conn.prepareStatement(
                        """
                        INSERT INTO messages(
                            id, conversation_id, seq, role, content, reasoning,
                            is_thinking_done, is_stopped, error_json, pubmed_json, timestamp_ms
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """.trimIndent(),
                    ).use { msgPs ->
                        conn.prepareStatement(
                            """
                            INSERT INTO attachments(
                                id, message_id, conversation_id, name, size_bytes, kind,
                                mime_type, local_path, duration_seconds, width_px, height_px
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """.trimIndent(),
                        ).use { attPs ->
                            conversation.messages.forEachIndexed { index, msg ->
                                msgPs.setString(1, msg.id)
                                msgPs.setString(2, conversation.id)
                                msgPs.setInt(3, index)
                                msgPs.setString(4, msg.role.name)
                                msgPs.setString(5, msg.content)
                                msgPs.setString(6, msg.reasoning)
                                msgPs.setInt(7, if (msg.isThinkingDone) 1 else 0)
                                msgPs.setInt(8, if (msg.isStopped) 1 else 0)
                                if (msg.error != null) {
                                    msgPs.setString(9, json.encodeToString(ChatError.serializer(), msg.error))
                                } else {
                                    msgPs.setNull(9, Types.VARCHAR)
                                }
                                if (msg.pubmedGrounding != null) {
                                    // Persist compact citation metadata only (drop abstract bodies)
                                    val compact = msg.pubmedGrounding.copy(
                                        articles = msg.pubmedGrounding.articles.map { it.copy(abstractText = "") },
                                    )
                                    msgPs.setString(10, json.encodeToString(PubMedGrounding.serializer(), compact))
                                } else {
                                    msgPs.setNull(10, Types.VARCHAR)
                                }
                                msgPs.setLong(11, msg.timestampMs)
                                msgPs.addBatch()

                                msg.attachments.forEach { att ->
                                    attPs.setString(1, att.id)
                                    attPs.setString(2, msg.id)
                                    attPs.setString(3, conversation.id)
                                    attPs.setString(4, att.name)
                                    attPs.setLong(5, att.sizeBytes)
                                    attPs.setString(6, att.kind.name)
                                    attPs.setString(7, att.mimeType)
                                    attPs.setString(8, att.localPath)
                                    if (att.durationSeconds != null) {
                                        attPs.setDouble(9, att.durationSeconds)
                                    } else {
                                        attPs.setNull(9, Types.REAL)
                                    }
                                    if (att.widthPx != null) {
                                        attPs.setInt(10, att.widthPx)
                                    } else {
                                        attPs.setNull(10, Types.INTEGER)
                                    }
                                    if (att.heightPx != null) {
                                        attPs.setInt(11, att.heightPx)
                                    } else {
                                        attPs.setNull(11, Types.INTEGER)
                                    }
                                    attPs.addBatch()
                                }
                            }
                            msgPs.executeBatch()
                            attPs.executeBatch()
                        }
                    }

                    conn.commit()
                } catch (e: Exception) {
                    conn.rollback()
                    throw e
                }
            }
        }
    }

    fun deleteConversation(conversationId: String) = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.prepareStatement("DELETE FROM conversations WHERE id = ?").use { ps ->
                    ps.setString(1, conversationId)
                    ps.executeUpdate()
                }
            }
        }
    }

    fun clearAllConversations() = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.autoCommit = false
                try {
                    conn.createStatement().use { st ->
                        st.executeUpdate("DELETE FROM attachments")
                        st.executeUpdate("DELETE FROM messages")
                        st.executeUpdate("DELETE FROM conversations")
                    }
                    conn.commit()
                } catch (e: Exception) {
                    conn.rollback()
                    throw e
                }
            }
        }
    }
}
