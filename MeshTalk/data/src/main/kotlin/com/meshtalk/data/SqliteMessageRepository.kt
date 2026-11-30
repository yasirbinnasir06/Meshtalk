package com.meshtalk.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.meshtalk.domain.model.ConversationSummary
import com.meshtalk.domain.model.DeliveryStatus
import com.meshtalk.domain.model.Message
import com.meshtalk.domain.repository.MessageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Local SQLite message store (plain Android SQLite, no extra dependencies). Excluded from backups. */
class SqliteMessageRepository(context: Context) : MessageRepository {

    private val helper = object : SQLiteOpenHelper(context.applicationContext, "meshtalk_messages.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE messages (" +
                    "id TEXT PRIMARY KEY, contact_id TEXT NOT NULL, sender_id TEXT NOT NULL, " +
                    "body TEXT NOT NULL, ts INTEGER NOT NULL, status TEXT NOT NULL, unread INTEGER NOT NULL DEFAULT 0)",
            )
            db.execSQL("CREATE INDEX idx_messages_contact_ts ON messages(contact_id, ts)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    /** Bumped after every write; every observer re-queries when it changes. */
    private val version = MutableStateFlow(0)

    private fun <T> observe(query: () -> T): Flow<T> = version.map { query() }.flowOn(Dispatchers.IO)

    override fun messages(contactId: String): Flow<List<Message>> = observe {
        helper.readableDatabase.rawQuery(
            "SELECT * FROM messages WHERE contact_id = ? ORDER BY ts ASC",
            arrayOf(contactId),
        ).use { c -> c.readMessages() }
    }

    override fun summaries(): Flow<List<ConversationSummary>> = observe {
        val db = helper.readableDatabase
        val unread = mutableMapOf<String, Int>()
        db.rawQuery("SELECT contact_id, COUNT(*) FROM messages WHERE unread = 1 GROUP BY contact_id", null).use { c ->
            while (c.moveToNext()) unread[c.getString(0)] = c.getInt(1)
        }
        db.rawQuery(
            "SELECT m.* FROM messages m " +
                "WHERE m.ts = (SELECT MAX(ts) FROM messages WHERE contact_id = m.contact_id) " +
                "GROUP BY m.contact_id",
            null,
        ).use { c -> c.readMessages() }
            .map { ConversationSummary(it.conversationId, it, unread[it.conversationId] ?: 0) }
    }

    override suspend fun insert(message: Message, unread: Boolean): Boolean = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put("id", message.id)
            put("contact_id", message.conversationId)
            put("sender_id", message.senderId)
            put("body", message.text)
            put("ts", message.timestampMillis)
            put("status", message.status.name)
            put("unread", if (unread) 1 else 0)
        }
        val row = helper.writableDatabase.insertWithOnConflict("messages", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        if (row != -1L) version.update { it + 1 }
        row != -1L
    }

    override suspend fun updateStatus(id: String, status: DeliveryStatus) {
        withContext(Dispatchers.IO) {
            helper.writableDatabase.execSQL(
                "UPDATE messages SET status = ? WHERE id = ? AND status != 'DELIVERED'",
                arrayOf(status.name, id),
            )
            version.update { it + 1 }
        }
    }

    override suspend fun pendingOutgoing(): List<Message> = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT * FROM messages WHERE status = 'PENDING' AND sender_id != contact_id ORDER BY ts ASC",
            null,
        ).use { c -> c.readMessages() }
    }

    override suspend fun markRead(contactId: String) {
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply { put("unread", 0) }
            val changed = helper.writableDatabase.update("messages", values, "contact_id = ? AND unread = 1", arrayOf(contactId))
            if (changed > 0) version.update { it + 1 }
        }
    }

    override suspend fun deleteAll() {
        withContext(Dispatchers.IO) {
            helper.writableDatabase.delete("messages", null, null)
            version.update { it + 1 }
        }
    }

    private fun Cursor.readMessages(): List<Message> {
        val out = mutableListOf<Message>()
        val id = getColumnIndexOrThrow("id")
        val contact = getColumnIndexOrThrow("contact_id")
        val sender = getColumnIndexOrThrow("sender_id")
        val body = getColumnIndexOrThrow("body")
        val ts = getColumnIndexOrThrow("ts")
        val status = getColumnIndexOrThrow("status")
        while (moveToNext()) {
            out.add(
                Message(
                    id = getString(id),
                    conversationId = getString(contact),
                    senderId = getString(sender),
                    text = getString(body),
                    timestampMillis = getLong(ts),
                    status = DeliveryStatus.entries.firstOrNull { it.name == getString(status) } ?: DeliveryStatus.PENDING,
                ),
            )
        }
        return out
    }
}
