package com.zzonotif.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.zzonotif.core.RelayEvent

class QueuedItem(val id: Long, val event: RelayEvent, val attempts: Int)

/**
 * Bounded offline queue: max 100 items, entries older than 24h are auto-purged.
 * Message bodies/titles/OTPs are AES-GCM encrypted at rest (see [QueueCrypto]);
 * only routing metadata (source, timestamps, attempts) is plaintext.
 *
 * `next_attempt` implements per-item retry timing: 429 `retry_after` and
 * permanent failures (bad token) park the item instead of letting every
 * worker run hammer the API with it. A forced flush (Save/boot) ignores it.
 */
object QueueStore {

    private const val DB_NAME = "relay_queue.db"
    private const val DB_VERSION = 3
    private const val MAX_ITEMS = 100
    private const val TTL_MS = 24 * 60 * 60 * 1000L

    private val lock = Any()

    @Volatile
    private var helper: Helper? = null

    /** Approximate in-memory count so the UI header never queries SQLite on the main thread. */
    @Volatile
    private var cachedCount: Int? = null

    private class Helper(context: Context) :
        SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE queue (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "source TEXT NOT NULL, " +
                    "app_name TEXT NOT NULL, " +
                    "title TEXT NOT NULL, " +
                    "body TEXT NOT NULL, " +
                    "otp TEXT, " +
                    "ts INTEGER NOT NULL, " +
                    "created INTEGER NOT NULL, " +
                    "attempts INTEGER NOT NULL DEFAULT 0, " +
                    "next_attempt INTEGER NOT NULL DEFAULT 0)"
            )
            db.execSQL("CREATE INDEX idx_queue_created ON queue(created)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // Preserve queued messages across upgrades instead of dropping them.
            if (oldVersion < 3) {
                try {
                    db.execSQL(
                        "ALTER TABLE queue ADD COLUMN next_attempt INTEGER NOT NULL DEFAULT 0"
                    )
                    return
                } catch (_: Exception) {
                    // Unknown old schema: fall through to a clean recreate.
                }
            }
            db.execSQL("DROP TABLE IF EXISTS queue")
            onCreate(db)
        }
    }

    private fun db(context: Context): SQLiteDatabase {
        var h = helper
        if (h == null) {
            synchronized(lock) {
                h = helper ?: Helper(context).also { helper = it }
            }
        }
        return h!!.writableDatabase
    }

    fun add(context: Context, event: RelayEvent): Long = synchronized(lock) {
        val d = db(context)
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("source", event.source)
            put("app_name", QueueCrypto.encrypt(event.appName))
            put("title", QueueCrypto.encrypt(event.title))
            put("body", QueueCrypto.encrypt(event.text))
            put("otp", event.otp?.let { QueueCrypto.encrypt(it) })
            put("ts", event.timestamp)
            put("created", now)
            put("attempts", 0)
            put("next_attempt", 0L)
        }
        d.beginTransaction()
        try {
            val id = d.insert("queue", null, cv)
            d.delete("queue", "created < ?", arrayOf((now - TTL_MS).toString()))
            d.execSQL(
                "DELETE FROM queue WHERE id NOT IN " +
                    "(SELECT id FROM queue ORDER BY id DESC LIMIT $MAX_ITEMS)"
            )
            d.setTransactionSuccessful()
            cachedCount?.let { cachedCount = minOf(MAX_ITEMS, it + 1) }
            id
        } finally {
            d.endTransaction()
        }
    }

    /**
     * Due items, oldest first, at most [limit] (the worker must not load the
     * whole queue or run unboundedly). [force] ignores per-item retry timing.
     */
    fun all(context: Context, limit: Int = 20, force: Boolean = false): List<QueuedItem> =
        synchronized(lock) {
            val d = db(context)
            val now = System.currentTimeMillis()
            d.delete("queue", "created < ?", arrayOf((now - TTL_MS).toString()))
            val where = if (force) "" else "WHERE next_attempt <= $now "
            val out = ArrayList<QueuedItem>()
            d.rawQuery(
                "SELECT id, source, app_name, title, body, otp, ts, attempts " +
                    "FROM queue $where ORDER BY id ASC LIMIT ${limit.coerceIn(1, MAX_ITEMS)}",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val otp = if (c.isNull(5)) null else QueueCrypto.decrypt(c.getString(5))
                    val event = RelayEvent(
                        source = c.getString(1).orEmpty(),
                        appName = QueueCrypto.decrypt(c.getString(2)),
                        title = QueueCrypto.decrypt(c.getString(3)),
                        text = QueueCrypto.decrypt(c.getString(4)),
                        otp = otp?.ifBlank { null },
                        timestamp = c.getLong(6)
                    )
                    out.add(QueuedItem(c.getLong(0), event, c.getInt(7)))
                }
            }
            out
        }

    fun remove(context: Context, id: Long) {
        synchronized(lock) {
            if (db(context).delete("queue", "id = ?", arrayOf(id.toString())) > 0) {
                cachedCount?.let { cachedCount = maxOf(0, it - 1) }
            }
        }
    }

    /** Records a failed attempt; [retryAfterMs] parks the item until then. */
    fun fail(context: Context, id: Long, retryAfterMs: Long = 0L) {
        synchronized(lock) {
            db(context).execSQL(
                "UPDATE queue SET attempts = attempts + 1, next_attempt = ? WHERE id = ?",
                arrayOf<Any>(System.currentTimeMillis() + retryAfterMs.coerceAtLeast(0L), id)
            )
        }
    }

    /** Milliseconds until the earliest parked item is due, or null if none is parked. */
    fun earliestParkedDelayMs(context: Context): Long? = synchronized(lock) {
        val now = System.currentTimeMillis()
        db(context).rawQuery(
            "SELECT MIN(next_attempt) FROM queue WHERE next_attempt > ? AND created >= ?",
            arrayOf(now.toString(), (now - TTL_MS).toString())
        ).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) {
                (c.getLong(0) - now).coerceAtLeast(0L)
            } else {
                null
            }
        }
    }

    fun count(context: Context): Int = synchronized(lock) {
        val cutoff = System.currentTimeMillis() - TTL_MS
        val n = db(context).rawQuery(
            "SELECT COUNT(*) FROM queue WHERE created >= ?",
            arrayOf(cutoff.toString())
        ).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        cachedCount = n
        n
    }

    /** Main-thread-safe count: cached value if known, otherwise a real query. */
    fun countCached(context: Context): Int = cachedCount ?: count(context)

    fun clear(context: Context) {
        synchronized(lock) {
            db(context).delete("queue", null, null)
            cachedCount = 0
        }
    }
}
