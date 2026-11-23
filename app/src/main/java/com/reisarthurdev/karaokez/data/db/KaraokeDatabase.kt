package com.reisarthurdev.karaokez.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [TrackEntity::class], version = 1, exportSchema = true)
abstract class KaraokeDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao

    companion object {
        fun create(context: Context): KaraokeDatabase =
            Room.databaseBuilder(context, KaraokeDatabase::class.java, "karaokez.db").build()
    }
}
