package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RiderProfileEntity::class,
        InspectorLogEntity::class,
        OrderRecordEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class RiderDatabase : RoomDatabase() {
    abstract fun profileDao(): RiderProfileDao
    abstract fun inspectorLogDao(): InspectorLogDao
    abstract fun orderRecordDao(): OrderRecordDao

    companion object {
        @Volatile
        private var INSTANCE: RiderDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN homeLabel TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN homeLat REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN homeLon REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN homeGeofenceEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN geofenceConsentAccepted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN automationConsentAccepted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE order_records ADD COLUMN pickupLat REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE order_records ADD COLUMN pickupLon REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE order_records ADD COLUMN dropLat REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE order_records ADD COLUMN dropLon REAL NOT NULL DEFAULT 0.0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN assistantName TEXT NOT NULL DEFAULT 'Rider Bol'")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN wakeWordEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN odometerKm REAL NOT NULL DEFAULT 12450.0")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN lastServiceOdometerKm REAL NOT NULL DEFAULT 10200.0")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN serviceIntervalKm INTEGER NOT NULL DEFAULT 3000")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN evBatteryHealthPercent INTEGER NOT NULL DEFAULT 96")
            }
        }

        fun getInstance(context: Context): RiderDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RiderDatabase::class.java,
                    "rider_bol_local.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
