package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.AlertType
import com.example.data.model.CourseType
import com.example.data.model.DishItemStatus
import com.example.data.model.KitchenCancelStatus
import com.example.data.model.KitchenStation
import com.example.data.model.StaffRole
import com.example.data.model.TableStatus
import java.util.UUID

@Entity(tableName = "restaurants")
data class RestaurantEntity(
  @PrimaryKey val id: String,
  val name: String,
  val slug: String,
  val customerWebDomain: String = "",
  val checkoutApprovalEnabled: Boolean = false,
  val gstEnabled: Boolean = true,
  val serviceChargeEnabled: Boolean = false,
  val serviceChargeBps: Int = 0,
  val supportedActionsCsv: String = ""
) {
  val supportsCheckoutApprovalQr: Boolean
    get() = checkoutApprovalEnabled || "PAY_LATER_TOTP" in supportedActions

  val supportedActions: Set<String>
    get() = supportedActionsCsv
      .split(",")
      .map { it.trim().uppercase() }
      .filter { it.isNotEmpty() }
      .toSet()
}

@Entity(
  tableName = "waiter_memberships",
  indices = [
    Index(value = ["restaurantId", "staffId"]),
    Index(value = ["restaurantId"])
  ]
)
data class WaiterMembershipEntity(
  @PrimaryKey val id: String,
  val restaurantId: String,
  val staffId: String,
  val role: StaffRole,
  val isActive: Boolean = true,
  val canManageStock: Boolean = false,
  val canCancelCooked: Boolean = false,
  val canRotateQrToken: Boolean = false
)

@Entity(
  tableName = "enrolled_devices",
  indices = [Index(value = ["restaurantId", "waiterId"])]
)
data class EnrolledDeviceEntity(
  @PrimaryKey val deviceKeyId: String,
  val restaurantId: String,
  val waiterId: String,
  val publicKeyBase64: String,
  val deviceLabel: String,
  val isRevoked: Boolean = false,
  val enrolledAtMillis: Long = System.currentTimeMillis()
)

@Entity(
  tableName = "redeemed_approval_proofs",
  indices = [Index(value = ["restaurantId", "idempotencyKey"])]
)
data class RedeemedApprovalProofEntity(
  @PrimaryKey val redemptionId: String,
  val restaurantId: String,
  val tableId: String,
  val deviceKeyId: String,
  val idempotencyKey: String,
  val orderId: String,
  val redeemedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "staff")
data class StaffEntity(
  @PrimaryKey val id: String,
  val name: String,
  val role: StaffRole,
  val section: String
)

@Entity(
  tableName = "restaurant_tables",
  primaryKeys = ["restaurantId", "id"],
  indices = [Index(value = ["restaurantId", "tableNumber"])]
)
data class RestaurantTableEntity(
  val id: String,
  val restaurantId: String,
  val tableNumber: Int,
  val section: String,
  val capacity: Int,
  val guestCount: Int,
  val status: TableStatus,
  val ownerWaiterId: String?,
  val ownerWaiterName: String?,
  val seatedAtMillis: Long?,
  val lastStepAtMillis: Long?,
  val activeCourse: CourseType,
  val runningTotalPaise: Long = 0L,
  val currentItemSummary: String = "",
  val mergedIntoTableId: String? = null,
  val posX: Float = -1f,
  val posY: Float = -1f,
  val shape: String = "SQUARE",
  val updatedAtMillis: Long = System.currentTimeMillis(),
  val confirmedMenuPath: String? = null,
  val menuTokenConfirmedAtMillis: Long? = null,
  val tableNumberLabel: String = tableNumber.toString(),
  val hasAuthoritativeStatus: Boolean = true
)

@Entity(
  tableName = "menu_items",
  primaryKeys = ["restaurantId", "id"],
  indices = [Index(value = ["restaurantId"])]
)
data class MenuItemEntity(
  val id: String,
  val restaurantId: String,
  val nameEn: String,
  val nameHi: String,
  val category: String,
  val station: KitchenStation,
  val course: CourseType,
  val pricePaise: Long,
  val gstBps: Int = 500,
  val isVeg: Boolean,
  val isJainAvailable: Boolean,
  val isFavorite: Boolean,
  val isSoldOut: Boolean,
  val remainingQty: Int?,
  val scheduledReturnTime: String?,
  val allergens: String,
  val pairingHint: String,
  val thumbnailKey: String,
  val updatedAtMillis: Long = System.currentTimeMillis(),
  val imageUrl: String? = null,
  val thumbUrl: String? = null
) {
  val priceInr: Double get() = pricePaise / 100.0
  val gstPercent: Double get() = gstBps / 100.0
}

@Entity(
  tableName = "menu_modifiers",
  primaryKeys = ["restaurantId", "id"],
  indices = [Index(value = ["restaurantId"])]
)
data class MenuModifierEntity(
  val id: String,
  val restaurantId: String,
  val nameEn: String,
  val nameHi: String,
  val pricePaise: Long,
  val isSoldOut: Boolean,
  val groupName: String = "Add-ons"
) {
  val priceInr: Double get() = pricePaise / 100.0
}

