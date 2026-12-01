package com.yolibro.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Add a migration for every schema change (as in yoreader). */
@Database(entities = [Book::class], version = 3, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun books(): BookDao

    companion object {
        /** 2: one bookmark per book. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN bookmarkChapter INTEGER")
                db.execSQL("ALTER TABLE books ADD COLUMN bookmarkParagraph INTEGER")
            }
        }

        /** 3: the book's file on a Kobo, when linked. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN koboPath TEXT")
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "yolibro.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
