package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WaiterDao {
  @Query("SELECT * FROM staff ORDER BY role ASC, name ASC")
  fun observeStaff(): Flow<List<StaffEntity>>

  @Query("SELECT * FROM staff")
  suspend fun getAllStaffOnce(): List<StaffEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertStaff(staff: List<StaffEntity>)

  @Query("DELETE FROM staff")
  suspend fun deleteAllStaff()

  @Query("SELECT * FROM restaurant_tables ORDER BY tableNumber ASC, tableNumberLabel ASC")
  fun observeTables(): Flow<List<RestaurantTableEntity>>

  @Query("SELECT * FROM restaurant_tables WHERE id = :tableId LIMIT 1")
  suspend fun getTableById(tableId: String): RestaurantTableEntity?

  @Query("SELECT * FROM restaurant_tables WHERE restaurantId = :restaurantId AND id = :tableId LIMIT 1")
  suspend fun getTableByIdForRestaurant(restaurantId: String, tableId: String): RestaurantTableEntity?

  @Query("SELECT * FROM restaurant_tables WHERE restaurantId = :restaurantId ORDER BY tableNumber ASC, tableNumberLabel ASC")
  suspend fun getTablesForRestaurant(restaurantId: String): List<RestaurantTableEntity>

  @Query("SELECT * FROM restaurant_tables ORDER BY tableNumber ASC, tableNumberLabel ASC")
  suspend fun getAllTablesOnce(): List<RestaurantTableEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertTable(table: RestaurantTableEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertTables(tables: List<RestaurantTableEntity>)

  @Query("DELETE FROM restaurant_tables WHERE restaurantId = :restaurantId")
  suspend fun deleteTablesForRestaurant(restaurantId: String)

  @Query("DELETE FROM restaurant_tables")
  suspend fun deleteAllTables()

  @Query("SELECT * FROM menu_items ORDER BY isFavorite DESC, category ASC, nameEn ASC")
  fun observeMenuItems(): Flow<List<MenuItemEntity>>

  @Query("SELECT * FROM menu_items WHERE id = :id LIMIT 1")
  suspend fun getMenuItemById(id: String): MenuItemEntity?

  @Query("SELECT * FROM menu_items WHERE restaurantId = :restaurantId")
  suspend fun getMenuItemsForRestaurant(restaurantId: String): List<MenuItemEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertMenuItem(item: MenuItemEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertMenuItems(items: List<MenuItemEntity>)

  @Query("DELETE FROM menu_items WHERE restaurantId = :restaurantId")
  suspend fun deleteMenuItemsForRestaurant(restaurantId: String)

  @Query("DELETE FROM menu_items")
  suspend fun deleteAllMenuItems()

  @Query("SELECT * FROM menu_modifiers ORDER BY nameEn ASC")
  fun observeModifiers(): Flow<List<MenuModifierEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertModifier(modifier: MenuModifierEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertModifiers(modifiers: List<MenuModifierEntity>)

  @Query("DELETE FROM menu_modifiers WHERE restaurantId = :restaurantId")
  suspend fun deleteModifiersForRestaurant(restaurantId: String)

  @Query("DELETE FROM menu_modifiers")
  suspend fun deleteAllModifiers()

  @Query("SELECT * FROM order_lines ORDER BY createdAtMillis ASC")
  fun observeAllOrderLines(): Flow<List<OrderLineEntity>>

  @Query("SELECT * FROM order_lines WHERE tableId = :tableId ORDER BY createdAtMillis ASC")
  suspend fun getOrderLinesForTable(tableId: String): List<OrderLineEntity>

  @Query("SELECT * FROM order_lines WHERE id = :id LIMIT 1")
  suspend fun getOrderLineById(id: String): OrderLineEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertOrderLine(line: OrderLineEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertOrderLines(lines: List<OrderLineEntity>)

  @Query("DELETE FROM order_lines WHERE restaurantId = :restaurantId")
  suspend fun deleteOrderLinesForRestaurant(restaurantId: String)

  @Query("DELETE FROM order_lines")
  suspend fun deleteAllOrderLines()

  @Query("SELECT * FROM qr_orders ORDER BY createdAtMillis DESC")
  fun observeQrOrders(): Flow<List<QrOrderEntity>>

  @Query("SELECT * FROM qr_orders WHERE id = :id LIMIT 1")
  suspend fun getQrOrderById(id: String): QrOrderEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertQrOrder(order: QrOrderEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertQrOrders(orders: List<QrOrderEntity>)

  @Query("DELETE FROM qr_orders WHERE restaurantId = :restaurantId")
  suspend fun deleteQrOrdersForRestaurant(restaurantId: String)

  @Query("DELETE FROM qr_orders")
  suspend fun deleteAllQrOrders()

  @Query("SELECT * FROM service_alerts ORDER BY resolvedAtMillis IS NOT NULL ASC, createdAtMillis DESC")
  fun observeAlerts(): Flow<List<ServiceAlertEntity>>

  @Query("SELECT * FROM service_alerts WHERE restaurantId = :restaurantId AND resolvedAtMillis IS NULL")
  suspend fun getActiveAlertsForRestaurant(restaurantId: String): List<ServiceAlertEntity>

  @Query("SELECT * FROM service_alerts WHERE id = :id LIMIT 1")
  suspend fun getAlertById(id: String): ServiceAlertEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAlert(alert: ServiceAlertEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAlerts(alerts: List<ServiceAlertEntity>)

  @Query("DELETE FROM service_alerts WHERE restaurantId = :restaurantId")
  suspend fun deleteAlertsForRestaurant(restaurantId: String)

  @Query("DELETE FROM service_alerts")
  suspend fun deleteAllAlerts()

  @Query("SELECT * FROM cancellation_logs ORDER BY createdAtMillis DESC")
  fun observeCancellationLogs(): Flow<List<CancellationLogEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertCancellationLogs(logs: List<CancellationLogEntity>)

  @Query("DELETE FROM cancellation_logs WHERE restaurantId = :restaurantId")
  suspend fun deleteCancellationLogsForRestaurant(restaurantId: String)

  @Query("DELETE FROM cancellation_logs")
  suspend fun deleteAllCancellationLogs()

  @Query("SELECT * FROM bill_settlements ORDER BY settledAtMillis DESC")
  fun observeBillSettlements(): Flow<List<BillSettlementEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertBillSettlements(settlements: List<BillSettlementEntity>)

  @Query("DELETE FROM bill_settlements WHERE restaurantId = :restaurantId")
  suspend fun deleteBillSettlementsForRestaurant(restaurantId: String)

  @Query("DELETE FROM bill_settlements")
  suspend fun deleteAllBillSettlements()

  @Query("SELECT * FROM sync_logs WHERE synced = 0 ORDER BY createdAtMillis ASC")
  suspend fun getPendingSyncLogs(): List<SyncLogEntity>

  @Insert(onConflict = OnConflictStrategy.IGNORE)
  suspend fun insertSyncLog(log: SyncLogEntity)

  @Query("DELETE FROM sync_logs")
  suspend fun deleteAllSyncLogs()

  @Query("SELECT * FROM restaurants ORDER BY name ASC")
  fun observeRestaurants(): Flow<List<RestaurantEntity>>

  @Query("SELECT * FROM restaurants WHERE id = :id LIMIT 1")
  suspend fun getRestaurantById(id: String): RestaurantEntity?

  @Query("SELECT * FROM restaurants")
  suspend fun getAllRestaurantsOnce(): List<RestaurantEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertRestaurant(restaurant: RestaurantEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertRestaurants(restaurants: List<RestaurantEntity>)

  @Query("DELETE FROM restaurants WHERE id = :restaurantId")
  suspend fun deleteRestaurantById(restaurantId: String)

  @Query("DELETE FROM restaurants")
  suspend fun deleteAllRestaurants()

  @Query("SELECT * FROM waiter_memberships")
  fun observeMemberships(): Flow<List<WaiterMembershipEntity>>

  @Query("SELECT * FROM waiter_memberships")
  suspend fun getAllMembershipsOnce(): List<WaiterMembershipEntity>

  @Query("SELECT * FROM waiter_memberships WHERE restaurantId = :restaurantId AND staffId = :staffId LIMIT 1")
  suspend fun getMembership(restaurantId: String, staffId: String): WaiterMembershipEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertMembership(membership: WaiterMembershipEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertMemberships(memberships: List<WaiterMembershipEntity>)

  @Query("DELETE FROM waiter_memberships WHERE restaurantId = :restaurantId")
  suspend fun deleteMembershipsForRestaurant(restaurantId: String)

  @Query("DELETE FROM waiter_memberships")
  suspend fun deleteAllMemberships()

  @Query("SELECT * FROM restaurant_tables WHERE confirmedMenuPath IS NOT NULL")
  suspend fun getTablesWithConfirmedMenuPath(): List<RestaurantTableEntity>

  @Query("SELECT * FROM enrolled_devices ORDER BY enrolledAtMillis DESC")
  fun observeEnrolledDevices(): Flow<List<EnrolledDeviceEntity>>

  @Query("SELECT * FROM enrolled_devices WHERE deviceKeyId = :deviceKeyId LIMIT 1")
  suspend fun getEnrolledDevice(deviceKeyId: String): EnrolledDeviceEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertEnrolledDevice(device: EnrolledDeviceEntity)

  @Query("DELETE FROM enrolled_devices WHERE restaurantId = :restaurantId")
  suspend fun deleteEnrolledDevicesForRestaurant(restaurantId: String)

  @Query("DELETE FROM enrolled_devices")
  suspend fun deleteAllEnrolledDevices()

  @Query("SELECT * FROM redeemed_approval_proofs WHERE idempotencyKey = :key LIMIT 1")
  suspend fun getRedeemedProofByIdempotencyKey(key: String): RedeemedApprovalProofEntity?

  @Insert(onConflict = OnConflictStrategy.IGNORE)
  suspend fun insertRedeemedProofIfUnused(proof: RedeemedApprovalProofEntity): Long

  @Query("DELETE FROM redeemed_approval_proofs WHERE restaurantId = :restaurantId")
  suspend fun deleteRedeemedProofsForRestaurant(restaurantId: String)

  @Query("DELETE FROM redeemed_approval_proofs")
  suspend fun deleteAllRedeemedProofs()
}
