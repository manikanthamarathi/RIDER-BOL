package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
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

    @Transaction
    @Query("SELECT * FROM order_records ORDER BY createdAt DESC LIMIT 100")
    fun observeOrdersWithDetails(): Flow<List<OrderWithFullDetails>>

    @Transaction
    @Query("SELECT * FROM order_records WHERE status IN ('INCOMING', 'ACCEPTED', 'PICKED_UP') ORDER BY createdAt DESC LIMIT 1")
    fun observeActiveOrderWithDetails(): Flow<OrderWithFullDetails?>

    @Transaction
    @Query("SELECT * FROM order_records WHERE id = :orderId LIMIT 1")
    suspend fun getOrderWithDetailsById(orderId: Long): OrderWithFullDetails?

    @Query("SELECT * FROM order_records WHERE id = :orderId LIMIT 1")
    suspend fun getOrderById(orderId: Long): OrderRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrder(order: OrderRecordEntity): Long

    @Update
    suspend fun updateOrder(order: OrderRecordEntity)

    @Query("UPDATE order_records SET status = :status, completedAt = :completedAt WHERE id = :id")
    suspend fun updateOrderStatus(id: Long, status: String, completedAt: Long?)

    @Query("UPDATE order_records SET customerLastMessage = :message WHERE id = :id")
    suspend fun updateCustomerMessage(id: Long, message: String)
}

@Dao
interface DeliveryOrderDetailsDao {
    @Query("SELECT * FROM delivery_order_details WHERE orderId = :orderId LIMIT 1")
    fun observeDetailsForOrder(orderId: Long): Flow<DeliveryOrderDetailsEntity?>

    @Query("SELECT * FROM delivery_order_details WHERE orderId = :orderId LIMIT 1")
    suspend fun getDetailsForOrder(orderId: Long): DeliveryOrderDetailsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDetails(details: DeliveryOrderDetailsEntity): Long

    @Query("DELETE FROM delivery_order_details WHERE orderId = :orderId")
    suspend fun deleteForOrder(orderId: Long)
}

@Dao
interface DeliveryCustomerInfoDao {
    @Query("SELECT * FROM delivery_customer_info WHERE orderId = :orderId LIMIT 1")
    fun observeCustomerInfoForOrder(orderId: Long): Flow<DeliveryCustomerInfoEntity?>

    @Query("SELECT * FROM delivery_customer_info WHERE orderId = :orderId LIMIT 1")
    suspend fun getCustomerInfoForOrder(orderId: Long): DeliveryCustomerInfoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomerInfo(info: DeliveryCustomerInfoEntity): Long

    @Query("UPDATE delivery_customer_info SET lastCustomerMessage = :message, updatedAt = :updatedAt WHERE orderId = :orderId")
    suspend fun updateLastCustomerMessage(orderId: Long, message: String, updatedAt: Long)
}

@Dao
interface DeliveryStatusHistoryDao {
    @Query("SELECT * FROM delivery_status_history WHERE orderId = :orderId ORDER BY recordedAt ASC")
    fun observeStatusHistory(orderId: Long): Flow<List<DeliveryStatusHistoryEntity>>

    @Query("SELECT * FROM delivery_status_history WHERE syncedToCloud = 0 ORDER BY recordedAt ASC")
    suspend fun getUnsyncedStatusEntries(): List<DeliveryStatusHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStatusEntry(entry: DeliveryStatusHistoryEntity): Long

    @Query("UPDATE delivery_status_history SET syncedToCloud = 1 WHERE statusEntryId = :entryId")
    suspend fun markEntrySynced(entryId: Long)
}
