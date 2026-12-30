package com.zzonotif.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.zzonotif.core.RelayEvent

class QueuedItem(val id: Long, val event: RelayEvent, val attempts: Int)

/**
 * Bounded offline queue: max 100 items, entries older than 24h are auto-purged.
 */
object QueueStore {

    private const val DB_NAME = "relay_queue.db"
    private const val DB_VERSION = 1
    private const val MAX_ITEMS = 100
    private const val TTL_MS = 24 * 60 * 60 * 1000L

    private val lock = Any()

    @Volatile
    private var helper: Helper? = null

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
                    "fallback INTEGER NOT NULL DEFAULT 0, " +
                    "created INTEGER NOT NULL, " +
                    "attempts INTEGER NOT NULL DEFAULT 0)"
            )
            db.execSQL("CREATE INDEX idx_queue_created ON queue(created)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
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
            put("app_name", event.appName)
            put("title", event.title)
            put("body", event.text)
            put("otp", event.otp)
            put("ts", event.timestamp)
            put("fallback", if (event.fallback) 1 else 0)
            put("created", now)
            put("attempts", 0)
        }
        val id = d.insert("queue", null, cv)
        d.delete("queue", "created < ?", arrayOf((now - TTL_MS).toString()))
        d.execSQL(
            "DELETE FROM queue WHERE id NOT IN " +
                "(SELECT id FROM queue ORDER BY id DESC LIMIT $MAX_ITEMS)"
        )
        id
    }

    fun all(context: Context): List<QueuedItem> = synchronized(lock) {
        val d = db(context)
        val now = System.currentTimeMillis()
        d.delete("queue", "created < ?", arrayOf((now - TTL_MS).toString()))
        val out = ArrayList<QueuedItem>()
        d.rawQuery(
            "SELECT id, source, app_name, title, body, otp, ts, fallback, attempts " +
                "FROM queue ORDER BY id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val otp = if (c.isNull(5)) null else c.getString(5)
                val event = RelayEvent(
                    source = c.getString(1),
                    appName = c.getString(2),
                    title = c.getString(3),
                    text = c.getString(4),
                    otp = otp,
                    timestamp = c.getLong(6),
                    fallback = c.getInt(7) == 1
                )
                out.add(QueuedItem(c.getLong(0), event, c.getInt(8)))
            }
        }
        out
    }

    fun remove(context: Context, id: Long) {
        synchronized(lock) {
            db(context).delete("queue", "id = ?", arrayOf(id.toString()))
        }
    }

    fun fail(context: Context, id: Long) {
        synchronized(lock) {
            db(context).execSQL(
                "UPDATE queue SET attempts = attempts + 1 WHERE id = ?",
                arrayOf<Any>(id)
            )
        }
    }

    fun count(context: Context): Int = synchronized(lock) {
        db(context).rawQuery("SELECT COUNT(*) FROM queue", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            db(context).delete("queue", null, null)
        }
    }
}
