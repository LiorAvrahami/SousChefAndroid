package com.lioravrahami.souschef.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.DeleteColumn
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec

/**
 * The on-device database. Every schema version is exported to app/schemas and every change ships with a
 * migration. There is deliberately NO destructive fallback: losing the cook's recipes is never acceptable.
 */
@Database(
    entities = [
        RecipeRow::class, VersionRow::class, TrialRow::class, LabNoteRow::class, IngredientRow::class, ErrandRow::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2, spec = AppDatabase.From1To2::class)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): KitchenDao

    /** Timers left the database: they now live where they can be read right after a reboot. */
    @DeleteColumn.Entries(
        DeleteColumn(tableName = "trials", columnName = "timerStepIndex"),
        DeleteColumn(tableName = "trials", columnName = "timerEndAt"),
        DeleteColumn(tableName = "trials", columnName = "timerStartedAt"),
    )
    class From1To2 : AutoMigrationSpec

    companion object {
        const val NAME = "souschef.db"

        fun build(context: Context, name: String = NAME): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                // One single file, so that Android's backup always copies a consistent database.
                .setJournalMode(JournalMode.TRUNCATE)
                .build()
    }
}
