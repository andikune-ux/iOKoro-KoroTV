package dev.andikune.iokorokorotv.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class QueueItem(val position: Long, val videoId: String, val title: String, val channel: String)

/** Persistent queue, favorites and playback history. */
class KaraokeDatabase(context: Context) : SQLiteOpenHelper(context, "iokoro_koro.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE queue (position INTEGER PRIMARY KEY AUTOINCREMENT, video_id TEXT NOT NULL, title TEXT NOT NULL, channel TEXT NOT NULL)")
        db.execSQL("CREATE TABLE favorites (video_id TEXT PRIMARY KEY, title TEXT NOT NULL, channel TEXT NOT NULL)")
        db.execSQL("CREATE TABLE history (video_id TEXT PRIMARY KEY, title TEXT NOT NULL, channel TEXT NOT NULL, played_at INTEGER NOT NULL, play_count INTEGER NOT NULL DEFAULT 1)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("CREATE TABLE IF NOT EXISTS history (video_id TEXT PRIMARY KEY, title TEXT NOT NULL, channel TEXT NOT NULL, played_at INTEGER NOT NULL, play_count INTEGER NOT NULL DEFAULT 1)")
        }
    }

    fun addToQueue(videoId: String, title: String, channel: String) {
        val values = ContentValues().apply { put("video_id", videoId); put("title", title); put("channel", channel) }
        writableDatabase.insert("queue", null, values)
    }

    fun getQueue(): List<QueueItem> = readItems("queue", "position ASC")
    fun getFavorites(): List<QueueItem> = readItems("favorites", "title COLLATE NOCASE ASC")
    fun getHistory(): List<QueueItem> = readItems("history", "played_at DESC")

    private fun readItems(table: String, order: String): List<QueueItem> {
        val result = ArrayList<QueueItem>()
        val cursor = readableDatabase.query(table, arrayOf(if (table == "queue") "position" else "rowid", "video_id", "title", "channel"), null, null, null, null, order)
        try {
            while (cursor.moveToNext()) result.add(QueueItem(cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getString(3)))
        } finally { cursor.close() }
        return result
    }

    fun removeFromQueue(position: Long) { writableDatabase.delete("queue", "position=?", arrayOf(position.toString())) }
    fun clearQueue() { writableDatabase.delete("queue", null, null) }

    fun addFavorite(videoId: String, title: String, channel: String) {
        val values = ContentValues().apply { put("video_id", videoId); put("title", title); put("channel", channel) }
        writableDatabase.insertWithOnConflict("favorites", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun removeFavorite(videoId: String) { writableDatabase.delete("favorites", "video_id=?", arrayOf(videoId)) }
    fun isFavorite(videoId: String): Boolean {
        val cursor = readableDatabase.query("favorites", arrayOf("video_id"), "video_id=?", arrayOf(videoId), null, null, null)
        return try { cursor.moveToFirst() } finally { cursor.close() }
    }

    fun recordPlayback(videoId: String, title: String, channel: String) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("video_id", videoId); put("title", title); put("channel", channel); put("played_at", now)
        }
        val existing = db.query("history", arrayOf("play_count"), "video_id=?", arrayOf(videoId), null, null, null)
        val count = try { if (existing.moveToFirst()) existing.getInt(0) + 1 else 1 } finally { existing.close() }
        values.put("play_count", count)
        db.insertWithOnConflict("history", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun clearHistory() { writableDatabase.delete("history", null, null) }
}