@Entity(
  tableName = "order_lines",
  primaryKeys = ["restaurantId", "id"],
  indices = [
    Index(value = ["restaurantId", "tableId"]),
    Index(value = ["tableId"])
  ]
)
data class OrderLineEntity(
  val id: String = UUID.randomUUID().toString(),
  val restaurantId: String,
  val tableId: String,
  val tableNumber: Int,
  val menuItemId: String,
  val dishNameEn: String,
  val dishNameHi: String,
  val thumbnailKey: String,
  val station: KitchenStation,
  val course: CourseType,
  val seatNumber: Int,
  val quantityDelta: Int,
  val unitPricePaise: Long,
  val gstBps: Int = 500,
  val modifiersSummary: String = "",
  val status: DishItemStatus,
  val instructions: String,
  val allergyFlags: String,
  val waiterId: String,
  val waiterName: String,
  val tableSection: String,
  val createdAtMillis: Long = System.currentTimeMillis(),
  val firedAtMillis: Long? = null,
  val readyAtMillis: Long? = null,
  val servedAtMillis: Long? = null,
  val syncStatus: String = "SYNCED"
) {
  val unitPriceInr: Double get() = unitPricePaise / 100.0
  val gstPercent: Double get() = gstBps / 100.0
}

@Entity(
  tableName = "qr_orders",
  primaryKeys = ["restaurantId", "id"],
  indices = [Index(value = ["restaurantId", "status"])]
)
data class QrOrderEntity(
  val id: String = UUID.randomUUID().toString(),
  val restaurantId: String,
  val tableId: String,
  val tableNumber: Int,
  val guestLabel: String,
  val itemsSummary: String,
  val serializedItems: String,
  val totalAmountPaise: Long,
  val estimatedMinutes: Int,
  val status: String,
  val createdAtMillis: Long = System.currentTimeMillis()
) {
  val totalAmountInr: Double get() = totalAmountPaise / 100.0
}

@Entity(
  tableName = "service_alerts",
  primaryKeys = ["restaurantId", "id"],
  indices = [Index(value = ["restaurantId", "resolvedAtMillis"])]
)
data class ServiceAlertEntity(
  val id: String = UUID.randomUUID().toString(),
  val restaurantId: String,
  val tableId: String,
  val tableNumber: Int,
  val type: AlertType,
  val titleEn: String,
  val titleHi: String,
  val details: String,
  val targetWaiterId: String?,
  val targetWaiterName: String,
  val escalatedTo: String?,
  val escalationLevel: Int = 0,
  val createdAtMillis: Long = System.currentTimeMillis(),
  val acceptedAtMillis: Long? = null,
  val resolvedAtMillis: Long? = null,
  val responseTimeSec: Int? = null
)

@Entity(
  tableName = "cancellation_logs",
  primaryKeys = ["restaurantId", "id"],
  indices = [Index(value = ["restaurantId"])]
)
data class CancellationLogEntity(
  val id: String = UUID.randomUUID().toString(),
  val restaurantId: String,
  val orderLineId: String,
  val tableNumber: Int,
  val dishName: String,
  val quantity: Int,
  val wasCookingStarted: Boolean,
  val reason: String,
  val approverName: String,
  val kitchenStatus: KitchenCancelStatus,
  val wastageCostPaise: Long,
  val createdAtMillis: Long = System.currentTimeMillis()
) {
  val wastageCostInr: Double get() = wastageCostPaise / 100.0
}

@Entity(
  tableName = "bill_settlements",
  primaryKeys = ["restaurantId", "id"],
  indices = [Index(value = ["restaurantId"])]
)
data class BillSettlementEntity(
  val id: String = UUID.randomUUID().toString(),
  val restaurantId: String,
  val tableId: String,
  val tableNumber: Int,
  val waiterName: String,
  val subtotalPaise: Long,
  val gstPaise: Long,
  val serviceChargePaise: Long = 0L,
  val voluntaryTipPaise: Long = 0L,
  val totalPaidPaise: Long,
  val splitSummary: String,
  val paymentMethod: String = "UPI",
  val turnTimeMinutes: Int,
  val settledAtMillis: Long = System.currentTimeMillis()
) {
  val subtotalInr: Double get() = subtotalPaise / 100.0
  val gstInr: Double get() = gstPaise / 100.0
  val serviceChargeInr: Double get() = serviceChargePaise / 100.0
  val voluntaryTipInr: Double get() = voluntaryTipPaise / 100.0
  val totalPaidInr: Double get() = totalPaidPaise / 100.0
}

@Entity(tableName = "sync_logs")
data class SyncLogEntity(
  @PrimaryKey val id: String = UUID.randomUUID().toString(),
  val eventType: String,
  val payloadJson: String,
  val originDeviceId: String,
  val createdAtMillis: Long = System.currentTimeMillis(),
  val synced: Boolean = false
)
