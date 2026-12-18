/*
 * Copyright (C) 2026 NekoFiles contributors
 *
 * This file is part of NekoFiles (based on Amaze File Manager).
 *
 * NekoFiles is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.amaze.filemanager.searchindex

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SearchRootEntity::class, IndexedEntryEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class SearchIndexDatabase : RoomDatabase() {
    abstract fun searchIndexDao(): SearchIndexDao

    companion object {
        const val DATABASE_NAME = "search_index.db"

        @Volatile private var instance: SearchIndexDatabase? = null

        @JvmStatic
        fun get(context: Context): SearchIndexDatabase {
            return instance
                ?: synchronized(this) {
                    instance
                        ?: Room.databaseBuilder(
                            context.applicationContext,
                            SearchIndexDatabase::class.java,
                            DATABASE_NAME,
                        )
                            .fallbackToDestructiveMigration()
                            .build()
                            .also { instance = it }
                }
        }
    }
}
