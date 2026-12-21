package com.taskpulse.timer.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

@Database(
    entities = [
        TimerEntity::class,
        RequirementEntity::class,
        AutomationRuleEntity::class,
        ChangeLogEntity::class,
        FeedbackEntity::class,
        WidgetConfigEntity::class,
    ],
    version = AppDatabase.VERSION,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun timerDao(): TimerDao
    abstract fun ruleDao(): RuleDao
    abstract fun logDao(): ChangeLogDao
    abstract fun feedbackDao(): FeedbackDao
    abstract fun widgetDao(): WidgetConfigDao

    companion object {
        const val VERSION = 1
        const val NAME = "taskpulse.db"

        /**
         * Every schema change bumps [VERSION] and appends a Migration here. Exported schemas live in
         * app/schemas/ so migrations can be verified with MigrationTestHelper. Never use
         * fallbackToDestructiveMigration: timers, rules and feedback are user data.
         */
        val MIGRATIONS: Array<Migration> = arrayOf()

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
