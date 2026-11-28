package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RiderProfileDao {
    @Query("SELECT * FROM rider_profile WHERE id = 1")
    fun observeProfile(): Flow<RiderProfileEntity?>

    @Query("SELECT * FROM rider_profile WHERE id = 1")
    suspend fun getProfileOnce(): RiderProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: RiderProfileEntity)
}

@Dao
interface InspectorLogDao {
    @Query("SELECT * FROM inspector_logs ORDER BY timestamp DESC LIMIT 250")
    fun observeLogs(): Flow<List<InspectorLogEntity>>

    @Query("SELECT * FROM inspector_logs ORDER BY timestamp DESC")
    suspend fun getAllLogsOnce(): List<InspectorLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: InspectorLogEntity)

    @Query("DELETE FROM inspector_logs")
    suspend fun clearAllLogs()
}

@Dao
interface OrderRecordDao {
    @Query("SELECT * FROM order_records ORDER BY createdAt DESC LIMIT 100")
    fun observeOrders(): Flow<List<OrderRecordEntity>>

    @Query("SELECT * FROM order_records WHERE status IN ('INCOMING', 'ACCEPTED', 'PICKED_UP') ORDER BY createdAt DESC LIMIT 1")
    fun observeActiveOrder(): Flow<OrderRecordEntity?>

    @Query("SELECT * FROM order_records WHERE createdAt >= :sinceTimestamp ORDER BY createdAt DESC")
    fun observeOrdersSince(sinceTimestamp: Long): Flow<List<OrderRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrder(order: OrderRecordEntity): Long

    @Update
    suspend fun updateOrder(order: OrderRecordEntity)

    @Query("UPDATE order_records SET status = :status, completedAt = :completedAt WHERE id = :id")
    suspend fun updateOrderStatus(id: Long, status: String, completedAt: Long?)

    @Query("UPDATE order_records SET customerLastMessage = :message WHERE id = :id")
    suspend fun updateCustomerMessage(id: Long, message: String)
}
