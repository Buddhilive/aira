package com.buddhilive.aira.data

import com.buddhilive.aira.model.AmbientNote
import com.buddhilive.aira.model.AppSettings
import com.buddhilive.aira.model.AttachedFile
import com.buddhilive.aira.model.AttachmentKind
import com.buddhilive.aira.model.BUILT_IN_SOAP_TEMPLATE_ID
import com.buddhilive.aira.model.ChatError
import com.buddhilive.aira.model.ChatMessage
import com.buddhilive.aira.model.ContextCompactionState
import com.buddhilive.aira.model.Conversation
import com.buddhilive.aira.model.MedicalRecord
import com.buddhilive.aira.model.MessageRole
import com.buddhilive.aira.model.NoteSectionValue
import com.buddhilive.aira.model.NoteTemplate
import com.buddhilive.aira.model.PagedResult
import com.buddhilive.aira.model.Patient
import com.buddhilive.aira.model.PatientInfo
import com.buddhilive.aira.model.PersistedAppState
import com.buddhilive.aira.model.PubMedGrounding
import com.buddhilive.aira.model.RecordCategory
import com.buddhilive.aira.model.RecordSourceFile
import com.buddhilive.aira.model.RecordStatus
import com.buddhilive.aira.model.StructuredRecordData
import com.buddhilive.aira.model.TemplateSection
import com.buddhilive.aira.model.builtInSoapTemplate
import kotlinx.serialization.builtins.ListSerializer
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
                    st.execute(
                        """
                        CREATE TABLE IF NOT EXISTS ambient_templates (
                            id TEXT PRIMARY KEY,
                            name TEXT NOT NULL,
                            description TEXT NOT NULL DEFAULT '',
                            sections_json TEXT NOT NULL,
                            schema_json TEXT NOT NULL,
                            is_built_in INTEGER NOT NULL DEFAULT 0,
                            updated_at_ms INTEGER NOT NULL
                        )
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        CREATE TABLE IF NOT EXISTS ambient_notes (
                            id TEXT PRIMARY KEY,
                            title TEXT NOT NULL,
                            template_id TEXT NOT NULL,
                            template_name TEXT NOT NULL,
                            patient_info_json TEXT NOT NULL,
                            sections_json TEXT NOT NULL,
                            raw_transcript TEXT NOT NULL DEFAULT '',
                            audio_file_path TEXT,
                            audio_duration_seconds REAL NOT NULL DEFAULT 0,
                            created_at_ms INTEGER NOT NULL,
                            updated_at_ms INTEGER NOT NULL
                        )
                        """.trimIndent(),
                    )
                    st.execute("CREATE INDEX IF NOT EXISTS idx_ambient_templates_updated ON ambient_templates(is_built_in DESC, updated_at_ms DESC)")
                    st.execute("CREATE INDEX IF NOT EXISTS idx_ambient_notes_updated ON ambient_notes(updated_at_ms DESC)")
                    st.execute(
                        """
                        CREATE TABLE IF NOT EXISTS patients (
                            id TEXT PRIMARY KEY,
                            full_name TEXT NOT NULL,
                            dob_or_age TEXT NOT NULL DEFAULT '',
                            sex_gender TEXT NOT NULL DEFAULT '',
                            mrn TEXT NOT NULL DEFAULT '',
                            blood_group TEXT NOT NULL DEFAULT '',
                            allergies TEXT NOT NULL DEFAULT '',
                            chronic_conditions TEXT NOT NULL DEFAULT '',
                            contact TEXT NOT NULL DEFAULT '',
                            notes TEXT NOT NULL DEFAULT '',
                            created_at_ms INTEGER NOT NULL,
                            updated_at_ms INTEGER NOT NULL
                        )
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        CREATE TABLE IF NOT EXISTS medical_records (
                            id TEXT PRIMARY KEY,
                            patient_id TEXT NOT NULL,
                            category TEXT NOT NULL,
                            status TEXT NOT NULL,
                            title TEXT NOT NULL,
                            record_date TEXT NOT NULL DEFAULT '',
                            facility_or_provider TEXT NOT NULL DEFAULT '',
                            summary TEXT NOT NULL DEFAULT '',
                            notes TEXT NOT NULL DEFAULT '',
                            structured_json TEXT NOT NULL,
                            source_files_json TEXT NOT NULL,
                            created_at_ms INTEGER NOT NULL,
                            updated_at_ms INTEGER NOT NULL,
                            FOREIGN KEY(patient_id) REFERENCES patients(id) ON DELETE CASCADE
                        )
                        """.trimIndent(),
                    )
                    st.execute("CREATE INDEX IF NOT EXISTS idx_patients_updated ON patients(updated_at_ms DESC)")
                    st.execute("CREATE INDEX IF NOT EXISTS idx_medical_records_patient ON medical_records(patient_id, updated_at_ms DESC)")
                }

                ensureConversationCompactionColumns(conn)
                ensurePubMedColumns(conn)
                ensurePatientLinkColumns(conn)
                seedBuiltInTemplatesIfNeeded(conn)
                migrateLegacySettingsIfNeeded(conn)
            }
            initialized = true
        }
    }

    private fun ensurePatientLinkColumns(conn: Connection) {
        val convColumns = mutableSetOf<String>()
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(conversations)").use { rs ->
                while (rs.next()) convColumns += rs.getString("name").lowercase()
            }
        }
        if ("patient_id" !in convColumns) {
            conn.createStatement().use { st ->
                st.execute("ALTER TABLE conversations ADD COLUMN patient_id TEXT")
            }
        }
        if ("patient_name_snapshot" !in convColumns) {
            conn.createStatement().use { st ->
                st.execute("ALTER TABLE conversations ADD COLUMN patient_name_snapshot TEXT")
            }
        }

        val ambientColumns = mutableSetOf<String>()
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(ambient_notes)").use { rs ->
                while (rs.next()) ambientColumns += rs.getString("name").lowercase()
            }
        }
        if ("patient_id" !in ambientColumns) {
            conn.createStatement().use { st ->
                st.execute("ALTER TABLE ambient_notes ADD COLUMN patient_id TEXT")
            }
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
                    "SELECT id, title, updated_at_ms, compaction_json, context_tokens, pubmed_enabled, patient_id, patient_name_snapshot FROM conversations ORDER BY updated_at_ms DESC",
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
                            val patientId = rs.getString("patient_id")
                            val patientNameSnapshot = rs.getString("patient_name_snapshot")
                            conversations.add(
                                Conversation(
                                    id = convId,
                                    title = rs.getString("title"),
                                    messages = messagesByConv[convId].orEmpty(),
                                    updatedAtMs = rs.getLong("updated_at_ms"),
                                    compaction = compaction,
                                    contextTokens = contextTokens,
                                    pubmedEnabled = pubmedEnabled,
                                    patientId = patientId,
                                    patientNameSnapshot = patientNameSnapshot,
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
                        INSERT INTO conversations(
                            id, title, updated_at_ms, compaction_json, context_tokens,
                            pubmed_enabled, patient_id, patient_name_snapshot
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT(id) DO UPDATE SET
                            title = excluded.title,
                            updated_at_ms = excluded.updated_at_ms,
                            compaction_json = excluded.compaction_json,
                            context_tokens = excluded.context_tokens,
                            pubmed_enabled = excluded.pubmed_enabled,
                            patient_id = excluded.patient_id,
                            patient_name_snapshot = excluded.patient_name_snapshot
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
                        if (!conversation.patientId.isNullOrBlank()) {
                            ps.setString(7, conversation.patientId)
                        } else {
                            ps.setNull(7, Types.VARCHAR)
                        }
                        if (!conversation.patientNameSnapshot.isNullOrBlank()) {
                            ps.setString(8, conversation.patientNameSnapshot)
                        } else {
                            ps.setNull(8, Types.VARCHAR)
                        }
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

    private fun seedBuiltInTemplatesIfNeeded(conn: Connection) {
        val exists = conn.prepareStatement("SELECT 1 FROM ambient_templates WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, BUILT_IN_SOAP_TEMPLATE_ID)
            ps.executeQuery().use { rs -> rs.next() }
        }
        if (exists) return
        val soap = builtInSoapTemplate(nowMs = System.currentTimeMillis())
        upsertTemplateInternal(conn, soap)
    }

    private fun upsertTemplateInternal(conn: Connection, template: NoteTemplate) {
        conn.prepareStatement(
            """
            INSERT INTO ambient_templates(id, name, description, sections_json, schema_json, is_built_in, updated_at_ms)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                name = excluded.name,
                description = excluded.description,
                sections_json = excluded.sections_json,
                schema_json = excluded.schema_json,
                is_built_in = excluded.is_built_in,
                updated_at_ms = excluded.updated_at_ms
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, template.id)
            ps.setString(2, template.name)
            ps.setString(3, template.description)
            ps.setString(4, json.encodeToString(ListSerializer(TemplateSection.serializer()), template.sections))
            ps.setString(5, template.schemaJson)
            ps.setInt(6, if (template.isBuiltIn) 1 else 0)
            ps.setLong(7, template.updatedAtMs)
            ps.executeUpdate()
        }
    }

    fun listAmbientTemplates(query: String, page: Int, pageSize: Int): PagedResult<NoteTemplate> = synchronized(lock) {
        runCatching {
            ensureInitialized()
            val trimmed = query.trim()
            val safePageSize = pageSize.coerceIn(1, 100)
            val safePage = page.coerceAtLeast(0)
            val hasQuery = trimmed.isNotEmpty()
            val likePattern = "%$trimmed%"

            openConnection().use { conn ->
                val countSql = if (hasQuery) {
                    "SELECT COUNT(*) FROM ambient_templates WHERE name LIKE ? OR description LIKE ?"
                } else {
                    "SELECT COUNT(*) FROM ambient_templates"
                }
                val totalCount = conn.prepareStatement(countSql).use { ps ->
                    if (hasQuery) {
                        ps.setString(1, likePattern)
                        ps.setString(2, likePattern)
                    }
                    ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
                }

                val listSql = if (hasQuery) {
                    """
                    SELECT id, name, description, sections_json, schema_json, is_built_in, updated_at_ms
                    FROM ambient_templates
                    WHERE name LIKE ? OR description LIKE ?
                    ORDER BY is_built_in DESC, updated_at_ms DESC
                    LIMIT ? OFFSET ?
                    """.trimIndent()
                } else {
                    """
                    SELECT id, name, description, sections_json, schema_json, is_built_in, updated_at_ms
                    FROM ambient_templates
                    ORDER BY is_built_in DESC, updated_at_ms DESC
                    LIMIT ? OFFSET ?
                    """.trimIndent()
                }
                val items = mutableListOf<NoteTemplate>()
                conn.prepareStatement(listSql).use { ps ->
                    var idx = 1
                    if (hasQuery) {
                        ps.setString(idx++, likePattern)
                        ps.setString(idx++, likePattern)
                    }
                    ps.setInt(idx++, safePageSize)
                    ps.setInt(idx, safePage * safePageSize)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            val sections = runCatching {
                                json.decodeFromString(
                                    ListSerializer(TemplateSection.serializer()),
                                    rs.getString("sections_json"),
                                )
                            }.getOrDefault(emptyList())
                            items += NoteTemplate(
                                id = rs.getString("id"),
                                name = rs.getString("name"),
                                description = rs.getString("description"),
                                sections = sections,
                                schemaJson = rs.getString("schema_json"),
                                isBuiltIn = rs.getInt("is_built_in") != 0,
                                updatedAtMs = rs.getLong("updated_at_ms"),
                            )
                        }
                    }
                }
                PagedResult(
                    items = items,
                    totalCount = totalCount,
                    page = safePage,
                    pageSize = safePageSize,
                )
            }
        }.getOrDefault(PagedResult(page = page.coerceAtLeast(0), pageSize = pageSize.coerceAtLeast(1)))
    }

    fun upsertAmbientTemplate(template: NoteTemplate) = synchronized(lock) {
        if (template.isBuiltIn && template.id == BUILT_IN_SOAP_TEMPLATE_ID) {
            return@synchronized
        }
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                upsertTemplateInternal(conn, template)
            }
        }
    }

    fun deleteAmbientTemplate(templateId: String) = synchronized(lock) {
        if (templateId == BUILT_IN_SOAP_TEMPLATE_ID) return@synchronized
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.prepareStatement("DELETE FROM ambient_templates WHERE id = ? AND is_built_in = 0").use { ps ->
                    ps.setString(1, templateId)
                    ps.executeUpdate()
                }
            }
        }
    }

    private fun readAmbientNoteRow(rs: java.sql.ResultSet): AmbientNote {
        val patientInfo = runCatching {
            json.decodeFromString(PatientInfo.serializer(), rs.getString("patient_info_json"))
        }.getOrDefault(PatientInfo())
        val sections = runCatching {
            json.decodeFromString(
                ListSerializer(NoteSectionValue.serializer()),
                rs.getString("sections_json"),
            )
        }.getOrDefault(emptyList())
        return AmbientNote(
            id = rs.getString("id"),
            title = rs.getString("title"),
            templateId = rs.getString("template_id"),
            templateName = rs.getString("template_name"),
            patientId = rs.getString("patient_id"),
            patientInfo = patientInfo,
            sections = sections,
            rawTranscript = rs.getString("raw_transcript"),
            audioFilePath = rs.getString("audio_file_path"),
            audioDurationSeconds = rs.getDouble("audio_duration_seconds"),
            createdAtMs = rs.getLong("created_at_ms"),
            updatedAtMs = rs.getLong("updated_at_ms"),
        )
    }

    fun listAmbientNotes(query: String, page: Int, pageSize: Int): PagedResult<AmbientNote> = synchronized(lock) {
        runCatching {
            ensureInitialized()
            val trimmed = query.trim()
            val safePageSize = pageSize.coerceIn(1, 100)
            val safePage = page.coerceAtLeast(0)
            val hasQuery = trimmed.isNotEmpty()
            val likePattern = "%$trimmed%"

            openConnection().use { conn ->
                val countSql = if (hasQuery) {
                    "SELECT COUNT(*) FROM ambient_notes WHERE title LIKE ? OR template_name LIKE ? OR patient_info_json LIKE ? OR raw_transcript LIKE ?"
                } else {
                    "SELECT COUNT(*) FROM ambient_notes"
                }
                val totalCount = conn.prepareStatement(countSql).use { ps ->
                    if (hasQuery) {
                        ps.setString(1, likePattern)
                        ps.setString(2, likePattern)
                        ps.setString(3, likePattern)
                        ps.setString(4, likePattern)
                    }
                    ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
                }

                val listSql = if (hasQuery) {
                    """
                    SELECT id, title, template_id, template_name, patient_id, patient_info_json, sections_json,
                           raw_transcript, audio_file_path, audio_duration_seconds, created_at_ms, updated_at_ms
                    FROM ambient_notes
                    WHERE title LIKE ? OR template_name LIKE ? OR patient_info_json LIKE ? OR raw_transcript LIKE ?
                    ORDER BY updated_at_ms DESC
                    LIMIT ? OFFSET ?
                    """.trimIndent()
                } else {
                    """
                    SELECT id, title, template_id, template_name, patient_id, patient_info_json, sections_json,
                           raw_transcript, audio_file_path, audio_duration_seconds, created_at_ms, updated_at_ms
                    FROM ambient_notes
                    ORDER BY updated_at_ms DESC
                    LIMIT ? OFFSET ?
                    """.trimIndent()
                }
                val items = mutableListOf<AmbientNote>()
                conn.prepareStatement(listSql).use { ps ->
                    var idx = 1
                    if (hasQuery) {
                        ps.setString(idx++, likePattern)
                        ps.setString(idx++, likePattern)
                        ps.setString(idx++, likePattern)
                        ps.setString(idx++, likePattern)
                    }
                    ps.setInt(idx++, safePageSize)
                    ps.setInt(idx, safePage * safePageSize)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            items += readAmbientNoteRow(rs)
                        }
                    }
                }
                PagedResult(
                    items = items,
                    totalCount = totalCount,
                    page = safePage,
                    pageSize = safePageSize,
                )
            }
        }.getOrDefault(PagedResult(page = page.coerceAtLeast(0), pageSize = pageSize.coerceAtLeast(1)))
    }

    fun getAmbientNote(noteId: String): AmbientNote? = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.prepareStatement(
                    """
                    SELECT id, title, template_id, template_name, patient_id, patient_info_json, sections_json,
                           raw_transcript, audio_file_path, audio_duration_seconds, created_at_ms, updated_at_ms
                    FROM ambient_notes
                    WHERE id = ?
                    LIMIT 1
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, noteId)
                    ps.executeQuery().use { rs -> if (rs.next()) readAmbientNoteRow(rs) else null }
                }
            }
        }.getOrNull()
    }

    fun upsertAmbientNote(note: AmbientNote) = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.prepareStatement(
                    """
                    INSERT INTO ambient_notes(
                        id, title, template_id, template_name, patient_id, patient_info_json, sections_json,
                        raw_transcript, audio_file_path, audio_duration_seconds, created_at_ms, updated_at_ms
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(id) DO UPDATE SET
                        title = excluded.title,
                        template_id = excluded.template_id,
                        template_name = excluded.template_name,
                        patient_id = excluded.patient_id,
                        patient_info_json = excluded.patient_info_json,
                        sections_json = excluded.sections_json,
                        raw_transcript = excluded.raw_transcript,
                        audio_file_path = excluded.audio_file_path,
                        audio_duration_seconds = excluded.audio_duration_seconds,
                        updated_at_ms = excluded.updated_at_ms
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, note.id)
                    ps.setString(2, note.title)
                    ps.setString(3, note.templateId)
                    ps.setString(4, note.templateName)
                    if (!note.patientId.isNullOrBlank()) {
                        ps.setString(5, note.patientId)
                    } else {
                        ps.setNull(5, Types.VARCHAR)
                    }
                    ps.setString(6, json.encodeToString(PatientInfo.serializer(), note.patientInfo))
                    ps.setString(7, json.encodeToString(ListSerializer(NoteSectionValue.serializer()), note.sections))
                    ps.setString(8, note.rawTranscript)
                    if (!note.audioFilePath.isNullOrBlank()) {
                        ps.setString(9, note.audioFilePath)
                    } else {
                        ps.setNull(9, Types.VARCHAR)
                    }
                    ps.setDouble(10, note.audioDurationSeconds)
                    ps.setLong(11, note.createdAtMs)
                    ps.setLong(12, note.updatedAtMs)
                    ps.executeUpdate()
                }
            }
        }
    }

    fun deleteAmbientNote(noteId: String) = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.prepareStatement("DELETE FROM ambient_notes WHERE id = ?").use { ps ->
                    ps.setString(1, noteId)
                    ps.executeUpdate()
                }
            }
        }
    }

    // ---- Patient Records ----

    private fun readPatientRow(rs: java.sql.ResultSet): Patient = Patient(
        id = rs.getString("id"),
        fullName = rs.getString("full_name"),
        dobOrAge = rs.getString("dob_or_age"),
        sexGender = rs.getString("sex_gender"),
        mrn = rs.getString("mrn"),
        bloodGroup = rs.getString("blood_group"),
        allergies = rs.getString("allergies"),
        chronicConditions = rs.getString("chronic_conditions"),
        contact = rs.getString("contact"),
        notes = rs.getString("notes"),
        createdAtMs = rs.getLong("created_at_ms"),
        updatedAtMs = rs.getLong("updated_at_ms"),
    )

    fun listPatients(query: String, page: Int, pageSize: Int): PagedResult<Patient> = synchronized(lock) {
        runCatching {
            ensureInitialized()
            val trimmed = query.trim()
            val safePageSize = pageSize.coerceIn(1, 100)
            val safePage = page.coerceAtLeast(0)
            val hasQuery = trimmed.isNotEmpty()
            val likePattern = "%$trimmed%"

            openConnection().use { conn ->
                val countSql = if (hasQuery) {
                    "SELECT COUNT(*) FROM patients WHERE full_name LIKE ? OR mrn LIKE ? OR contact LIKE ?"
                } else {
                    "SELECT COUNT(*) FROM patients"
                }
                val totalCount = conn.prepareStatement(countSql).use { ps ->
                    if (hasQuery) {
                        ps.setString(1, likePattern)
                        ps.setString(2, likePattern)
                        ps.setString(3, likePattern)
                    }
                    ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
                }

                val listSql = if (hasQuery) {
                    """
                    SELECT id, full_name, dob_or_age, sex_gender, mrn, blood_group,
                           allergies, chronic_conditions, contact, notes, created_at_ms, updated_at_ms
                    FROM patients
                    WHERE full_name LIKE ? OR mrn LIKE ? OR contact LIKE ?
                    ORDER BY updated_at_ms DESC
                    LIMIT ? OFFSET ?
                    """.trimIndent()
                } else {
                    """
                    SELECT id, full_name, dob_or_age, sex_gender, mrn, blood_group,
                           allergies, chronic_conditions, contact, notes, created_at_ms, updated_at_ms
                    FROM patients
                    ORDER BY updated_at_ms DESC
                    LIMIT ? OFFSET ?
                    """.trimIndent()
                }
                val items = mutableListOf<Patient>()
                conn.prepareStatement(listSql).use { ps ->
                    var idx = 1
                    if (hasQuery) {
                        ps.setString(idx++, likePattern)
                        ps.setString(idx++, likePattern)
                        ps.setString(idx++, likePattern)
                    }
                    ps.setInt(idx++, safePageSize)
                    ps.setInt(idx, safePage * safePageSize)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) items += readPatientRow(rs)
                    }
                }
                PagedResult(items = items, totalCount = totalCount, page = safePage, pageSize = safePageSize)
            }
        }.getOrDefault(PagedResult(page = page.coerceAtLeast(0), pageSize = pageSize.coerceAtLeast(1)))
    }

    fun searchPatientsQuick(query: String, limit: Int): List<Patient> = synchronized(lock) {
        listPatients(query = query, page = 0, pageSize = limit.coerceIn(1, 50)).items
    }

    fun getPatient(patientId: String): Patient? = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.prepareStatement(
                    """
                    SELECT id, full_name, dob_or_age, sex_gender, mrn, blood_group,
                           allergies, chronic_conditions, contact, notes, created_at_ms, updated_at_ms
                    FROM patients WHERE id = ? LIMIT 1
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, patientId)
                    ps.executeQuery().use { rs -> if (rs.next()) readPatientRow(rs) else null }
                }
            }
        }.getOrNull()
    }

    fun upsertPatient(patient: Patient) = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.prepareStatement(
                    """
                    INSERT INTO patients(
                        id, full_name, dob_or_age, sex_gender, mrn, blood_group,
                        allergies, chronic_conditions, contact, notes, created_at_ms, updated_at_ms
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(id) DO UPDATE SET
                        full_name = excluded.full_name,
                        dob_or_age = excluded.dob_or_age,
                        sex_gender = excluded.sex_gender,
                        mrn = excluded.mrn,
                        blood_group = excluded.blood_group,
                        allergies = excluded.allergies,
                        chronic_conditions = excluded.chronic_conditions,
                        contact = excluded.contact,
                        notes = excluded.notes,
                        updated_at_ms = excluded.updated_at_ms
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, patient.id)
                    ps.setString(2, patient.fullName)
                    ps.setString(3, patient.dobOrAge)
                    ps.setString(4, patient.sexGender)
                    ps.setString(5, patient.mrn)
                    ps.setString(6, patient.bloodGroup)
                    ps.setString(7, patient.allergies)
                    ps.setString(8, patient.chronicConditions)
                    ps.setString(9, patient.contact)
                    ps.setString(10, patient.notes)
                    ps.setLong(11, patient.createdAtMs)
                    ps.setLong(12, patient.updatedAtMs)
                    ps.executeUpdate()
                }
            }
        }
    }

    fun deletePatient(patientId: String) = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.autoCommit = false
                try {
                    // Unlink Ambient Notes & Conversations (preserving them)
                    conn.prepareStatement("UPDATE ambient_notes SET patient_id = NULL WHERE patient_id = ?").use { ps ->
                        ps.setString(1, patientId)
                        ps.executeUpdate()
                    }
                    conn.prepareStatement("UPDATE conversations SET patient_id = NULL WHERE patient_id = ?").use { ps ->
                        ps.setString(1, patientId)
                        ps.executeUpdate()
                    }
                    // Delete patient (cascades to medical_records)
                    conn.prepareStatement("DELETE FROM patients WHERE id = ?").use { ps ->
                        ps.setString(1, patientId)
                        ps.executeUpdate()
                    }
                    conn.commit()
                } catch (e: Exception) {
                    conn.rollback()
                    throw e
                }
            }
        }
    }

    private fun readMedicalRecordRow(rs: java.sql.ResultSet): MedicalRecord {
        val category = runCatching {
            RecordCategory.valueOf(rs.getString("category"))
        }.getOrDefault(RecordCategory.OTHER)
        val status = runCatching {
            RecordStatus.valueOf(rs.getString("status"))
        }.getOrDefault(RecordStatus.PENDING_REVIEW)
        val structured = runCatching {
            json.decodeFromString(StructuredRecordData.serializer(), rs.getString("structured_json"))
        }.getOrDefault(StructuredRecordData())
        val sourceFiles = runCatching {
            json.decodeFromString(
                ListSerializer(RecordSourceFile.serializer()),
                rs.getString("source_files_json"),
            )
        }.getOrDefault(emptyList())
        return MedicalRecord(
            id = rs.getString("id"),
            patientId = rs.getString("patient_id"),
            category = category,
            status = status,
            title = rs.getString("title"),
            recordDate = rs.getString("record_date"),
            facilityOrProvider = rs.getString("facility_or_provider"),
            summary = rs.getString("summary"),
            notes = rs.getString("notes"),
            structuredData = structured,
            sourceFiles = sourceFiles,
            createdAtMs = rs.getLong("created_at_ms"),
            updatedAtMs = rs.getLong("updated_at_ms"),
        )
    }

    fun listMedicalRecords(
        patientId: String,
        categoryFilter: RecordCategory? = null,
        includePending: Boolean = true,
    ): List<MedicalRecord> = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                val conditions = mutableListOf("patient_id = ?")
                if (categoryFilter != null) conditions += "category = ?"
                if (!includePending) conditions += "status = '${RecordStatus.APPROVED.name}'"
                val sql = """
                    SELECT id, patient_id, category, status, title, record_date, facility_or_provider,
                           summary, notes, structured_json, source_files_json, created_at_ms, updated_at_ms
                    FROM medical_records
                    WHERE ${conditions.joinToString(" AND ")}
                    ORDER BY CASE WHEN record_date = '' THEN '0000-00-00' ELSE record_date END DESC, updated_at_ms DESC
                """.trimIndent()
                val items = mutableListOf<MedicalRecord>()
                conn.prepareStatement(sql).use { ps ->
                    var idx = 1
                    ps.setString(idx++, patientId)
                    if (categoryFilter != null) ps.setString(idx, categoryFilter.name)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) items += readMedicalRecordRow(rs)
                    }
                }
                items
            }
        }.getOrDefault(emptyList())
    }

    fun getMedicalRecord(recordId: String): MedicalRecord? = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.prepareStatement(
                    """
                    SELECT id, patient_id, category, status, title, record_date, facility_or_provider,
                           summary, notes, structured_json, source_files_json, created_at_ms, updated_at_ms
                    FROM medical_records WHERE id = ? LIMIT 1
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, recordId)
                    ps.executeQuery().use { rs -> if (rs.next()) readMedicalRecordRow(rs) else null }
                }
            }
        }.getOrNull()
    }

    fun upsertMedicalRecord(record: MedicalRecord) = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.prepareStatement(
                    """
                    INSERT INTO medical_records(
                        id, patient_id, category, status, title, record_date, facility_or_provider,
                        summary, notes, structured_json, source_files_json, created_at_ms, updated_at_ms
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(id) DO UPDATE SET
                        category = excluded.category,
                        status = excluded.status,
                        title = excluded.title,
                        record_date = excluded.record_date,
                        facility_or_provider = excluded.facility_or_provider,
                        summary = excluded.summary,
                        notes = excluded.notes,
                        structured_json = excluded.structured_json,
                        source_files_json = excluded.source_files_json,
                        updated_at_ms = excluded.updated_at_ms
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, record.id)
                    ps.setString(2, record.patientId)
                    ps.setString(3, record.category.name)
                    ps.setString(4, record.status.name)
                    ps.setString(5, record.title)
                    ps.setString(6, record.recordDate)
                    ps.setString(7, record.facilityOrProvider)
                    ps.setString(8, record.summary)
                    ps.setString(9, record.notes)
                    ps.setString(10, json.encodeToString(StructuredRecordData.serializer(), record.structuredData))
                    ps.setString(11, json.encodeToString(ListSerializer(RecordSourceFile.serializer()), record.sourceFiles))
                    ps.setLong(12, record.createdAtMs)
                    ps.setLong(13, record.updatedAtMs)
                    ps.executeUpdate()
                }
            }
        }
    }

    fun deleteMedicalRecord(recordId: String) = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.prepareStatement("DELETE FROM medical_records WHERE id = ?").use { ps ->
                    ps.setString(1, recordId)
                    ps.executeUpdate()
                }
            }
        }
    }

    fun listAmbientNotesForPatient(patientId: String): List<AmbientNote> = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                val items = mutableListOf<AmbientNote>()
                conn.prepareStatement(
                    """
                    SELECT id, title, template_id, template_name, patient_id, patient_info_json, sections_json,
                           raw_transcript, audio_file_path, audio_duration_seconds, created_at_ms, updated_at_ms
                    FROM ambient_notes
                    WHERE patient_id = ?
                    ORDER BY updated_at_ms DESC
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, patientId)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) items += readAmbientNoteRow(rs)
                    }
                }
                items
            }
        }.getOrDefault(emptyList())
    }

    fun linkAmbientNoteToPatient(noteId: String, patientId: String?) = synchronized(lock) {
        runCatching {
            ensureInitialized()
            openConnection().use { conn ->
                conn.prepareStatement("UPDATE ambient_notes SET patient_id = ? WHERE id = ?").use { ps ->
                    if (!patientId.isNullOrBlank()) {
                        ps.setString(1, patientId)
                    } else {
                        ps.setNull(1, Types.VARCHAR)
                    }
                    ps.setString(2, noteId)
                    ps.executeUpdate()
                }
            }
        }
    }
}
