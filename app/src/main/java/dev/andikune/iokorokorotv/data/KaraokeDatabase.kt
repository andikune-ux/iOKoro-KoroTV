package dev.andikune.iokorokorotv.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class QueueItem(val position: Long, val videoId: String, val title: String, val channel: String)

/** Persistent queue and favorites storage, compatible with legacy Android SQLite. */
class KaraokeDatabase(context: Context) : SQLiteOpenHelper(context, "iokoro_koro.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE queue (position INTEGER PRIMARY KEY AUTOINCREMENT, video_id TEXT NOT NULL, title TEXT NOT NULL, channel TEXT NOT NULL)")
        db.execSQL("CREATE TABLE favorites (video_id TEXT PRIMARY KEY, title TEXT NOT NULL, channel TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) { }

    fun addToQueue(videoId: String, title: String, channel: String) {
        val values = ContentValues().apply {
            put("video_id", videoId); put("title", title); put("channel", channel)
        }
        writableDatabase.insert("queue", null, values)
    }

    fun getQueue(): List<QueueItem> {
        val result = ArrayList<QueueItem>()
        val cursor = readableDatabase.query("queue", arrayOf("position", "video_id", "title", "channel"), null, null, null, null, "position ASC")
        try {
            while (cursor.moveToNext()) {
                result.add(QueueItem(cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getString(3)))
            }
        } finally {
            cursor.close()
        }
        return result
    }

    fun removeFromQueue(position: Long) {
        writableDatabase.delete("queue", "position=?", arrayOf(position.toString()))
    }

    fun clearQueue() {
        writableDatabase.delete("queue", null, null)
    }

    fun addFavorite(videoId: String, title: String, channel: String) {
        val values = ContentValues().apply {
            put("video_id", videoId); put("title", title); put("channel", channel)
        }
        writableDatabase.insertWithOnConflict("favorites", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeFavorite(videoId: String) {
        writableDatabase.delete("favorites", "video_id=?", arrayOf(videoId))
    }

    fun isFavorite(videoId: String): Boolean {
        val cursor = readableDatabase.query("favorites", arrayOf("video_id"), "video_id=?", arrayOf(videoId), null, null, null)
        return try {
            cursor.moveToFirst()
        } finally {
            cursor.close()
        }
    }
}
