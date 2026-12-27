package com.evraklens.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.evraklens.app.model.CreditorFolder
import com.evraklens.app.model.DashboardStats
import com.evraklens.app.model.DocumentStatus
import com.evraklens.app.model.DocumentType
import com.evraklens.app.model.EvrakDocument
import com.evraklens.app.model.PartyInfo
import com.evraklens.app.model.PartyRole
import com.evraklens.app.validation.TurkishIdValidator
import org.json.JSONArray

class EvrakDatabaseHelper(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE creditors (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                normalized_name TEXT NOT NULL,
                tax_or_tc_no TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT '',
                folder_slug TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_creditors_norm ON creditors(normalized_name)")
        db.execSQL("CREATE INDEX idx_creditors_tax ON creditors(tax_or_tc_no)")

        db.execSQL(
            """
            CREATE TABLE documents (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                creditor_id INTEGER NOT NULL,
                doc_type TEXT NOT NULL,
                status TEXT NOT NULL,
                title TEXT NOT NULL,
                pdf_path TEXT NOT NULL,
                tiff_path TEXT NOT NULL DEFAULT '',
                amount_kurus INTEGER NOT NULL DEFAULT 0,
                paid_kurus INTEGER NOT NULL DEFAULT 0,
                written_amount_text TEXT NOT NULL DEFAULT '',
                currency TEXT NOT NULL DEFAULT 'TL',
                issue_date TEXT NOT NULL DEFAULT '',
                due_or_ibraz_date TEXT NOT NULL DEFAULT '',
                place_of_issue TEXT NOT NULL DEFAULT '',
                bank_or_court_name TEXT NOT NULL DEFAULT '',
                serial_or_case_no TEXT NOT NULL DEFAULT '',
                has_dishonor_stamp INTEGER NOT NULL DEFAULT 0,
                has_takas_payment INTEGER NOT NULL DEFAULT 0,
                has_protest INTEGER NOT NULL DEFAULT 0,
                payment_note TEXT NOT NULL DEFAULT '',
                auto_summary TEXT NOT NULL DEFAULT '',
                office_note TEXT NOT NULL DEFAULT '',
                warnings_json TEXT NOT NULL DEFAULT '[]',
                ai_source TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                FOREIGN KEY(creditor_id) REFERENCES creditors(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_docs_creditor ON documents(creditor_id)")
        db.execSQL("CREATE INDEX idx_docs_status ON documents(status)")

        db.execSQL(
            """
            CREATE TABLE parties (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                document_id INTEGER NOT NULL,
                role TEXT NOT NULL,
                name TEXT NOT NULL,
                id_number TEXT NOT NULL DEFAULT '',
                id_type TEXT NOT NULL DEFAULT '',
                id_valid INTEGER NOT NULL DEFAULT 1,
                source_hint TEXT NOT NULL DEFAULT '',
                sort_order INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY(document_id) REFERENCES documents(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_parties_doc ON parties(document_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Ilk surum; gelecekteki migrasyonlar buraya eklenecek.
    }

    fun getDashboardStats(): DashboardStats {
        val db = readableDatabase
        var creditorCount = 0
        var docCount = 0
        var pendingCount = 0
        var remaining = 0L

        db.rawQuery("SELECT COUNT(*) FROM creditors", null).use { c ->
            if (c.moveToFirst()) creditorCount = c.getInt(0)
        }
        db.rawQuery(
            """
            SELECT
                COUNT(*),
                SUM(CASE WHEN status = ? THEN 1 ELSE 0 END),
                SUM(CASE WHEN amount_kurus > paid_kurus THEN amount_kurus - paid_kurus ELSE 0 END)
            FROM documents
            """.trimIndent(),
            arrayOf(DocumentStatus.IHTIYATI_HACIZ.name)
        ).use { c ->
            if (c.moveToFirst()) {
                docCount = c.getInt(0)
                pendingCount = c.getInt(1)
                remaining = c.getLong(2)
            }
        }
        return DashboardStats(
            creditorCount = creditorCount,
            documentCount = docCount,
            pendingIhtiyatiCount = pendingCount,
            totalRemainingKurus = remaining
        )
    }

    fun getAllCreditorFolders(query: String = ""): List<CreditorFolder> {
        val db = readableDatabase
        val trimmed = query.trim()
        val hasQuery = trimmed.isNotEmpty()
        val normQuery = "%${TurkishIdValidator.normalizeName(trimmed)}%"
        val rawLike = "%$trimmed%"

        val sql = buildString {
            append(
                """
                SELECT
                    c.id, c.name, c.normalized_name, c.tax_or_tc_no, c.notes, c.folder_slug,
                    c.created_at, c.updated_at,
                    COUNT(d.id) AS doc_count,
                    COALESCE(SUM(d.amount_kurus), 0) AS total_amount,
                    COALESCE(SUM(d.paid_kurus), 0) AS total_paid
                FROM creditors c
                LEFT JOIN documents d ON d.creditor_id = c.id
                """.trimIndent()
            )
            if (hasQuery) {
                append(" WHERE c.normalized_name LIKE ? OR c.tax_or_tc_no LIKE ? OR c.name LIKE ? ")
            }
            append(" GROUP BY c.id ORDER BY c.updated_at DESC")
        }

        val args = if (hasQuery) arrayOf(normQuery, rawLike, rawLike) else null
        val list = mutableListOf<CreditorFolder>()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                list.add(readCreditorFolder(c))
            }
        }
        return list
    }

    fun getCreditorById(id: Long): CreditorFolder? {
        val db = readableDatabase
        val sql =
            """
            SELECT
                c.id, c.name, c.normalized_name, c.tax_or_tc_no, c.notes, c.folder_slug,
                c.created_at, c.updated_at,
                COUNT(d.id) AS doc_count,
                COALESCE(SUM(d.amount_kurus), 0) AS total_amount,
                COALESCE(SUM(d.paid_kurus), 0) AS total_paid
            FROM creditors c
            LEFT JOIN documents d ON d.creditor_id = c.id
            WHERE c.id = ?
            GROUP BY c.id
            """.trimIndent()
        db.rawQuery(sql, arrayOf(id.toString())).use { c ->
            return if (c.moveToFirst()) readCreditorFolder(c) else null
        }
    }

    fun findMatchingCreditor(name: String, idNumber: String): CreditorFolder? {
        val cleanedId = TurkishIdValidator.extractDigits(idNumber)
        val normName = TurkishIdValidator.normalizeName(name)
        val all = getAllCreditorFolders()
        if (cleanedId.length in 10..11) {
            all.firstOrNull { it.taxOrTcNo == cleanedId }?.let { return it }
        }
        if (normName.isNotEmpty()) {
            all.firstOrNull { it.normalizedName == normName }?.let { return it }
            if (normName.length >= 5) {
                all.firstOrNull {
                    it.normalizedName.contains(normName) || normName.contains(it.normalizedName)
                }?.let { return it }
            }
        }
        return null
    }

    fun createOrGetCreditor(name: String, idNumber: String): CreditorFolder {
        val safeName = name.trim().ifEmpty { "İsimsiz Alacaklı" }
        val cleanedId = TurkishIdValidator.extractDigits(idNumber)
        val existing = findMatchingCreditor(safeName, cleanedId)
        val now = System.currentTimeMillis()
        val db = writableDatabase

        if (existing != null) {
            if (existing.taxOrTcNo.isBlank() && cleanedId.isNotBlank()) {
                val values = ContentValues().apply {
                    put("tax_or_tc_no", cleanedId)
                    put("updated_at", now)
                }
                db.update("creditors", values, "id = ?", arrayOf(existing.id.toString()))
                return getCreditorById(existing.id) ?: existing
            }
            return existing
        }

        val norm = TurkishIdValidator.normalizeName(safeName).ifEmpty { "alacakli" }
        val slug = ensureUniqueSlug(db, TurkishIdValidator.slugify(safeName))
        val values = ContentValues().apply {
            put("name", safeName)
            put("normalized_name", norm)
            put("tax_or_tc_no", cleanedId)
            put("notes", "")
            put("folder_slug", slug)
            put("created_at", now)
            put("updated_at", now)
        }
        val newId = db.insertOrThrow("creditors", null, values)
        return requireNotNull(getCreditorById(newId))
    }

    private fun ensureUniqueSlug(db: SQLiteDatabase, baseSlug: String): String {
        var candidate = baseSlug
        var index = 2
        while (true) {
            val exists = db.rawQuery(
                "SELECT 1 FROM creditors WHERE folder_slug = ? LIMIT 1",
                arrayOf(candidate)
            ).use { it.moveToFirst() }
            if (!exists) return candidate
            candidate = "${baseSlug}_$index"
            index++
        }
    }

    fun saveDocument(doc: EvrakDocument): Long {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val warningsJson = JSONArray().apply {
            doc.warnings.forEach { put(it) }
        }.toString()

        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("creditor_id", doc.creditorId)
                put("doc_type", doc.docType.name)
                put("status", doc.status.name)
                put("title", doc.title)
                put("pdf_path", doc.pdfPath)
                put("tiff_path", doc.tiffPath)
                put("amount_kurus", doc.amountKurus)
                put("paid_kurus", doc.paidKurus)
                put("written_amount_text", doc.writtenAmountText)
                put("currency", doc.currency.ifBlank { "TL" })
                put("issue_date", doc.issueDate)
                put("due_or_ibraz_date", doc.dueOrIbrazDate)
                put("place_of_issue", doc.placeOfIssue)
                put("bank_or_court_name", doc.bankOrCourtName)
                put("serial_or_case_no", doc.serialOrCaseNo)
                put("has_dishonor_stamp", if (doc.hasDishonorStamp) 1 else 0)
                put("has_takas_payment", if (doc.hasTakasPayment) 1 else 0)
                put("has_protest", if (doc.hasProtest) 1 else 0)
                put("payment_note", doc.paymentNote)
                put("auto_summary", doc.autoSummary)
                put("office_note", doc.officeNote)
                put("warnings_json", warningsJson)
                put("ai_source", doc.aiSource)
                put("updated_at", now)
            }

            val docId = if (doc.id > 0L) {
                db.update("documents", values, "id = ?", arrayOf(doc.id.toString()))
                db.delete("parties", "document_id = ?", arrayOf(doc.id.toString()))
                doc.id
            } else {
                values.put("created_at", now)
                db.insertOrThrow("documents", null, values)
            }

            doc.parties.forEachIndexed { idx, party ->
                val pValues = ContentValues().apply {
                    put("document_id", docId)
                    put("role", party.role.name)
                    put("name", party.name.trim())
                    put("id_number", party.idNumber.trim())
                    put("id_type", party.idType.trim())
                    put("id_valid", if (party.idValid) 1 else 0)
                    put("source_hint", party.sourceHint.trim())
                    put("sort_order", idx)
                }
                db.insertOrThrow("parties", null, pValues)
            }

            val creditorUpdate = ContentValues().apply {
                put("updated_at", now)
            }
            db.update("creditors", creditorUpdate, "id = ?", arrayOf(doc.creditorId.toString()))

            db.setTransactionSuccessful()
            return docId
        } finally {
            db.endTransaction()
        }
    }

    fun getDocumentsForCreditor(creditorId: Long, statusFilter: DocumentStatus? = null): List<EvrakDocument> {
        val db = readableDatabase
        val args = mutableListOf(creditorId.toString())
        val sql = buildString {
            append(
                """
                SELECT d.*, c.name AS creditor_name, c.tax_or_tc_no AS creditor_id_no
                FROM documents d
                JOIN creditors c ON c.id = d.creditor_id
                WHERE d.creditor_id = ?
                """.trimIndent()
            )
            if (statusFilter != null) {
                append(" AND d.status = ?")
                args.add(statusFilter.name)
            }
            append(" ORDER BY d.updated_at DESC")
        }

        val docs = mutableListOf<EvrakDocument>()
        db.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                docs.add(readDocument(db, c))
            }
        }
        return docs
    }

    fun getDocumentById(docId: Long): EvrakDocument? {
        val db = readableDatabase
        val sql =
            """
            SELECT d.*, c.name AS creditor_name, c.tax_or_tc_no AS creditor_id_no
            FROM documents d
            JOIN creditors c ON c.id = d.creditor_id
            WHERE d.id = ?
            """.trimIndent()
        db.rawQuery(sql, arrayOf(docId.toString())).use { c ->
            return if (c.moveToFirst()) readDocument(db, c) else null
        }
    }

    fun updateOfficeNote(docId: Long, note: String) {
        val values = ContentValues().apply {
            put("office_note", note)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("documents", values, "id = ?", arrayOf(docId.toString()))
    }

    fun updateDocumentStatus(docId: Long, status: DocumentStatus) {
        val values = ContentValues().apply {
            put("status", status.name)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("documents", values, "id = ?", arrayOf(docId.toString()))
    }

    fun updateTiffPath(docId: Long, tiffPath: String) {
        val values = ContentValues().apply {
            put("tiff_path", tiffPath)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("documents", values, "id = ?", arrayOf(docId.toString()))
    }

    fun deleteDocument(docId: Long) {
        writableDatabase.delete("documents", "id = ?", arrayOf(docId.toString()))
    }

    fun deleteCreditor(creditorId: Long) {
        writableDatabase.delete("creditors", "id = ?", arrayOf(creditorId.toString()))
    }

    private fun readCreditorFolder(c: Cursor): CreditorFolder {
        return CreditorFolder(
            id = c.getLong(c.getColumnIndexOrThrow("id")),
            name = c.getString(c.getColumnIndexOrThrow("name")),
            normalizedName = c.getString(c.getColumnIndexOrThrow("normalized_name")),
            taxOrTcNo = c.getString(c.getColumnIndexOrThrow("tax_or_tc_no")),
            notes = c.getString(c.getColumnIndexOrThrow("notes")),
            folderSlug = c.getString(c.getColumnIndexOrThrow("folder_slug")),
            createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
            updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")),
            documentCount = c.getInt(c.getColumnIndexOrThrow("doc_count")),
            totalAmountKurus = c.getLong(c.getColumnIndexOrThrow("total_amount")),
            totalPaidKurus = c.getLong(c.getColumnIndexOrThrow("total_paid"))
        )
    }

    private fun readDocument(db: SQLiteDatabase, c: Cursor): EvrakDocument {
        val docId = c.getLong(c.getColumnIndexOrThrow("id"))
        val warningsRaw = c.getString(c.getColumnIndexOrThrow("warnings_json"))
        val warnings = mutableListOf<String>()
        runCatching {
            val arr = JSONArray(warningsRaw)
            for (i in 0 until arr.length()) {
                warnings.add(arr.optString(i))
            }
        }

        val parties = mutableListOf<PartyInfo>()
        db.rawQuery(
            "SELECT * FROM parties WHERE document_id = ? ORDER BY sort_order ASC, id ASC",
            arrayOf(docId.toString())
        ).use { pc ->
            while (pc.moveToNext()) {
                parties.add(
                    PartyInfo(
                        id = pc.getLong(pc.getColumnIndexOrThrow("id")),
                        role = PartyRole.fromName(pc.getString(pc.getColumnIndexOrThrow("role"))),
                        name = pc.getString(pc.getColumnIndexOrThrow("name")),
                        idNumber = pc.getString(pc.getColumnIndexOrThrow("id_number")),
                        idType = pc.getString(pc.getColumnIndexOrThrow("id_type")),
                        idValid = pc.getInt(pc.getColumnIndexOrThrow("id_valid")) == 1,
                        sourceHint = pc.getString(pc.getColumnIndexOrThrow("source_hint"))
                    )
                )
            }
        }

        return EvrakDocument(
            id = docId,
            creditorId = c.getLong(c.getColumnIndexOrThrow("creditor_id")),
            creditorName = c.getString(c.getColumnIndexOrThrow("creditor_name")),
            creditorIdNo = c.getString(c.getColumnIndexOrThrow("creditor_id_no")),
            docType = DocumentType.fromName(c.getString(c.getColumnIndexOrThrow("doc_type"))),
            status = DocumentStatus.fromName(c.getString(c.getColumnIndexOrThrow("status"))),
            title = c.getString(c.getColumnIndexOrThrow("title")),
            pdfPath = c.getString(c.getColumnIndexOrThrow("pdf_path")),
            tiffPath = c.getString(c.getColumnIndexOrThrow("tiff_path")),
            amountKurus = c.getLong(c.getColumnIndexOrThrow("amount_kurus")),
            paidKurus = c.getLong(c.getColumnIndexOrThrow("paid_kurus")),
            writtenAmountText = c.getString(c.getColumnIndexOrThrow("written_amount_text")),
            currency = c.getString(c.getColumnIndexOrThrow("currency")),
            issueDate = c.getString(c.getColumnIndexOrThrow("issue_date")),
            dueOrIbrazDate = c.getString(c.getColumnIndexOrThrow("due_or_ibraz_date")),
            placeOfIssue = c.getString(c.getColumnIndexOrThrow("place_of_issue")),
            bankOrCourtName = c.getString(c.getColumnIndexOrThrow("bank_or_court_name")),
            serialOrCaseNo = c.getString(c.getColumnIndexOrThrow("serial_or_case_no")),
            hasDishonorStamp = c.getInt(c.getColumnIndexOrThrow("has_dishonor_stamp")) == 1,
            hasTakasPayment = c.getInt(c.getColumnIndexOrThrow("has_takas_payment")) == 1,
            hasProtest = c.getInt(c.getColumnIndexOrThrow("has_protest")) == 1,
            paymentNote = c.getString(c.getColumnIndexOrThrow("payment_note")),
            autoSummary = c.getString(c.getColumnIndexOrThrow("auto_summary")),
            officeNote = c.getString(c.getColumnIndexOrThrow("office_note")),
            warnings = warnings,
            aiSource = c.getString(c.getColumnIndexOrThrow("ai_source")),
            parties = parties,
            createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
            updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
        )
    }

    companion object {
        private const val DATABASE_NAME = "evraklens.db"
        private const val DATABASE_VERSION = 1
    }
}
