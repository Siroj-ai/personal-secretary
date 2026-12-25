package com.personalsecretary.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.personalsecretary.app.ai.ReadOnlySqlGuard
import com.personalsecretary.app.ai.SqlValidationResult
import com.personalsecretary.app.mail.preserveEmailReadState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SecretaryDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE transactions (
                id TEXT PRIMARY KEY,
                account_type TEXT NOT NULL,
                date_iso TEXT NOT NULL,
                raw_date TEXT NOT NULL,
                description TEXT NOT NULL,
                normalized_description TEXT NOT NULL,
                debit REAL NOT NULL,
                credit REAL NOT NULL,
                balance REAL NOT NULL,
                category TEXT NOT NULL,
                auto_categorized INTEGER NOT NULL,
                is_balance_anomaly INTEGER NOT NULL,
                balance_diff REAL NOT NULL,
                sort_order INTEGER NOT NULL,
                splits_json TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_tx_account_date ON transactions(account_type, date_iso)")
        createTransactionSplitsTable(db)

        db.execSQL(
            """
            CREATE TABLE daily_steps (
                date_iso TEXT PRIMARY KEY,
                steps INTEGER NOT NULL,
                source TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE chat_messages (
                id TEXT PRIMARY KEY,
                role TEXT NOT NULL,
                content TEXT NOT NULL,
                timestamp_millis INTEGER NOT NULL,
                engine_tag TEXT NOT NULL,
                tokens_per_sec REAL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_chat_ts ON chat_messages(timestamp_millis ASC)")

        db.execSQL(
            """
            CREATE TABLE app_kv (
                k TEXT PRIMARY KEY,
                v TEXT NOT NULL
            )
            """.trimIndent()
        )

        createTasksTable(db)
        createEmailAlertsTable(db)
        createWorkProjectsTable(db)
        createWorkDocumentsTable(db)
        createWhatsAppMessagesTable(db)
        createAppUsageDailyTable(db)
        createDigitalActivityItemsTable(db)
        createMusicListeningHistoryTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createTasksTable(db)
        }
        if (oldVersion < 3) {
            createEmailAlertsTable(db)
        }
        if (oldVersion < 4) {
            runCatching {
                db.execSQL("ALTER TABLE transactions ADD COLUMN splits_json TEXT NOT NULL DEFAULT ''")
            }
            createTransactionSplitsTable(db)
        }
        legacyMentalCheckinCleanupStatements(oldVersion).forEach(db::execSQL)
        if (oldVersion < 6) {
            createWorkProjectsTable(db)
            createWorkDocumentsTable(db)
        }
        if (oldVersion < 7) {
            createWhatsAppMessagesTable(db)
        }
        if (oldVersion < 8) {
            createAppUsageDailyTable(db)
            createDigitalActivityItemsTable(db)
        }
        if (oldVersion < 9) {
            createMusicListeningHistoryTable(db)
        }
    }

    private fun createMusicListeningHistoryTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS music_listening_history (
                id TEXT PRIMARY KEY,
                source_package TEXT NOT NULL,
                media_id TEXT NOT NULL,
                title TEXT NOT NULL,
                artist TEXT NOT NULL,
                album TEXT NOT NULL,
                genre TEXT NOT NULL,
                release_year INTEGER NOT NULL,
                duration_ms INTEGER NOT NULL,
                listened_ms INTEGER NOT NULL,
                played_at_millis INTEGER NOT NULL,
                is_favorite INTEGER NOT NULL,
                outcome TEXT NOT NULL,
                time_bucket TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_music_played_at ON music_listening_history(played_at_millis DESC)")
    }

    private fun createAppUsageDailyTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS app_usage_daily (
                id TEXT PRIMARY KEY,
                date_iso TEXT NOT NULL,
                package_name TEXT NOT NULL,
                app_label TEXT NOT NULL,
                category TEXT NOT NULL,
                foreground_minutes INTEGER NOT NULL,
                launch_count INTEGER NOT NULL,
                late_night_minutes INTEGER NOT NULL,
                updated_at_millis INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_app_usage_date ON app_usage_daily(date_iso DESC, foreground_minutes DESC)")
    }

    private fun createDigitalActivityItemsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS digital_activity_items (
                id TEXT PRIMARY KEY,
                source TEXT NOT NULL,
                title TEXT NOT NULL,
                url TEXT NOT NULL,
                domain_or_channel TEXT NOT NULL,
                topic_tag TEXT NOT NULL,
                timestamp_millis INTEGER NOT NULL,
                notes TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_digital_activity_ts ON digital_activity_items(timestamp_millis DESC)")
    }

    private fun createWhatsAppMessagesTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS whatsapp_messages (
                id TEXT PRIMARY KEY,
                chat_title TEXT NOT NULL,
                sender TEXT NOT NULL,
                message_text TEXT NOT NULL,
                timestamp_millis INTEGER NOT NULL,
                is_group INTEGER NOT NULL,
                source TEXT NOT NULL,
                is_read INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_wa_ts ON whatsapp_messages(timestamp_millis DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_wa_chat ON whatsapp_messages(chat_title, timestamp_millis DESC)")
    }

    private fun createWorkProjectsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS work_projects (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                client_or_org TEXT NOT NULL,
                category TEXT NOT NULL,
                status TEXT NOT NULL,
                completion_pct INTEGER NOT NULL,
                pending_items TEXT NOT NULL,
                estimated_revenue REAL NOT NULL,
                direct_cost REAL NOT NULL,
                net_profit REAL NOT NULL,
                margin_pct REAL NOT NULL,
                start_date_iso TEXT NOT NULL,
                due_date_iso TEXT NOT NULL,
                linked_url TEXT NOT NULL,
                notes TEXT NOT NULL,
                updated_at_millis INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_work_projects_status ON work_projects(status, due_date_iso)")
    }

    private fun createWorkDocumentsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS work_documents (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                url TEXT NOT NULL,
                folder_name TEXT NOT NULL,
                last_modified_iso TEXT NOT NULL,
                snippet TEXT NOT NULL,
                linked_project_name TEXT NOT NULL,
                synced_at_millis INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_work_docs_modified ON work_documents(last_modified_iso DESC)")
    }

    private fun createTransactionSplitsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS transaction_splits (
                tx_fingerprint TEXT PRIMARY KEY,
                splits_json TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    private fun createEmailAlertsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS email_alerts (
                id TEXT PRIMARY KEY,
                package_name TEXT NOT NULL,
                app_label TEXT NOT NULL,
                sender TEXT NOT NULL,
                subject TEXT NOT NULL,
                snippet TEXT NOT NULL,
                received_at_millis INTEGER NOT NULL,
                tag TEXT NOT NULL,
                is_urgent INTEGER NOT NULL,
                is_read INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_email_received ON email_alerts(received_at_millis DESC)")
    }

    private fun createTasksTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS secretary_tasks (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                notes TEXT NOT NULL,
                due_at_millis INTEGER,
                priority TEXT NOT NULL,
                category TEXT NOT NULL,
                recurrence TEXT NOT NULL,
                is_completed INTEGER NOT NULL,
                reminder_enabled INTEGER NOT NULL,
                created_at_millis INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_tasks_due ON secretary_tasks(is_completed, due_at_millis)")
    }

    suspend fun saveProfile(profile: SecretaryProfile) = withContext(Dispatchers.IO) {
        putKv(KEY_PROFILE, json.encodeToString(profile))
    }

    suspend fun loadProfile(): SecretaryProfile = withContext(Dispatchers.IO) {
        val raw = getKv(KEY_PROFILE) ?: return@withContext SecretaryProfile()
        runCatching { json.decodeFromString<SecretaryProfile>(raw) }.getOrDefault(SecretaryProfile())
    }

    suspend fun saveVideoSlotPath(slot: SecretaryVideoSlot, path: String?) = withContext(Dispatchers.IO) {
        val current = loadVideoSlots().toMutableMap()
        if (path.isNullOrBlank()) current.remove(slot.slotKey) else current[slot.slotKey] = path
        putKv(KEY_VIDEO_SLOTS, json.encodeToString(current))
    }

    suspend fun saveVideoSlotsMap(updates: Map<String, String>) = withContext(Dispatchers.IO) {
        if (updates.isEmpty()) return@withContext
        val current = loadVideoSlots().toMutableMap()
        updates.forEach { (k, v) ->
            if (v.isBlank()) current.remove(k) else current[k] = v
        }
        putKv(KEY_VIDEO_SLOTS, json.encodeToString(current))
    }

    suspend fun loadVideoSlots(): Map<String, String> = withContext(Dispatchers.IO) {
        val raw = getKv(KEY_VIDEO_SLOTS) ?: return@withContext emptyMap()
        runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    suspend fun saveLatestBriefing(text: String) = withContext(Dispatchers.IO) {
        putKv(KEY_LATEST_BRIEFING, text)
    }

    suspend fun loadLatestBriefing(): String = withContext(Dispatchers.IO) {
        getKv(KEY_LATEST_BRIEFING) ?: ""
    }

    suspend fun saveFinancialBundle(
        transactions: List<TransactionRecord>,
        ssf: SsfSummary,
        earnings: List<EarningEntry>,
        abbreviations: List<AbbreviationRule>,
        hygiene: FinancialHygieneReport,
        hasSplitItemsTab: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            // Preserve local bulk split breakdowns across full Google Sheets sync refreshes
            val savedSplitsByFp = HashMap<String, List<TransactionSplitItem>>()
            db.rawQuery("SELECT tx_fingerprint, splits_json FROM transaction_splits", null).use { c ->
                while (c.moveToNext()) {
                    val fp = c.getString(0)
                    val raw = c.getString(1)
                    val parsed = decodeSplitsJson(raw)
                    if (parsed.isNotEmpty()) savedSplitsByFp[fp] = parsed
                }
            }

            db.delete("transactions", null, null)
            transactions.forEachIndexed { index, tx ->
                val fp = tx.fingerprintKey()
                val effectiveSplits = when {
                    tx.splits.isNotEmpty() -> tx.splits
                    // When Google Sheets 'Split Items' tab is present, it is the single source of truth for Debit Card splits
                    hasSplitItemsTab && tx.accountType == AccountType.DEBIT -> emptyList()
                    else -> savedSplitsByFp[fp].orEmpty()
                }
                val splitsJsonStr = encodeSplitsJson(effectiveSplits)
                if (effectiveSplits.isNotEmpty()) {
                    val scv = ContentValues().apply {
                        put("tx_fingerprint", fp)
                        put("splits_json", splitsJsonStr)
                        put("updated_at", System.currentTimeMillis())
                    }
                    db.insertWithOnConflict("transaction_splits", null, scv, SQLiteDatabase.CONFLICT_REPLACE)
                } else if (hasSplitItemsTab && tx.accountType == AccountType.DEBIT) {
                    db.delete("transaction_splits", "tx_fingerprint = ?", arrayOf(fp))
                }
                val cv = ContentValues().apply {
                    put("id", tx.id)
                    put("account_type", tx.accountType.name)
                    put("date_iso", tx.dateIso)
                    put("raw_date", tx.rawDate)
                    put("description", tx.description)
                    put("normalized_description", tx.normalizedDescription)
                    put("debit", tx.debit)
                    put("credit", tx.credit)
                    put("balance", tx.balance)
                    put("category", tx.category)
                    put("auto_categorized", if (tx.autoCategorized) 1 else 0)
                    put("is_balance_anomaly", if (tx.isBalanceAnomaly) 1 else 0)
                    put("balance_diff", tx.balanceDiff)
                    put("sort_order", index)
                    put("splits_json", splitsJsonStr)
                }
                db.insertWithOnConflict("transactions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            putKvTx(db, KEY_SSF, json.encodeToString(ssf))
            putKvTx(db, KEY_EARNINGS, json.encodeToString(earnings))
            putKvTx(db, KEY_ABBREV, json.encodeToString(abbreviations))
            putKvTx(db, KEY_HYGIENE, json.encodeToString(hygiene))
            putKvTx(db, KEY_LAST_DAYBOOK_SYNC_MS, System.currentTimeMillis().toString())
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun loadLastDayBookSyncMillis(): Long = withContext(Dispatchers.IO) {
        getKv(KEY_LAST_DAYBOOK_SYNC_MS)?.toLongOrNull() ?: 0L
    }

    suspend fun appendSingleTransaction(tx: TransactionRecord) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val nextSort = db.rawQuery("SELECT COALESCE(MAX(sort_order), 0) + 1 FROM transactions", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        val cv = ContentValues().apply {
            put("id", tx.id)
            put("account_type", tx.accountType.name)
            put("date_iso", tx.dateIso)
            put("raw_date", tx.rawDate)
            put("description", tx.description)
            put("normalized_description", tx.normalizedDescription)
            put("debit", tx.debit)
            put("credit", tx.credit)
            put("balance", tx.balance)
            put("category", tx.category)
            put("auto_categorized", if (tx.autoCategorized) 1 else 0)
            put("is_balance_anomaly", if (tx.isBalanceAnomaly) 1 else 0)
            put("balance_diff", tx.balanceDiff)
            put("sort_order", nextSort)
            put("splits_json", encodeSplitsJson(tx.splits))
        }
        db.insertWithOnConflict("transactions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        if (tx.splits.isNotEmpty()) {
            val scv = ContentValues().apply {
                put("tx_fingerprint", tx.fingerprintKey())
                put("splits_json", encodeSplitsJson(tx.splits))
                put("updated_at", System.currentTimeMillis())
            }
            db.insertWithOnConflict("transaction_splits", null, scv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    suspend fun updateTransactionBalance(id: String, balance: Double) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply { put("balance", balance) }
        writableDatabase.update("transactions", values, "id = ?", arrayOf(id))
    }

    suspend fun updateTransactionDetails(
        txId: String,
        newDescription: String,
        newCategory: String,
        splits: List<TransactionSplitItem> = emptyList(),
        txFingerprint: String? = null
    ) = withContext(Dispatchers.IO) {
        val cleanDesc = DayBookParserAndHygiene.stripSplitTag(newDescription)
        val validSplits = splits.filter { it.amount > 0.0 }
        val splitsJsonStr = encodeSplitsJson(validSplits)
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("description", cleanDesc)
            put("normalized_description", cleanDesc)
            put("category", newCategory.trim().ifBlank { "Uncategorized" })
            put("auto_categorized", 0)
            put("splits_json", splitsJsonStr)
        }
        db.update("transactions", cv, "id = ?", arrayOf(txId))
        if (!txFingerprint.isNullOrBlank()) {
            if (validSplits.isNotEmpty()) {
                val scv = ContentValues().apply {
                    put("tx_fingerprint", txFingerprint)
                    put("splits_json", splitsJsonStr)
                    put("updated_at", System.currentTimeMillis())
                }
                db.insertWithOnConflict("transaction_splits", null, scv, SQLiteDatabase.CONFLICT_REPLACE)
            } else {
                db.delete("transaction_splits", "tx_fingerprint = ?", arrayOf(txFingerprint))
            }
        }
    }

    /**
     * Atomically replaces one bulk transaction row with its itemized breakdown rows in exact
     * chronological [sort_order], removing any legacy split-item cache for the original row.
     */
    suspend fun replaceTransactionWithExpandedRows(
        oldTxId: String,
        oldFingerprint: String?,
        expandedRows: List<TransactionRecord>
    ) = withContext(Dispatchers.IO) {
        if (expandedRows.isEmpty()) return@withContext
        val db = writableDatabase
        db.beginTransaction()
        try {
            val baseSort = db.rawQuery(
                "SELECT sort_order FROM transactions WHERE id = ? LIMIT 1",
                arrayOf(oldTxId)
            ).use { c ->
                if (c.moveToFirst()) c.getInt(0) else null
            } ?: db.rawQuery("SELECT COALESCE(MAX(sort_order), 0) + 1 FROM transactions", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }

            val shift = expandedRows.size - 1
            if (shift > 0) {
                db.execSQL(
                    "UPDATE transactions SET sort_order = sort_order + ? WHERE sort_order > ?",
                    arrayOf<Any>(shift, baseSort)
                )
            }
            db.delete("transactions", "id = ?", arrayOf(oldTxId))
            if (!oldFingerprint.isNullOrBlank()) {
                db.delete("transaction_splits", "tx_fingerprint = ?", arrayOf(oldFingerprint))
            }

            expandedRows.forEachIndexed { idx, tx ->
                val cv = ContentValues().apply {
                    put("id", tx.id)
                    put("account_type", tx.accountType.name)
                    put("date_iso", tx.dateIso)
                    put("raw_date", tx.rawDate)
                    put("description", tx.description)
                    put("normalized_description", tx.normalizedDescription)
                    put("debit", tx.debit)
                    put("credit", tx.credit)
                    put("balance", tx.balance)
                    put("category", tx.category)
                    put("auto_categorized", if (tx.autoCategorized) 1 else 0)
                    put("is_balance_anomaly", if (tx.isBalanceAnomaly) 1 else 0)
                    put("balance_diff", tx.balanceDiff)
                    put("sort_order", baseSort + idx)
                    put("splits_json", "[]")
                }
                db.insertWithOnConflict("transactions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Re-applies upgraded categorization and deduplication rules to existing rows on app upgrades
     * without overwriting user-edited descriptions or custom non-generic categories.
     */
    suspend fun reclassifyUncategorizedTransactions(): Int = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val updates = mutableListOf<Pair<String, String>>()
        val toDelete = mutableListOf<String>()
        val bestByDebitKey = HashMap<String, Triple<String, Int, String>>()

        db.rawQuery(
            "SELECT id, account_type, date_iso, description, normalized_description, debit, credit, balance, category, auto_categorized FROM transactions ORDER BY sort_order ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val acct = c.getString(1)
                val dateIso = c.getString(2)
                val desc = c.getString(3)
                val norm = c.getString(4).ifBlank { desc }
                val debit = c.getDouble(5)
                val credit = c.getDouble(6)
                val balance = c.getDouble(7)
                val cat = c.getString(8)
                val autoCategorized = c.getInt(9) != 0

                val debitDedupKey = if (acct == AccountType.DEBIT.name) {
                    DayBookParserAndHygiene.coldStartDebitDedupKey(id, dateIso, debit, credit, balance)
                } else null
                if (debitDedupKey != null) {
                    val key = debitDedupKey
                    val score = DayBookParserAndHygiene.rowRichnessScore(norm, cat)
                    val prev = bestByDebitKey[key]
                    if (prev != null) {
                        if (score > prev.second) {
                            toDelete += prev.first
                            bestByDebitKey[key] = Triple(id, score, cat)
                        } else {
                            toDelete += id
                            continue
                        }
                    } else {
                        bestByDebitKey[key] = Triple(id, score, cat)
                    }
                }

                val inferred = DayBookParserAndHygiene.inferCategory(norm, debit, credit)
                DayBookParserAndHygiene.reclassifiedCategoryOrNull(cat, inferred, autoCategorized)
                    ?.let { updates += id to it }
            }
        }
        if (updates.isEmpty() && toDelete.isEmpty()) return@withContext 0
        db.beginTransaction()
        try {
            toDelete.forEach { id ->
                db.delete("transactions", "id = ?", arrayOf(id))
            }
            updates.forEach { (id, category) ->
                if (id !in toDelete) {
                    val cv = ContentValues().apply {
                        put("category", category)
                        put("auto_categorized", 1)
                    }
                    db.update("transactions", cv, "id = ?", arrayOf(id))
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        updates.size + toDelete.size
    }

    suspend fun loadTransactions(): List<TransactionRecord> = withContext(Dispatchers.IO) {
        val out = mutableListOf<TransactionRecord>()
        readableDatabase.rawQuery(
            "SELECT id, account_type, date_iso, raw_date, description, normalized_description, debit, credit, balance, category, auto_categorized, is_balance_anomaly, balance_diff, splits_json FROM transactions ORDER BY sort_order ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out += TransactionRecord(
                    id = c.getString(0),
                    accountType = runCatching { AccountType.valueOf(c.getString(1)) }.getOrDefault(AccountType.DEBIT),
                    dateIso = c.getString(2),
                    rawDate = c.getString(3),
                    description = c.getString(4),
                    normalizedDescription = c.getString(5),
                    debit = c.getDouble(6),
                    credit = c.getDouble(7),
                    balance = c.getDouble(8),
                    category = c.getString(9),
                    autoCategorized = c.getInt(10) == 1,
                    isBalanceAnomaly = c.getInt(11) == 1,
                    balanceDiff = c.getDouble(12),
                    splits = decodeSplitsJson(c.getString(13))
                )
            }
        }
        out
    }

    private fun encodeSplitsJson(splits: List<TransactionSplitItem>): String {
        val valid = splits.filter { it.amount > 0.0 }
        return if (valid.isEmpty()) "" else json.encodeToString(valid)
    }

    private fun decodeSplitsJson(raw: String?): List<TransactionSplitItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<TransactionSplitItem>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun loadSsfSummary(): SsfSummary = withContext(Dispatchers.IO) {
        val raw = getKv(KEY_SSF) ?: return@withContext SsfSummary()
        runCatching { json.decodeFromString<SsfSummary>(raw) }.getOrDefault(SsfSummary())
    }

    suspend fun loadEarnings(): List<EarningEntry> = withContext(Dispatchers.IO) {
        val raw = getKv(KEY_EARNINGS) ?: return@withContext emptyList()
        runCatching { json.decodeFromString<List<EarningEntry>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun loadAbbreviations(): List<AbbreviationRule> = withContext(Dispatchers.IO) {
        val raw = getKv(KEY_ABBREV) ?: return@withContext emptyList()
        runCatching { json.decodeFromString<List<AbbreviationRule>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun loadHygieneReport(): FinancialHygieneReport = withContext(Dispatchers.IO) {
        val raw = getKv(KEY_HYGIENE) ?: return@withContext FinancialHygieneReport()
        runCatching { json.decodeFromString<FinancialHygieneReport>(raw) }.getOrDefault(FinancialHygieneReport())
    }

    suspend fun upsertStepRecords(records: List<DailyStepRecord>) = withContext(Dispatchers.IO) {
        if (records.isEmpty()) return@withContext
        val db = writableDatabase
        db.beginTransaction()
        try {
            records.forEach { rec ->
                val cv = ContentValues().apply {
                    put("date_iso", rec.dateIso)
                    put("steps", rec.steps)
                    put("source", rec.source.name)
                    put("updated_at", rec.updatedAtMillis)
                }
                db.insertWithOnConflict("daily_steps", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun loadStepRecords(limitDays: Int = 60): List<DailyStepRecord> = withContext(Dispatchers.IO) {
        val out = mutableListOf<DailyStepRecord>()
        readableDatabase.rawQuery(
            "SELECT date_iso, steps, source, updated_at FROM daily_steps ORDER BY date_iso DESC LIMIT ?",
            arrayOf(limitDays.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += DailyStepRecord(
                    dateIso = c.getString(0),
                    steps = c.getLong(1),
                    source = runCatching { StepSource.valueOf(c.getString(2)) }.getOrDefault(StepSource.HARDWARE_SENSOR),
                    updatedAtMillis = c.getLong(3)
                )
            }
        }
        out.reversed()
    }

    suspend fun saveHourlySteps(map: Map<String, List<Long>>) = withContext(Dispatchers.IO) {
        putKv(KEY_HOURLY_STEPS, json.encodeToString(map))
    }

    suspend fun loadHourlySteps(): Map<String, List<Long>> = withContext(Dispatchers.IO) {
        val raw = getKv(KEY_HOURLY_STEPS) ?: return@withContext emptyMap()
        runCatching { json.decodeFromString<Map<String, List<Long>>>(raw) }.getOrDefault(emptyMap())
    }

    suspend fun saveHealthVitals(vitals: HealthVitalsSummary) = withContext(Dispatchers.IO) {
        putKv(KEY_HEALTH_VITALS, json.encodeToString(vitals))
    }

    suspend fun loadHealthVitals(): HealthVitalsSummary = withContext(Dispatchers.IO) {
        val raw = getKv(KEY_HEALTH_VITALS) ?: return@withContext HealthVitalsSummary()
        runCatching { json.decodeFromString<HealthVitalsSummary>(raw) }.getOrDefault(HealthVitalsSummary())
    }

    suspend fun saveMarketSnapshot(snapshot: NepalMarketSnapshot) = withContext(Dispatchers.IO) {
        putKv(KEY_MARKET_SNAPSHOT, json.encodeToString(snapshot))
    }

    suspend fun loadMarketSnapshot(): NepalMarketSnapshot = withContext(Dispatchers.IO) {
        val raw = getKv(KEY_MARKET_SNAPSHOT) ?: return@withContext NepalMarketSnapshot()
        runCatching { json.decodeFromString<NepalMarketSnapshot>(raw) }.getOrDefault(NepalMarketSnapshot())
    }

    suspend fun upsertTask(task: SecretaryTask) = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply {
            put("id", task.id)
            put("title", task.title)
            put("notes", task.notes)
            if (task.dueAtMillis != null) put("due_at_millis", task.dueAtMillis) else putNull("due_at_millis")
            put("priority", task.priority.name)
            put("category", task.category.name)
            put("recurrence", task.recurrence.name)
            put("is_completed", if (task.isCompleted) 1 else 0)
            put("reminder_enabled", if (task.reminderEnabled) 1 else 0)
            put("created_at_millis", task.createdAtMillis)
        }
        writableDatabase.insertWithOnConflict("secretary_tasks", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    suspend fun loadTasks(): List<SecretaryTask> = withContext(Dispatchers.IO) {
        val out = mutableListOf<SecretaryTask>()
        readableDatabase.rawQuery(
            """
            SELECT id, title, notes, due_at_millis, priority, category, recurrence, is_completed, reminder_enabled, created_at_millis
            FROM secretary_tasks
            ORDER BY is_completed ASC,
                     CASE WHEN due_at_millis IS NULL THEN 1 ELSE 0 END ASC,
                     due_at_millis ASC,
                     created_at_millis DESC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                out += SecretaryTask(
                    id = c.getString(0),
                    title = c.getString(1),
                    notes = c.getString(2),
                    dueAtMillis = if (c.isNull(3)) null else c.getLong(3),
                    priority = runCatching { TaskPriority.valueOf(c.getString(4)) }.getOrDefault(TaskPriority.HIGH),
                    category = runCatching { TaskCategory.valueOf(c.getString(5)) }.getOrDefault(TaskCategory.WORK),
                    recurrence = runCatching { TaskRecurrence.valueOf(c.getString(6)) }.getOrDefault(TaskRecurrence.NONE),
                    isCompleted = c.getInt(7) == 1,
                    reminderEnabled = c.getInt(8) == 1,
                    createdAtMillis = c.getLong(9)
                )
            }
        }
        out
    }

    suspend fun deleteTask(taskId: String) = withContext(Dispatchers.IO) {
        writableDatabase.delete("secretary_tasks", "id = ?", arrayOf(taskId))
    }

    suspend fun upsertEmailAlert(alert: EmailAlertItem) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val existingIsRead = db.rawQuery(
                "SELECT is_read FROM email_alerts WHERE id = ?",
                arrayOf(alert.id)
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) == 1 else null
            }
            val cv = ContentValues().apply {
                put("id", alert.id)
                put("package_name", alert.packageName)
                put("app_label", alert.appLabel)
                put("sender", alert.sender)
                put("subject", alert.subject)
                put("snippet", alert.snippet)
                put("received_at_millis", alert.receivedAtMillis)
                put("tag", alert.tag.name)
                put("is_urgent", if (alert.isUrgent) 1 else 0)
                put("is_read", if (preserveEmailReadState(existingIsRead, alert.isRead)) 1 else 0)
            }
            db.insertWithOnConflict("email_alerts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            // Keep local inbox lean (latest 120 alerts)
            db.execSQL(
                """
                DELETE FROM email_alerts
                WHERE id NOT IN (
                    SELECT id FROM email_alerts ORDER BY received_at_millis DESC LIMIT 120
                )
                """.trimIndent()
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun loadEmailAlerts(limit: Int = 100): List<EmailAlertItem> = withContext(Dispatchers.IO) {
        val out = mutableListOf<EmailAlertItem>()
        readableDatabase.rawQuery(
            """
            SELECT id, package_name, app_label, sender, subject, snippet, received_at_millis, tag, is_urgent, is_read
            FROM email_alerts
            ORDER BY received_at_millis DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += EmailAlertItem(
                    id = c.getString(0),
                    packageName = c.getString(1),
                    appLabel = c.getString(2),
                    sender = c.getString(3),
                    subject = c.getString(4),
                    snippet = c.getString(5),
                    receivedAtMillis = c.getLong(6),
                    tag = runCatching { EmailAlertTag.valueOf(c.getString(7)) }.getOrDefault(EmailAlertTag.GENERAL),
                    isUrgent = c.getInt(8) == 1,
                    isRead = c.getInt(9) == 1
                )
            }
        }
        out
    }

    suspend fun markEmailAlertRead(alertId: String, read: Boolean = true) = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply { put("is_read", if (read) 1 else 0) }
        writableDatabase.update("email_alerts", cv, "id = ?", arrayOf(alertId))
    }

    suspend fun markAllEmailsRead() = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply { put("is_read", 1) }
        writableDatabase.update("email_alerts", cv, null, null)
    }

    suspend fun deleteEmailAlert(alertId: String) = withContext(Dispatchers.IO) {
        writableDatabase.delete("email_alerts", "id = ?", arrayOf(alertId))
    }

    suspend fun clearEmailAlerts() = withContext(Dispatchers.IO) {
        writableDatabase.delete("email_alerts", null, null)
    }

    suspend fun cleanupMaskedEmailPlaceholders(): Int = withContext(Dispatchers.IO) {
        val emailDeleted = writableDatabase.delete(
            "email_alerts",
            """
            LOWER(sender) LIKE ? OR LOWER(subject) LIKE ? OR LOWER(snippet) LIKE ? OR
            LOWER(sender) LIKE ? OR LOWER(subject) LIKE ? OR LOWER(snippet) LIKE ? OR
            LOWER(subject) LIKE ? OR LOWER(snippet) LIKE ?
            """.trimIndent(),
            arrayOf(
                "%content hidden%", "%content hidden%", "%content hidden%",
                "%contents hidden%", "%contents hidden%", "%contents hidden%",
                "%hidden content%", "%hidden content%"
            )
        )
        val waDeleted = writableDatabase.delete(
            "whatsapp_messages",
            """
            LOWER(chat_title) LIKE ? OR LOWER(sender) LIKE ? OR LOWER(message_text) LIKE ? OR
            LOWER(chat_title) LIKE ? OR LOWER(sender) LIKE ? OR LOWER(message_text) LIKE ? OR
            LOWER(message_text) LIKE ?
            """.trimIndent(),
            arrayOf(
                "%content hidden%", "%content hidden%", "%content hidden%",
                "%contents hidden%", "%contents hidden%", "%contents hidden%",
                "%hidden content%"
            )
        )
        emailDeleted + waDeleted
    }

    suspend fun saveChatMessage(message: ChatMessage) = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply {
            put("id", message.id)
            put("role", message.role.name)
            put("content", message.content)
            put("timestamp_millis", message.timestampMillis)
            put("engine_tag", message.engineTag)
            if (message.tokensPerSec != null) put("tokens_per_sec", message.tokensPerSec) else putNull("tokens_per_sec")
        }
        writableDatabase.insertWithOnConflict("chat_messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    suspend fun loadChatMessages(limit: Int = 80): List<ChatMessage> = withContext(Dispatchers.IO) {
        val out = mutableListOf<ChatMessage>()
        readableDatabase.rawQuery(
            "SELECT id, role, content, timestamp_millis, engine_tag, tokens_per_sec FROM chat_messages ORDER BY timestamp_millis DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += ChatMessage(
                    id = c.getString(0),
                    role = runCatching { ChatRole.valueOf(c.getString(1)) }.getOrDefault(ChatRole.ASSISTANT),
                    content = c.getString(2),
                    timestampMillis = c.getLong(3),
                    engineTag = c.getString(4),
                    tokensPerSec = if (c.isNull(5)) null else c.getFloat(5)
                )
            }
        }
        out.reversed()
    }

    suspend fun loadWorkProjects(): List<WorkProject> = withContext(Dispatchers.IO) {
        val out = mutableListOf<WorkProject>()
        readableDatabase.rawQuery(
            """
            SELECT id, name, client_or_org, category, status, completion_pct, pending_items,
                   estimated_revenue, direct_cost, start_date_iso, due_date_iso, linked_url,
                   notes, updated_at_millis
            FROM work_projects
            ORDER BY
                CASE status
                    WHEN 'ACTIVE' THEN 0
                    WHEN 'UPCOMING' THEN 1
                    WHEN 'ON_HOLD' THEN 2
                    ELSE 3
                END ASC,
                CASE WHEN due_date_iso = '' THEN 1 ELSE 0 END ASC,
                due_date_iso ASC,
                updated_at_millis DESC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                val status = runCatching { WorkProjectStatus.valueOf(c.getString(4)) }
                    .getOrDefault(WorkProjectStatus.ACTIVE)
                out += WorkProject(
                    id = c.getString(0),
                    name = c.getString(1),
                    clientOrOrg = c.getString(2),
                    category = c.getString(3),
                    status = status,
                    completionPercent = c.getInt(5).coerceIn(0, 100),
                    pendingItems = c.getString(6),
                    estimatedRevenue = c.getDouble(7),
                    directCost = c.getDouble(8),
                    startDateIso = c.getString(9),
                    dueDateIso = c.getString(10),
                    linkedSheetOrDocUrl = c.getString(11),
                    notes = c.getString(12),
                    updatedAtMillis = c.getLong(13)
                )
            }
        }
        out
    }

    suspend fun upsertWorkProject(project: WorkProject) = withContext(Dispatchers.IO) {
        val normalized = project.copy(
            completionPercent = project.completionPercent.coerceIn(0, 100),
            estimatedRevenue = DayBookParserAndHygiene.round2(project.estimatedRevenue.coerceAtLeast(0.0)),
            directCost = DayBookParserAndHygiene.round2(project.directCost.coerceAtLeast(0.0))
        )
        val cv = ContentValues().apply {
            put("id", normalized.id)
            put("name", normalized.name)
            put("client_or_org", normalized.clientOrOrg)
            put("category", normalized.category)
            put("status", normalized.status.name)
            put("completion_pct", normalized.completionPercent)
            put("pending_items", normalized.pendingItems)
            put("estimated_revenue", normalized.estimatedRevenue)
            put("direct_cost", normalized.directCost)
            put("net_profit", normalized.netProfit)
            put("margin_pct", normalized.marginPercent)
            put("start_date_iso", normalized.startDateIso)
            put("due_date_iso", normalized.dueDateIso)
            put("linked_url", normalized.linkedSheetOrDocUrl)
            put("notes", normalized.notes)
            put("updated_at_millis", normalized.updatedAtMillis)
        }
        writableDatabase.insertWithOnConflict("work_projects", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    suspend fun mergeRemoteWorkProjects(remoteProjects: List<WorkProject>) = withContext(Dispatchers.IO) {
        if (remoteProjects.isEmpty()) return@withContext
        val existingByName = loadWorkProjects().associateBy { it.name.trim().lowercase() }
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (raw in remoteProjects) {
                val existing = existingByName[raw.name.trim().lowercase()]
                val resolvedId = existing?.id ?: raw.id
                val normalized = raw.copy(
                    id = resolvedId,
                    completionPercent = raw.completionPercent.coerceIn(0, 100),
                    estimatedRevenue = DayBookParserAndHygiene.round2(raw.estimatedRevenue.coerceAtLeast(0.0)),
                    directCost = DayBookParserAndHygiene.round2(raw.directCost.coerceAtLeast(0.0))
                )
                val cv = ContentValues().apply {
                    put("id", normalized.id)
                    put("name", normalized.name)
                    put("client_or_org", normalized.clientOrOrg)
                    put("category", normalized.category)
                    put("status", normalized.status.name)
                    put("completion_pct", normalized.completionPercent)
                    put("pending_items", normalized.pendingItems)
                    put("estimated_revenue", normalized.estimatedRevenue)
                    put("direct_cost", normalized.directCost)
                    put("net_profit", normalized.netProfit)
                    put("margin_pct", normalized.marginPercent)
                    put("start_date_iso", normalized.startDateIso)
                    put("due_date_iso", normalized.dueDateIso)
                    put("linked_url", normalized.linkedSheetOrDocUrl)
                    put("notes", normalized.notes)
                    put("updated_at_millis", normalized.updatedAtMillis)
                }
                db.insertWithOnConflict("work_projects", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun deleteWorkProject(projectId: String) = withContext(Dispatchers.IO) {
        writableDatabase.delete("work_projects", "id = ?", arrayOf(projectId))
    }

    suspend fun loadWorkDocuments(limit: Int = 60): List<WorkDocumentSummary> = withContext(Dispatchers.IO) {
        val out = mutableListOf<WorkDocumentSummary>()
        readableDatabase.rawQuery(
            """
            SELECT id, title, mime_type, url, folder_name, last_modified_iso, snippet,
                   linked_project_name, synced_at_millis
            FROM work_documents
            ORDER BY last_modified_iso DESC, synced_at_millis DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.coerceIn(1, 200).toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += WorkDocumentSummary(
                    id = c.getString(0),
                    title = c.getString(1),
                    mimeType = c.getString(2),
                    url = c.getString(3),
                    folderName = c.getString(4),
                    lastModifiedIso = c.getString(5),
                    snippet = c.getString(6),
                    linkedProjectName = c.getString(7),
                    syncedAtMillis = c.getLong(8)
                )
            }
        }
        out
    }

    suspend fun replaceWorkDocuments(documents: List<WorkDocumentSummary>, syncedLabel: String) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("work_documents", null, null)
            for (doc in documents) {
                val cv = ContentValues().apply {
                    put("id", doc.id)
                    put("title", doc.title)
                    put("mime_type", doc.mimeType)
                    put("url", doc.url)
                    put("folder_name", doc.folderName)
                    put("last_modified_iso", doc.lastModifiedIso)
                    put("snippet", doc.snippet.take(1600))
                    put("linked_project_name", doc.linkedProjectName)
                    put("synced_at_millis", doc.syncedAtMillis)
                }
                db.insertWithOnConflict("work_documents", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            putKvTx(db, KEY_LAST_WORK_SYNC_LABEL, syncedLabel)
            putKvTx(db, KEY_LAST_WORK_SYNC_MS, System.currentTimeMillis().toString())
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun loadLastWorkSyncLabel(): String = withContext(Dispatchers.IO) {
        getKv(KEY_LAST_WORK_SYNC_LABEL) ?: "Not synced yet"
    }

    suspend fun loadLastWorkSyncMillis(): Long = withContext(Dispatchers.IO) {
        getKv(KEY_LAST_WORK_SYNC_MS)?.toLongOrNull() ?: 0L
    }

    suspend fun saveLastImapSyncLabel(label: String) = withContext(Dispatchers.IO) {
        putKv(KEY_LAST_IMAP_SYNC_LABEL, label)
        putKv(KEY_LAST_IMAP_SYNC_MS, System.currentTimeMillis().toString())
    }

    suspend fun loadLastImapSyncLabel(): String = withContext(Dispatchers.IO) {
        getKv(KEY_LAST_IMAP_SYNC_LABEL) ?: "Not synced yet"
    }

    suspend fun loadLastImapSyncMillis(): Long = withContext(Dispatchers.IO) {
        getKv(KEY_LAST_IMAP_SYNC_MS)?.toLongOrNull() ?: 0L
    }

    suspend fun loadDismissedSuggestionIds(): Set<String> = withContext(Dispatchers.IO) {
        val raw = getKv(KEY_DISMISSED_SUGGESTIONS) ?: return@withContext emptySet()
        runCatching { json.decodeFromString<List<String>>(raw).toSet() }.getOrDefault(emptySet())
    }

    suspend fun dismissSuggestionId(id: String) = withContext(Dispatchers.IO) {
        val current = loadDismissedSuggestionIds().toMutableList()
        if (id !in current) {
            current.add(0, id)
        }
        putKv(KEY_DISMISSED_SUGGESTIONS, json.encodeToString(current.take(150)))
    }

    suspend fun saveWeeklyExecutiveProfile(profile: WeeklyExecutiveProfile) = withContext(Dispatchers.IO) {
        putKv(KEY_WEEKLY_EXEC_PROFILE, json.encodeToString(profile))
    }

    suspend fun loadWeeklyExecutiveProfile(): WeeklyExecutiveProfile = withContext(Dispatchers.IO) {
        val raw = getKv(KEY_WEEKLY_EXEC_PROFILE) ?: return@withContext WeeklyExecutiveProfile()
        runCatching { json.decodeFromString<WeeklyExecutiveProfile>(raw) }.getOrDefault(WeeklyExecutiveProfile())
    }

    suspend fun upsertMusicPlayEvents(events: List<MusicPlayEvent>): Int = withContext(Dispatchers.IO) {
        if (events.isEmpty()) return@withContext 0
        val db = writableDatabase
        var count = 0
        db.beginTransaction()
        try {
            for (ev in events) {
                val cv = ContentValues().apply {
                    put("id", ev.id)
                    put("source_package", ev.sourcePackage.take(80))
                    put("media_id", ev.mediaId.take(80))
                    put("title", ev.title.take(160))
                    put("artist", ev.artist.take(140))
                    put("album", ev.album.take(140))
                    put("genre", ev.genre.take(80))
                    put("release_year", ev.releaseYear)
                    put("duration_ms", ev.durationMs)
                    put("listened_ms", ev.listenedMs)
                    put("played_at_millis", ev.playedAtMillis)
                    put("is_favorite", if (ev.isFavorite) 1 else 0)
                    put("outcome", ev.outcome.take(32))
                    put("time_bucket", ev.timeBucket.take(24))
                }
                db.insertWithOnConflict("music_listening_history", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                count++
            }
            // Keep latest 1500 rows so local DB remains lean
            db.execSQL(
                """
                DELETE FROM music_listening_history WHERE id NOT IN (
                    SELECT id FROM music_listening_history ORDER BY played_at_millis DESC LIMIT 1500
                )
                """.trimIndent()
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        count
    }

    suspend fun loadMusicPlayEvents(limit: Int = 500): List<MusicPlayEvent> = withContext(Dispatchers.IO) {
        val out = mutableListOf<MusicPlayEvent>()
        readableDatabase.rawQuery(
            """
            SELECT id, source_package, media_id, title, artist, album, genre, release_year,
                   duration_ms, listened_ms, played_at_millis, is_favorite, outcome, time_bucket
            FROM music_listening_history
            ORDER BY played_at_millis DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += MusicPlayEvent(
                    id = c.getString(0),
                    sourcePackage = c.getString(1),
                    mediaId = c.getString(2),
                    title = c.getString(3),
                    artist = c.getString(4),
                    album = c.getString(5),
                    genre = c.getString(6),
                    releaseYear = c.getInt(7),
                    durationMs = c.getLong(8),
                    listenedMs = c.getLong(9),
                    playedAtMillis = c.getLong(10),
                    isFavorite = c.getInt(11) == 1,
                    outcome = c.getString(12),
                    timeBucket = c.getString(13)
                )
            }
        }
        out
    }

    suspend fun clearMusicHistory() = withContext(Dispatchers.IO) {
        writableDatabase.delete("music_listening_history", null, null)
    }

    suspend fun saveMusicSyncMeta(meta: MusicSyncMeta) = withContext(Dispatchers.IO) {
        putKv(KEY_MUSIC_SYNC_META, json.encodeToString(meta))
    }

    suspend fun loadMusicSyncMeta(): MusicSyncMeta = withContext(Dispatchers.IO) {
        val raw = getKv(KEY_MUSIC_SYNC_META) ?: return@withContext MusicSyncMeta()
        runCatching { json.decodeFromString<MusicSyncMeta>(raw) }.getOrDefault(MusicSyncMeta())
    }

    suspend fun upsertWhatsAppMessages(messages: List<WhatsAppMessageItem>): Int = withContext(Dispatchers.IO) {
        if (messages.isEmpty()) return@withContext 0
        val db = writableDatabase
        var inserted = 0
        db.beginTransaction()
        try {
            for (msg in messages) {
                val existingRead = db.rawQuery(
                    "SELECT is_read FROM whatsapp_messages WHERE id = ?",
                    arrayOf(msg.id)
                ).use { c -> if (c.moveToFirst()) c.getInt(0) == 1 else null }
                val finalRead = existingRead ?: msg.isRead
                if (existingRead == null) inserted++
                val cv = ContentValues().apply {
                    put("id", msg.id)
                    put("chat_title", msg.chatTitle.take(120))
                    put("sender", msg.sender.take(120))
                    put("message_text", msg.messageText.take(1500))
                    put("timestamp_millis", msg.timestampMillis)
                    put("is_group", if (msg.isGroup) 1 else 0)
                    put("source", msg.source)
                    put("is_read", if (finalRead) 1 else 0)
                }
                db.insertWithOnConflict("whatsapp_messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            // Keep up to 1,500 most recent WhatsApp messages locally so SQLite stays fast
            db.execSQL(
                """
                DELETE FROM whatsapp_messages
                WHERE id NOT IN (
                    SELECT id FROM whatsapp_messages ORDER BY timestamp_millis DESC LIMIT 1500
                )
                """.trimIndent()
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        inserted
    }

    suspend fun loadWhatsAppMessages(limit: Int = 250): List<WhatsAppMessageItem> = withContext(Dispatchers.IO) {
        val out = mutableListOf<WhatsAppMessageItem>()
        readableDatabase.rawQuery(
            """
            SELECT id, chat_title, sender, message_text, timestamp_millis, is_group, source, is_read
            FROM whatsapp_messages
            ORDER BY timestamp_millis DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.coerceIn(1, 1500).toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += WhatsAppMessageItem(
                    id = c.getString(0),
                    chatTitle = c.getString(1),
                    sender = c.getString(2),
                    messageText = c.getString(3),
                    timestampMillis = c.getLong(4),
                    isGroup = c.getInt(5) == 1,
                    source = c.getString(6),
                    isRead = c.getInt(7) == 1
                )
            }
        }
        out
    }

    suspend fun markWhatsAppRead(id: String) = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply { put("is_read", 1) }
        writableDatabase.update("whatsapp_messages", cv, "id = ?", arrayOf(id))
    }

    suspend fun markAllWhatsAppRead() = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply { put("is_read", 1) }
        writableDatabase.update("whatsapp_messages", cv, null, null)
    }

    suspend fun deleteWhatsAppMessage(id: String) = withContext(Dispatchers.IO) {
        writableDatabase.delete("whatsapp_messages", "id = ?", arrayOf(id))
    }

    suspend fun clearWhatsAppMessages() = withContext(Dispatchers.IO) {
        writableDatabase.delete("whatsapp_messages", null, null)
    }

    suspend fun saveLastHabitsSyncLabel(label: String) = withContext(Dispatchers.IO) {
        putKv(KEY_LAST_HABITS_SYNC_LABEL, label)
    }

    suspend fun loadLastHabitsSyncLabel(): String = withContext(Dispatchers.IO) {
        getKv(KEY_LAST_HABITS_SYNC_LABEL) ?: "Not synced yet"
    }

    suspend fun upsertAppUsageDaily(records: List<AppUsageDailyRecord>, retentionStartIso: String? = null) = withContext(Dispatchers.IO) {
        if (records.isEmpty()) return@withContext
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (rec in records) {
                val cv = ContentValues().apply {
                    put("id", rec.id)
                    put("date_iso", rec.dateIso)
                    put("package_name", rec.packageName)
                    put("app_label", rec.appLabel.take(80))
                    put("category", rec.category.name)
                    put("foreground_minutes", rec.foregroundMinutes.coerceAtLeast(0))
                    put("launch_count", rec.launchCount.coerceAtLeast(0))
                    put("late_night_minutes", rec.lateNightMinutes.coerceAtLeast(0))
                    put("updated_at_millis", rec.updatedAtMillis)
                }
                db.insertWithOnConflict("app_usage_daily", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            if (!retentionStartIso.isNullOrBlank()) {
                db.delete("app_usage_daily", "date_iso < ?", arrayOf(retentionStartIso))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun loadRecentAppUsage(limitRows: Int = 400): List<AppUsageDailyRecord> = withContext(Dispatchers.IO) {
        val out = mutableListOf<AppUsageDailyRecord>()
        readableDatabase.rawQuery(
            """
            SELECT id, date_iso, package_name, app_label, category, foreground_minutes, launch_count, late_night_minutes, updated_at_millis
            FROM app_usage_daily
            ORDER BY date_iso DESC, foreground_minutes DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limitRows.coerceIn(1, 1000).toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += AppUsageDailyRecord(
                    id = c.getString(0),
                    dateIso = c.getString(1),
                    packageName = c.getString(2),
                    appLabel = c.getString(3),
                    category = runCatching { AppHabitCategory.valueOf(c.getString(4)) }.getOrDefault(AppHabitCategory.OTHER),
                    foregroundMinutes = c.getInt(5),
                    launchCount = c.getInt(6),
                    lateNightMinutes = c.getInt(7),
                    updatedAtMillis = c.getLong(8)
                )
            }
        }
        out
    }

    suspend fun upsertDigitalActivityItems(items: List<DigitalActivityItem>): Int = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext 0
        val db = writableDatabase
        var inserted = 0
        db.beginTransaction()
        try {
            for (item in items) {
                val exists = db.rawQuery(
                    "SELECT 1 FROM digital_activity_items WHERE id = ?",
                    arrayOf(item.id)
                ).use { c -> c.moveToFirst() }
                if (!exists) inserted++
                val cv = ContentValues().apply {
                    put("id", item.id)
                    put("source", item.source.take(40))
                    put("title", item.title.take(240))
                    put("url", item.url.take(500))
                    put("domain_or_channel", item.domainOrChannel.take(120))
                    put("topic_tag", item.topicTag.take(60))
                    put("timestamp_millis", item.timestampMillis)
                    put("notes", item.notes.take(400))
                }
                db.insertWithOnConflict("digital_activity_items", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            // Keep up to 1,000 most recent browsing/watch/saved items locally
            db.execSQL(
                """
                DELETE FROM digital_activity_items
                WHERE id NOT IN (
                    SELECT id FROM digital_activity_items ORDER BY timestamp_millis DESC LIMIT 1000
                )
                """.trimIndent()
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        inserted
    }

    suspend fun loadDigitalActivityItems(limit: Int = 250): List<DigitalActivityItem> = withContext(Dispatchers.IO) {
        val out = mutableListOf<DigitalActivityItem>()
        readableDatabase.rawQuery(
            """
            SELECT id, source, title, url, domain_or_channel, topic_tag, timestamp_millis, notes
            FROM digital_activity_items
            ORDER BY timestamp_millis DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.coerceIn(1, 1000).toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += DigitalActivityItem(
                    id = c.getString(0),
                    source = c.getString(1),
                    title = c.getString(2),
                    url = c.getString(3),
                    domainOrChannel = c.getString(4),
                    topicTag = c.getString(5),
                    timestampMillis = c.getLong(6),
                    notes = c.getString(7)
                )
            }
        }
        out
    }

    suspend fun deleteDigitalActivityItem(id: String) = withContext(Dispatchers.IO) {
        writableDatabase.delete("digital_activity_items", "id = ?", arrayOf(id))
    }

    suspend fun clearDigitalActivityItems() = withContext(Dispatchers.IO) {
        writableDatabase.delete("digital_activity_items", null, null)
    }

    suspend fun clearChatHistory() = withContext(Dispatchers.IO) {
        writableDatabase.delete("chat_messages", null, null)
    }

    data class SqlQueryTable(
        val columns: List<String>,
        val rows: List<List<String>>,
        val truncated: Boolean
    )

    fun runReadOnlySelectQueryBlocking(rawSql: String, maxRows: Int = 50): Result<SqlQueryTable> {
        val validated = when (val check = ReadOnlySqlGuard.validate(rawSql)) {
            is SqlValidationResult.Allowed -> check.normalizedSql
            is SqlValidationResult.Rejected -> return Result.failure(IllegalArgumentException(check.reason))
        }
        val cap = maxRows.coerceIn(1, 50)
        return runCatching {
            readableDatabase.rawQuery(validated, null).use { cursor ->
                val cols = cursor.columnNames.toList()
                val outRows = mutableListOf<List<String>>()
                var truncated = false
                while (cursor.moveToNext()) {
                    if (outRows.size >= cap) {
                        truncated = true
                        break
                    }
                    val row = ArrayList<String>(cols.size)
                    for (i in cols.indices) {
                        row += when (cursor.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> ""
                            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i).toString()
                            Cursor.FIELD_TYPE_FLOAT -> DayBookParserAndHygiene.round2(cursor.getDouble(i)).toString()
                            Cursor.FIELD_TYPE_STRING -> cursor.getString(i).orEmpty().take(160)
                            Cursor.FIELD_TYPE_BLOB -> "<blob>"
                            else -> cursor.getString(i).orEmpty().take(160)
                        }
                    }
                    outRows += row
                }
                SqlQueryTable(columns = cols, rows = outRows, truncated = truncated)
            }
        }
    }

    suspend fun getStringValue(key: String): String? = withContext(Dispatchers.IO) { getKv(key) }
    suspend fun putStringValue(key: String, value: String) = withContext(Dispatchers.IO) { putKv(key, value) }

    private fun getKv(key: String): String? {
        return readableDatabase.rawQuery("SELECT v FROM app_kv WHERE k = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }

    private fun putKv(key: String, value: String) {
        putKvTx(writableDatabase, key, value)
    }

    private fun putKvTx(db: SQLiteDatabase, key: String, value: String) {
        val cv = ContentValues().apply {
            put("k", key)
            put("v", value)
        }
        db.insertWithOnConflict("app_kv", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    companion object {
        private const val DB_NAME = "personal_secretary.db"
        private const val DB_VERSION = 9
        private const val KEY_PROFILE = "profile_v1"
        private const val KEY_SSF = "ssf_v1"
        private const val KEY_EARNINGS = "earnings_v1"
        private const val KEY_ABBREV = "abbrev_v1"
        private const val KEY_HYGIENE = "hygiene_v1"
        private const val KEY_VIDEO_SLOTS = "video_slots_v1"
        private const val KEY_LATEST_BRIEFING = "latest_briefing_v1"
        private const val KEY_HOURLY_STEPS = "hourly_steps_v1"
        private const val KEY_HEALTH_VITALS = "health_vitals_v1"
        private const val KEY_MARKET_SNAPSHOT = "nepal_market_v1"
        private const val KEY_LAST_DAYBOOK_SYNC_MS = "last_daybook_sync_ms_v1"
        private const val KEY_LAST_WORK_SYNC_LABEL = "last_work_sync_label_v1"
        private const val KEY_LAST_WORK_SYNC_MS = "last_work_sync_ms_v1"
        private const val KEY_LAST_IMAP_SYNC_LABEL = "last_imap_sync_label_v1"
        private const val KEY_LAST_IMAP_SYNC_MS = "last_imap_sync_ms_v1"
        private const val KEY_LAST_HABITS_SYNC_LABEL = "last_habits_sync_label_v1"
        private const val KEY_DISMISSED_SUGGESTIONS = "dismissed_proactive_suggestions_v1"
        private const val KEY_WEEKLY_EXEC_PROFILE = "weekly_exec_profile_v1"
        private const val KEY_MUSIC_SYNC_META = "music_sync_meta_v1"
    }
}
