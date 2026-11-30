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
        OrderRecordEntity::class,
        DeliveryOrderDetailsEntity::class,
        DeliveryCustomerInfoEntity::class,
        DeliveryStatusHistoryEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class RiderDatabase : RoomDatabase() {
    abstract fun profileDao(): RiderProfileDao
    abstract fun inspectorLogDao(): InspectorLogDao
    abstract fun orderRecordDao(): OrderRecordDao
    abstract fun orderDetailsDao(): DeliveryOrderDetailsDao
    abstract fun customerInfoDao(): DeliveryCustomerInfoDao
    abstract fun deliveryStatusHistoryDao(): DeliveryStatusHistoryDao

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

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN voiceMatchEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN roadNoiseSuppressionLevel INTEGER NOT NULL DEFAULT 2")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN calibratedVoiceFloorRms REAL NOT NULL DEFAULT 460.0")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN calibratedVoiceZcrMin REAL NOT NULL DEFAULT 0.03")
                db.execSQL("ALTER TABLE rider_profile ADD COLUMN calibratedVoiceZcrMax REAL NOT NULL DEFAULT 0.34")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `delivery_order_details` (
                        `detailId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `orderId` INTEGER NOT NULL,
                        `externalOrderRef` TEXT NOT NULL,
                        `storeName` TEXT NOT NULL,
                        `storePickupAddress` TEXT NOT NULL,
                        `storeLandmark` TEXT NOT NULL,
                        `itemSummary` TEXT NOT NULL,
                        `itemCount` INTEGER NOT NULL,
                        `isCashOnDelivery` INTEGER NOT NULL,
                        `codAmountInr` REAL NOT NULL,
                        `pickupDistanceKm` REAL NOT NULL,
                        `dropDistanceKm` REAL NOT NULL,
                        `isSlideToAccept` INTEGER NOT NULL,
                        `acceptButtonLabel` TEXT NOT NULL,
                        `aiConfidence` REAL NOT NULL,
                        `offlineNotes` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`orderId`) REFERENCES `order_records`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_delivery_order_details_orderId` ON `delivery_order_details` (`orderId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `delivery_customer_info` (
                        `customerInfoId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `orderId` INTEGER NOT NULL,
                        `maskedCustomerAlias` TEXT NOT NULL,
                        `dropLocality` TEXT NOT NULL,
                        `dropLandmark` TEXT NOT NULL,
                        `dropInstructions` TEXT NOT NULL,
                        `preferredLanguage` TEXT NOT NULL,
                        `hasMaskedCallSupport` INTEGER NOT NULL,
                        `lastCustomerMessage` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`orderId`) REFERENCES `order_records`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_delivery_customer_info_orderId` ON `delivery_customer_info` (`orderId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `delivery_status_history` (
                        `statusEntryId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `orderId` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `screenType` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `latitude` REAL NOT NULL,
                        `longitude` REAL NOT NULL,
                        `syncedToCloud` INTEGER NOT NULL,
                        `recordedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`orderId`) REFERENCES `order_records`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_delivery_status_history_orderId` ON `delivery_status_history` (`orderId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_delivery_status_history_recordedAt` ON `delivery_status_history` (`recordedAt`)")
            }
        }

        fun getInstance(context: Context): RiderDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RiderDatabase::class.java,
                    "rider_bol_local.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
