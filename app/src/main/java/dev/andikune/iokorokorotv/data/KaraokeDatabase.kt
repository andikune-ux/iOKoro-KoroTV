package dev.andikune.iokorokorotv.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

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

    fun addFavorite(videoId: String, title: String, channel: String) {
        val values = ContentValues().apply {
            put("video_id", videoId); put("title", title); put("channel", channel)
        }
        writableDatabase.insertWithOnConflict("favorites", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeFavorite(videoId: String) {
        writableDatabase.delete("favorites", "video_id=?", arrayOf(videoId))
    }
}
