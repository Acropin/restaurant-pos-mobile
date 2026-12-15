package com.example.data.sync

import android.os.Build
import androidx.room.withTransaction
import com.example.BuildConfig
import com.example.data.local.BillSettlementEntity
import com.example.data.local.CancellationLogEntity
import com.example.data.local.EnrolledDeviceEntity
import com.example.data.local.MenuItemEntity
import com.example.data.local.MenuModifierEntity
import com.example.data.local.OrderLineEntity
import com.example.data.local.QrOrderEntity
import com.example.data.local.RestaurantEntity
import com.example.data.local.RestaurantTableEntity
import com.example.data.local.ServeDeskDatabase
import com.example.data.local.ServiceAlertEntity
import com.example.data.local.StaffEntity
import com.example.data.local.WaiterDao
import com.example.data.local.WaiterMembershipEntity
import com.example.data.model.CourseType
import com.example.data.model.DishItemStatus
import com.example.data.model.KitchenCancelStatus
import com.example.data.model.StaffRole
import com.example.data.remote.HttpRestroStaffApi
import com.example.data.remote.InviteAcceptResponse
import com.example.data.remote.RemoteMembershipDto
import com.example.data.remote.RemoteRestaurantDto
import com.example.data.remote.RestroApiException
import com.example.data.remote.RestroStaffApi
import com.example.data.remote.StaffSessionResponse
import com.example.data.remote.TablesResponse
import com.example.security.ApprovalDeviceKeyManager
import com.example.security.ApprovalToken
import com.example.security.ApprovalTokenCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class OrderDraftItem(
  val menuItem: MenuItemEntity,
  val quantity: Int,
  val seatNumber: Int,
  val instructions: String,
  val allergyFlags: String,
  val holdCourse: Boolean,
  val selectedModifiers: List<String> = emptyList()
)

data class WaiterRealtimeEvent(
  val restaurantId: String,
  val eventType: String,
  val emittedAtMillis: Long
)

/**
 * Waiter notifications carry invalidations only. Every read rechecks membership.
 */
interface WaiterRealtimeSignalPort {
  val events: Flow<WaiterRealtimeEvent>
  fun connect(sessionToken: String, restaurantId: String)
  fun disconnect()
}

object NoOpWaiterRealtimeSignalPort : WaiterRealtimeSignalPort {
  private val _events = MutableSharedFlow<WaiterRealtimeEvent>(extraBufferCapacity = 8)
  override val events: Flow<WaiterRealtimeEvent> = _events.asSharedFlow()
  override fun connect(sessionToken: String, restaurantId: String) = Unit
  override fun disconnect() = Unit
}

class TenantWriteGuard(
  val isValid: () -> Boolean
)

class ServeDeskRepository(
  private val database: ServeDeskDatabase,
  private val dao: WaiterDao,
  private val syncEngine: LocalHubSyncEngine,
  private val restroApi: RestroStaffApi? = null,
  val realtimeSignalPort: WaiterRealtimeSignalPort = NoOpWaiterRealtimeSignalPort
) {
  private val cacheWriteMutex = Mutex()

  val restaurantsFlow: Flow<List<RestaurantEntity>> = dao.observeRestaurants()
  val membershipsFlow: Flow<List<WaiterMembershipEntity>> = dao.observeMemberships()
  val enrolledDevicesFlow: Flow<List<EnrolledDeviceEntity>> = dao.observeEnrolledDevices()
  val staffFlow: Flow<List<StaffEntity>> = dao.observeStaff()
  val tablesFlow: Flow<List<RestaurantTableEntity>> = dao.observeTables()
  val menuItemsFlow: Flow<List<MenuItemEntity>> = dao.observeMenuItems()
  val modifiersFlow: Flow<List<MenuModifierEntity>> = dao.observeModifiers()
  val orderLinesFlow: Flow<List<OrderLineEntity>> = dao.observeAllOrderLines()
  val qrOrdersFlow: Flow<List<QrOrderEntity>> = dao.observeQrOrders()
  val alertsFlow: Flow<List<ServiceAlertEntity>> = dao.observeAlerts()
  val cancellationsFlow: Flow<List<CancellationLogEntity>> = dao.observeCancellationLogs()
  val settlementsFlow: Flow<List<BillSettlementEntity>> = dao.observeBillSettlements()

  fun isAuthorizedWaiterMembership(membership: RemoteMembershipDto): Boolean {
    return membership.isActive && membership.role == StaffRole.WAITER
  }

  suspend fun wipeProtectedTenantCache() {
    cacheWriteMutex.withLock {
      database.withTransaction {
        wipeAllTablesInTx()
      }
    }
  }

  suspend fun purgeSingleRestaurantCache(restaurantId: String, guard: TenantWriteGuard? = null) {
    if (restaurantId.isBlank()) return
    cacheWriteMutex.withLock {
      database.withTransaction {
        if (guard != null && !guard.isValid()) {
          throw CancellationException("Tenant write invalidated before revocation purge")
        }
        purgeRestaurantDataInTx(restaurantId)
        dao.deleteMembershipsForRestaurant(restaurantId)
        dao.deleteRestaurantById(restaurantId)
      }
    }
  }

  suspend fun applyLiveSessionToCache(
    accountScope: String,
    staffDisplayName: String,
    session: StaffSessionResponse,
    guard: TenantWriteGuard? = null
  ) {
    cacheWriteMutex.withLock {
      database.withTransaction {
        if (guard != null && !guard.isValid()) {
          throw CancellationException("Tenant write invalidated before session commit")
        }
        val existingStaffIds = dao.getAllStaffOnce().map { it.id }.toSet()
        if (existingStaffIds.isNotEmpty() && accountScope !in existingStaffIds) {
          wipeOperationalRowsInTx()
        }
        val waiterMemberships = filterAndNormalizeWaiterMemberships(session.memberships, accountScope)
        val authorizedIds = waiterMemberships.map { it.restaurantId }.toSet()
        purgeRemovedRestaurantsInTx(authorizedIds)

        dao.deleteAllStaff()
        dao.insertStaff(
          listOf(
            StaffEntity(
              id = accountScope,
              name = staffDisplayName.ifBlank { session.name }.ifBlank { "Waiter" },
              role = StaffRole.WAITER,
              section = ""
            )
          )
        )
        val existingRestsById = dao.getAllRestaurantsOnce().associateBy { it.id }
        val resolvedRestaurants = resolveRestaurantsForMemberships(
          explicitRestaurants = session.restaurants,
          memberships = waiterMemberships,
          existingById = existingRestsById
        )
        replaceRestaurantsAndMembershipsInTx(resolvedRestaurants, waiterMemberships)
      }
    }
  }

  suspend fun applyMembershipsToCache(
    accountScope: String,
    staffName: String,
    restaurants: List<RemoteRestaurantDto>,
    memberships: List<RemoteMembershipDto>,
    guard: TenantWriteGuard? = null
  ) {
    cacheWriteMutex.withLock {
      database.withTransaction {
        if (guard != null && !guard.isValid()) {
          throw CancellationException("Tenant write invalidated before membership commit")
        }
        val existingStaffIds = dao.getAllStaffOnce().map { it.id }.toSet()
        if (existingStaffIds.isNotEmpty() && accountScope !in existingStaffIds) {
          wipeOperationalRowsInTx()
        }
        val waiterMemberships = filterAndNormalizeWaiterMemberships(memberships, accountScope)
        val activeRestIds = waiterMemberships.map { it.restaurantId }.toSet()
        purgeRemovedRestaurantsInTx(activeRestIds)

        dao.deleteAllStaff()
        dao.insertStaff(
          listOf(
            StaffEntity(
              id = accountScope,
              name = staffName.ifBlank { "Waiter" },
              role = StaffRole.WAITER,
              section = ""
            )
          )
        )
        val existingRestsById = dao.getAllRestaurantsOnce().associateBy { it.id }
        val resolvedRestaurants = resolveRestaurantsForMemberships(
          explicitRestaurants = restaurants,
          memberships = waiterMemberships,
          existingById = existingRestsById
        )
        replaceRestaurantsAndMembershipsInTx(resolvedRestaurants, waiterMemberships)
      }
    }
  }

  suspend fun applyAcceptedInviteToCache(
    accountScope: String,
    staffName: String,
    invite: InviteAcceptResponse,
    guard: TenantWriteGuard? = null
  ) {
    if (invite.role != StaffRole.WAITER || !invite.membershipActive) {
      throw SecurityException("Only active waiter memberships are accepted by the Waiter app.")
    }
    cacheWriteMutex.withLock {
      database.withTransaction {
        if (guard != null && !guard.isValid()) {
          throw CancellationException("Tenant write invalidated before invite commit")
        }
        val existingStaffIds = dao.getAllStaffOnce().map { it.id }.toSet()
        if (existingStaffIds.isNotEmpty() && accountScope !in existingStaffIds) {
          wipeAllTablesInTx()
        }
        dao.insertStaff(
          listOf(
            StaffEntity(
              id = accountScope,
              name = staffName.ifBlank { "Waiter" },
              role = StaffRole.WAITER,
              section = ""
            )
          )
        )
        dao.upsertRestaurant(
          RestaurantEntity(
            id = invite.restaurantId,
            name = invite.restaurantName,
            slug = invite.restaurantSlug,
            customerWebDomain = invite.customerWebDomain.ifBlank { BuildConfig.CUSTOMER_WEB_ORIGIN },
            checkoutApprovalEnabled = invite.checkoutApprovalEnabled,
            gstEnabled = invite.gstEnabled,
            serviceChargeEnabled = invite.serviceChargeEnabled,
            serviceChargeBps = invite.serviceChargeBps,
            supportedActionsCsv = invite.supportedActions.joinToString(",")
          )
        )
        dao.upsertMembership(
          WaiterMembershipEntity(
            id = "mem_${invite.restaurantId}_$accountScope",
            restaurantId = invite.restaurantId,
            staffId = accountScope,
            role = StaffRole.WAITER,
            isActive = true,
            canManageStock = invite.canManageStock,
            canCancelCooked = invite.canCancelCooked,
            canRotateQrToken = false
          )
        )
      }
    }
  }

  suspend fun syncAuthorizedTablesFromRestro(
    sessionToken: String,
    restaurantId: String,
    guard: TenantWriteGuard? = null
  ): Result<TablesResponse> {
    val api = restroApi ?: return Result.failure(RestroApiException.NotConfigured("Restro API client not initialized"))
    val res = api.fetchAuthorizedTables(sessionToken, restaurantId)
    if (guard != null && !guard.isValid()) {
      return Result.failure(CancellationException("Tenant/account switched during table fetch"))
    }
    res.onSuccess { payload ->
      saveTablesResponse(payload, guard)
      syncEngine.markSyncedNow("Tables synced")
    }.onFailure { err ->
      if (err is CancellationException) throw err
      syncEngine.markTransientFailure(err.message ?: "Sync failed")
    }
    return res
  }

  private var cachedMenu: Pair<String,String>? = null

  suspend fun syncAllAuthorizedRestaurantData(
    sessionToken: String,
    restaurantId: String,
    guard: TenantWriteGuard? = null
  ): Result<TablesResponse> {
    val api = restroApi ?: return Result.failure(RestroApiException.NotConfigured("Restro API client not initialized"))
    val tablesRes = api.fetchAuthorizedTables(sessionToken, restaurantId)
    val payload = tablesRes.getOrElse { err ->
      if (err is CancellationException) throw err
      syncEngine.markTransientFailure(err.message ?: "Unable to sync tables")
      return Result.failure(err)
    }
    if (guard != null && !guard.isValid()) {
      return Result.failure(CancellationException("Tenant/account switched before persisting tables"))
    }
    saveTablesResponse(payload, guard)

    val actions = payload.supportedActions
    val tablesById = dao.getTablesForRestaurant(payload.restaurantId).associateBy { it.id }

    val version = payload.menuVersion?.let { payload.restaurantId to it }
    if ((version == null || cachedMenu != version) &&
      ("MENU" in actions || "MANAGE_MENU_STOCK" in actions || "SUBMIT_ORDER" in actions)) {
      api.fetchMenu(sessionToken, payload.restaurantId).onFailure { return Result.failure(it) }.onSuccess { menuPayload ->
        val mappedItems = menuPayload.items.map { m ->
          MenuItemEntity(
            id = "${payload.restaurantId}:${m.id}",
            restaurantId = payload.restaurantId,
            nameEn = m.name,
            nameHi = m.name,
            category = m.category,
            station = m.station,
            course = m.course,
            pricePaise = m.pricePaise,
            gstBps = m.gstBps,
            isVeg = m.isVeg,
            isJainAvailable = m.isJain,
            isFavorite = m.isFavorite,
            isSoldOut = m.isSoldOut,
            remainingQty = m.remainingQty,
            scheduledReturnTime = m.returnAtLabel,
            allergens = m.allergens,
            pairingHint = m.pairingHint,
            thumbnailKey = inferThumbnailKey(m.name, m.category),
            updatedAtMillis = System.currentTimeMillis(),
            imageUrl = m.imageUrl,
            thumbUrl = m.thumbUrl
          )
        }
        val mappedMods = menuPayload.modifiers.map { mod ->
          MenuModifierEntity(
            id = "${payload.restaurantId}:${mod.id}",
            restaurantId = payload.restaurantId,
            nameEn = mod.name,
            nameHi = mod.name,
            pricePaise = mod.pricePaise,
            isSoldOut = mod.isSoldOut,
            groupName = mod.groupName
          )
        }
        cacheWriteMutex.withLock {
          database.withTransaction {
            if (guard != null && !guard.isValid()) throw CancellationException("Tenant write invalidated")
            dao.deleteMenuItemsForRestaurant(payload.restaurantId)
            dao.upsertMenuItems(mappedItems)
            dao.deleteModifiersForRestaurant(payload.restaurantId)
            dao.upsertModifiers(mappedMods)
          }
          cachedMenu = version
        }
      }
    }

    if ("ORDERS" in actions || "SUBMIT_ORDER" in actions || "FIRE_COURSE" in actions || "SERVE_ORDER_LINE" in actions) {
      (payload.boardOrders?.let { Result.success(it) } ?: api.fetchOrders(sessionToken, payload.restaurantId)).onFailure { return Result.failure(it) }.onSuccess { remoteOrders ->
        val mappedLines = remoteOrders.map { o ->
          val tbl = tablesById[o.tableId]
          OrderLineEntity(
            id = o.id,
            restaurantId = payload.restaurantId,
            tableId = o.tableId,
            tableNumber = tbl?.tableNumber ?: 0,
            menuItemId = "${payload.restaurantId}:${o.menuItemId}",
            dishNameEn = o.itemName,
            dishNameHi = o.itemName,
            thumbnailKey = inferThumbnailKey(o.itemName, ""),
            station = o.station,
            course = o.course,
            seatNumber = o.seatNumber,
            quantityDelta = o.quantity,
            unitPricePaise = o.unitPricePaise,
            gstBps = o.gstBps,
            modifiersSummary = o.modifiersSummary,
            status = o.status,
            instructions = o.notes,
            allergyFlags = "",
            waiterId = tbl?.ownerWaiterId ?: "",
            waiterName = tbl?.ownerWaiterName ?: "",
            tableSection = tbl?.section ?: "",
            createdAtMillis = o.createdAtMillis,
            firedAtMillis = o.firedAtMillis,
            readyAtMillis = o.readyAtMillis,
            servedAtMillis = o.servedAtMillis,
            syncStatus = "SYNCED"
          )
        }
        cacheWriteMutex.withLock {
          database.withTransaction {
            if (guard != null && !guard.isValid()) throw CancellationException("Tenant write invalidated")
            dao.deleteOrderLinesForRestaurant(payload.restaurantId)
            dao.upsertOrderLines(mappedLines)
          }
        }
      }
    }

    if ("QR_INBOX" in actions) {
      (payload.boardQr?.let { Result.success(it) } ?: api.fetchQrInbox(sessionToken, payload.restaurantId)).onFailure { return Result.failure(it) }.onSuccess { remoteQr ->
        val mappedQr = remoteQr.map { q ->
          val tbl = tablesById[q.tableId]
          QrOrderEntity(
            id = q.id,
            restaurantId = payload.restaurantId,
            tableId = q.tableId,
            tableNumber = tbl?.tableNumber ?: 0,
            guestLabel = q.guestLabel,
            itemsSummary = q.itemsSummary,
            serializedItems = q.serializedItems,
            totalAmountPaise = q.totalAmountPaise,
            estimatedMinutes = 0,
            status = q.status,
            createdAtMillis = q.receivedAtMillis
          )
        }
        cacheWriteMutex.withLock {
          database.withTransaction {
            if (guard != null && !guard.isValid()) throw CancellationException("Tenant write invalidated")
            dao.deleteQrOrdersForRestaurant(payload.restaurantId)
            dao.upsertQrOrders(mappedQr)
          }
        }
      }
    }

    if ("ALERTS" in actions) {
      (payload.boardAlerts?.let { Result.success(it) } ?: api.fetchAlerts(sessionToken, payload.restaurantId)).onFailure { return Result.failure(it) }.onSuccess { remoteAlerts ->
        val mappedAlerts = remoteAlerts.map { a ->
          val tbl = tablesById[a.tableId]
          val tblLabel = tbl?.tableNumberLabel ?: a.tableId
          ServiceAlertEntity(
            id = a.id,
            restaurantId = payload.restaurantId,
            tableId = a.tableId,
            tableNumber = tbl?.tableNumber ?: 0,
            type = a.type,
            titleEn = "${a.type.labelEn} • Table $tblLabel",
            titleHi = "${a.type.labelHi} • टेबल $tblLabel",
            details = a.message,
            targetWaiterId = tbl?.ownerWaiterId,
            targetWaiterName = a.assignedWaiterName ?: tbl?.ownerWaiterName ?: "Floor Team",
            escalatedTo = a.escalatedTo,
            escalationLevel = if (!a.escalatedTo.isNullOrBlank()) 1 else 0,
            createdAtMillis = a.createdAtMillis,
            acceptedAtMillis = if (a.isAcknowledged) a.createdAtMillis else null,
            resolvedAtMillis = if (a.isResolved) a.createdAtMillis else null
          )
        }
        cacheWriteMutex.withLock {
          database.withTransaction {
            if (guard != null && !guard.isValid()) throw CancellationException("Tenant write invalidated")
            dao.deleteAlertsForRestaurant(payload.restaurantId)
            dao.upsertAlerts(mappedAlerts)
          }
        }
      }
    }

    if ("REPORTS" in actions) {
      api.fetchReports(sessionToken, payload.restaurantId).onSuccess { reports ->
        val mappedSettlements = reports.settlements.map { s ->
          val tbl = tablesById[s.tableId]
          BillSettlementEntity(
            id = s.id,
            restaurantId = payload.restaurantId,
            tableId = s.tableId,
            tableNumber = tbl?.tableNumber ?: 0,
            waiterName = tbl?.ownerWaiterName ?: "",
            subtotalPaise = s.subtotalPaise,
            gstPaise = s.gstPaise,
            serviceChargePaise = s.serviceChargePaise,
            voluntaryTipPaise = s.voluntaryTipPaise,
            totalPaidPaise = s.totalPaidPaise,
            splitSummary = s.splitSummary,
            paymentMethod = s.paymentMethod,
            turnTimeMinutes = 0,
            settledAtMillis = s.settledAtMillis
          )
        }
        val mappedCancellations = reports.cancellations.map { c ->
          val tbl = tablesById[c.tableId]
          CancellationLogEntity(
            id = c.id,
            restaurantId = payload.restaurantId,
            orderLineId = c.id,
            tableNumber = tbl?.tableNumber ?: 0,
            dishName = c.itemName,
            quantity = c.quantity,
            wasCookingStarted = c.wastageCostPaise > 0L,
            reason = c.reason,
            approverName = c.approvedBy,
            kitchenStatus = if (c.wastageCostPaise > 0L) KitchenCancelStatus.TOO_LATE_WASTAGE else KitchenCancelStatus.STOPPED_IN_TIME,
            wastageCostPaise = c.wastageCostPaise,
            createdAtMillis = c.cancelledAtMillis
          )
        }
        cacheWriteMutex.withLock {
          database.withTransaction {
            if (guard != null && !guard.isValid()) throw CancellationException("Tenant write invalidated")
            dao.deleteBillSettlementsForRestaurant(payload.restaurantId)
            dao.upsertBillSettlements(mappedSettlements)
            dao.deleteCancellationLogsForRestaurant(payload.restaurantId)
            dao.upsertCancellationLogs(mappedCancellations)
          }
        }
      }
    }

    syncEngine.markSyncedNow("Synced ${payload.restaurantName}")
    return Result.success(payload)
  }

  private suspend fun saveTablesResponse(payload: TablesResponse, guard: TenantWriteGuard? = null) {
    val now = System.currentTimeMillis()
    val mapped = payload.tables.map { dto ->
      RestaurantTableEntity(
        id = dto.id,
        restaurantId = payload.restaurantId,
        tableNumber = dto.tableNumber,
        tableNumberLabel = dto.tableNumberLabel.ifBlank { dto.tableNumber.toString() },
        section = dto.section,
        capacity = dto.capacity,
        guestCount = dto.guestCount,
        status = dto.status,
        hasAuthoritativeStatus = dto.hasAuthoritativeStatus,
        ownerWaiterId = dto.ownerWaiterId,
        ownerWaiterName = dto.ownerWaiterName,
        seatedAtMillis = dto.seatedAtMillis,
        lastStepAtMillis = dto.updatedAtMillis,
        activeCourse = dto.activeCourse,
        runningTotalPaise = dto.runningTotalPaise,
        currentItemSummary = dto.currentItemSummary,
        posX = dto.posX,
        posY = dto.posY,
        shape = dto.shape,
        updatedAtMillis = dto.updatedAtMillis,
        confirmedMenuPath = dto.confirmedMenuPath,
        menuTokenConfirmedAtMillis = if (dto.confirmedMenuPath != null) now else null
      )
    }
    cacheWriteMutex.withLock {
      database.withTransaction {
        if (guard != null && !guard.isValid()) {
          throw CancellationException("Tenant write invalidated before table persistence")
        }
        val activeMembership = dao.getAllMembershipsOnce()
          .firstOrNull { it.restaurantId == payload.restaurantId && it.isActive && it.role == StaffRole.WAITER }
        if (dao.getAllMembershipsOnce().isNotEmpty() && activeMembership == null) {
          throw CancellationException("Restaurant ${payload.restaurantId} is no longer authorized; refusing table cache write")
        }
        val existingRest = dao.getRestaurantById(payload.restaurantId)
        val mergedOrigin = payload.customerWebDomain.ifBlank {
          existingRest?.customerWebDomain?.ifBlank { BuildConfig.CUSTOMER_WEB_ORIGIN } ?: BuildConfig.CUSTOMER_WEB_ORIGIN
        }
        dao.upsertRestaurant(
          RestaurantEntity(
            id = payload.restaurantId,
            name = payload.restaurantName.ifBlank { existingRest?.name ?: HttpRestroStaffApi.humanizeRestaurantSlug(payload.restaurantSlug) },
            slug = payload.restaurantSlug.ifBlank { existingRest?.slug ?: payload.restaurantId },
            customerWebDomain = mergedOrigin,
            checkoutApprovalEnabled = payload.checkoutApprovalEnabled,
            gstEnabled = payload.gstEnabled,
            serviceChargeEnabled = payload.serviceChargeEnabled,
            serviceChargeBps = payload.serviceChargeBps,
            supportedActionsCsv = payload.supportedActions.joinToString(",")
          )
        )
        dao.deleteTablesForRestaurant(payload.restaurantId)
        dao.upsertTables(mapped)
      }
    }
  }

  private fun filterAndNormalizeWaiterMemberships(
    memberships: List<RemoteMembershipDto>,
    accountScope: String
  ): List<RemoteMembershipDto> {
    return memberships
      .filter { isAuthorizedWaiterMembership(it) }
      .distinctBy { it.restaurantId }
      .map { m ->
        m.copy(
          staffId = accountScope,
          id = m.id.ifBlank { "mem_${m.restaurantId}_$accountScope" },
          canRotateQrToken = false
        )
      }
  }

  private fun resolveRestaurantsForMemberships(
    explicitRestaurants: List<RemoteRestaurantDto>,
    memberships: List<RemoteMembershipDto>,
    existingById: Map<String, RestaurantEntity>
  ): List<RemoteRestaurantDto> {
    val explicitById = explicitRestaurants.associateBy { it.id }
    val explicitBySlug = explicitRestaurants.associateBy { it.slug }
    return memberships.map { m ->
      val found = explicitById[m.restaurantId] ?: explicitBySlug[m.restaurantId]
      val existing = existingById[m.restaurantId]
      found ?: RemoteRestaurantDto(
        id = m.restaurantId,
        name = existing?.name ?: HttpRestroStaffApi.humanizeRestaurantSlug(m.restaurantId),
        slug = existing?.slug ?: m.restaurantId,
        customerWebDomain = existing?.customerWebDomain?.ifBlank { BuildConfig.CUSTOMER_WEB_ORIGIN }
          ?: BuildConfig.CUSTOMER_WEB_ORIGIN,
        checkoutApprovalEnabled = existing?.checkoutApprovalEnabled ?: false,
        gstEnabled = existing?.gstEnabled ?: true,
        serviceChargeEnabled = existing?.serviceChargeEnabled ?: false,
        serviceChargeBps = existing?.serviceChargeBps ?: 0,
        supportedActions = existing?.supportedActions ?: emptySet()
      )
    }
  }

  private suspend fun purgeRemovedRestaurantsInTx(activeRestIds: Set<String>) {
    if (activeRestIds.isEmpty()) {
      wipeOperationalRowsInTx()
      return
    }
    val cachedIds = (
      dao.getAllRestaurantsOnce().map { it.id } +
        dao.getAllTablesOnce().map { it.restaurantId } +
        dao.getAllMembershipsOnce().map { it.restaurantId }
      ).toSet()
    val removedIds = cachedIds - activeRestIds
    removedIds.forEach { revokedId -> purgeRestaurantDataInTx(revokedId) }
  }

  private suspend fun wipeOperationalRowsInTx() {
    dao.deleteAllOrderLines()
    dao.deleteAllQrOrders()
    dao.deleteAllAlerts()
    cachedMenu = null
    dao.deleteAllMenuItems()
    dao.deleteAllModifiers()
    dao.deleteAllCancellationLogs()
    dao.deleteAllBillSettlements()
    dao.deleteAllTables()
    dao.deleteAllEnrolledDevices()
    dao.deleteAllRedeemedProofs()
  }

  private suspend fun wipeAllTablesInTx() {
    wipeOperationalRowsInTx()
    dao.deleteAllSyncLogs()
    dao.deleteAllMemberships()
    dao.deleteAllRestaurants()
    dao.deleteAllStaff()
  }

  private suspend fun purgeRestaurantDataInTx(restaurantId: String) {
    dao.deleteTablesForRestaurant(restaurantId)
    cachedMenu = null
    dao.deleteMenuItemsForRestaurant(restaurantId)
    dao.deleteModifiersForRestaurant(restaurantId)
    dao.deleteOrderLinesForRestaurant(restaurantId)
    dao.deleteQrOrdersForRestaurant(restaurantId)
    dao.deleteAlertsForRestaurant(restaurantId)
    dao.deleteCancellationLogsForRestaurant(restaurantId)
    dao.deleteBillSettlementsForRestaurant(restaurantId)
    dao.deleteEnrolledDevicesForRestaurant(restaurantId)
    dao.deleteRedeemedProofsForRestaurant(restaurantId)
  }

  private suspend fun replaceRestaurantsAndMembershipsInTx(
    restaurants: List<RemoteRestaurantDto>,
    memberships: List<RemoteMembershipDto>
  ) {
    dao.deleteAllRestaurants()
    dao.upsertRestaurants(
      restaurants.map { r ->
        RestaurantEntity(
          id = r.id,
          name = r.name,
          slug = r.slug,
          customerWebDomain = r.customerWebDomain.ifBlank { BuildConfig.CUSTOMER_WEB_ORIGIN },
          checkoutApprovalEnabled = r.checkoutApprovalEnabled,
          gstEnabled = r.gstEnabled,
          serviceChargeEnabled = r.serviceChargeEnabled,
          serviceChargeBps = r.serviceChargeBps,
          supportedActionsCsv = r.supportedActions.joinToString(",")
        )
      }
    )
    dao.deleteAllMemberships()
    dao.upsertMemberships(
      memberships.map { m ->
        WaiterMembershipEntity(
          id = m.id,
          restaurantId = m.restaurantId,
          staffId = m.staffId,
          role = m.role,
          isActive = m.isActive,
          canManageStock = m.canManageStock,
          canCancelCooked = m.canCancelCooked,
          canRotateQrToken = false
        )
      }
    )
  }

  // --- Customer Menu QR Resolution (Strictly Server-Confirmed Path) ---

  fun resolveCustomerMenuUrl(restaurant: RestaurantEntity, table: RestaurantTableEntity): String? {
    val raw = table.confirmedMenuPath?.trim() ?: return null
    val base = restaurant.customerWebDomain.ifBlank { BuildConfig.CUSTOMER_WEB_ORIGIN }.trim().trimEnd('/')
    if (base.isBlank() || base.equals("UNCONFIGURED", ignoreCase = true)) return null
    if (!base.startsWith("https://") && !base.startsWith("http://127.0.0.1") && !base.startsWith("http://localhost")) {
      return null
    }
    val normalizedPath = HttpRestroStaffApi.validateAndNormalizeBrowsePath(
      rawPath = raw,
      restaurantSlug = restaurant.slug,
      allowedCustomerOrigin = base
    ) ?: return null
    return "$base$normalizedPath"
  }

  suspend fun refreshTableMenuTokenFromServer(
    restaurantId: String,
    tableId: String,
    sessionToken: String? = null,
    guard: TenantWriteGuard? = null
  ): Result<String> {
    val existingTable = dao.getTableByIdForRestaurant(restaurantId, tableId)
      ?: return Result.failure(IllegalArgumentException("Table not found"))
    if (!sessionToken.isNullOrBlank() && restroApi?.isConfigured() == true) {
      syncAuthorizedTablesFromRestro(sessionToken, existingTable.restaurantId, guard)
        .onFailure { return Result.failure(it) }
    }
    val refreshedTable = dao.getTableByIdForRestaurant(restaurantId, tableId)
      ?: return Result.failure(IllegalArgumentException("Table no longer exists or is no longer authorized"))
    val restaurant = dao.getRestaurantById(refreshedTable.restaurantId)
      ?: return Result.failure(IllegalArgumentException("Restaurant not found"))
    val url = resolveCustomerMenuUrl(restaurant, refreshedTable)
      ?: return Result.failure(
        IllegalStateException("No server-confirmed menu token for Table ${refreshedTable.tableNumberLabel}. Refresh or ask Owner to issue one.")
      )
    return Result.success(url)
  }

  /**
   * Owner-only table menu token rotation is NEVER permitted inside the Waiter APK.
   */
  suspend fun rotateTableMenuTokenAsOwner(
    sessionToken: String,
    tableId: String,
    actor: StaffEntity,
    idempotencyKey: String
  ): Result<String> = Result.failure(
    SecurityException("Token rotation is owner-only. Use the Acropin Owner app to rotate table menu tokens.")
  )

  /**
   * Payment settlement is blocked for Waiter accounts in shared backend policy.
   */
  fun assertWaiterSettlementForbidden(): Nothing {
    throw RestroApiException.Forbidden(
      "Waiter accounts are not authorized to settle bills or mark cash/UPI/card paid.",
      code = "WAITER_SETTLEMENT_FORBIDDEN"
    )
  }

  // --- Checkout Approval QR (Disabled in production 2fd987f; dormant crypto maintained) ---

  suspend fun enrollDeviceForWaiter(
    sessionToken: String?,
    restaurantId: String,
    accountScope: String,
    deviceLabel: String = "${Build.MODEL} Waiter Handheld"
  ): Result<EnrolledDeviceEntity> {
    val restaurant = dao.getRestaurantById(restaurantId)
      ?: return Result.failure(IllegalArgumentException("Restaurant not found"))
    if (!restaurant.supportsCheckoutApprovalQr) {
      return Result.failure(IllegalStateException("Checkout Approval QR is disabled for ${restaurant.name}."))
    }
    val membership = dao.getMembership(restaurantId, accountScope)
    if (membership == null || !membership.isActive || membership.role != StaffRole.WAITER) {
      return Result.failure(SecurityException("Cannot enroll device: waiter membership inactive or missing"))
    }
    val keyInfo = ApprovalDeviceKeyManager.getOrCreateDeviceKey(restaurantId, accountScope)
    if (!sessionToken.isNullOrBlank() && restroApi?.isConfigured() == true) {
      restroApi.enrollDeviceKey(sessionToken, restaurantId, keyInfo.deviceKeyId, keyInfo.publicKeyBase64)
        .onFailure { return Result.failure(it) }
    }
    val existing = dao.getEnrolledDevice(keyInfo.deviceKeyId)
    val enrolled = EnrolledDeviceEntity(
      deviceKeyId = keyInfo.deviceKeyId,
      restaurantId = restaurantId,
      waiterId = accountScope,
      publicKeyBase64 = keyInfo.publicKeyBase64,
      deviceLabel = deviceLabel,
      isRevoked = existing?.isRevoked ?: false,
      enrolledAtMillis = existing?.enrolledAtMillis ?: System.currentTimeMillis()
    )
    dao.upsertEnrolledDevice(enrolled)
    return Result.success(enrolled)
  }

  suspend fun issueCheckoutApprovalProof(
    sessionToken: String?,
    restaurantId: String,
    tableId: String,
    actor: StaffEntity,
    nowMillis: Long = System.currentTimeMillis(),
    ttlMillis: Long = ApprovalTokenCodec.DEFAULT_TTL_MILLIS
  ): Result<Pair<ApprovalToken, String>> {
    val restaurant = dao.getRestaurantById(restaurantId)
      ?: return Result.failure(IllegalArgumentException("Restaurant not found"))
    if (!restaurant.supportsCheckoutApprovalQr) {
      return Result.failure(
        IllegalStateException("Checkout Approval QR is disabled by restaurant policy for ${restaurant.name}.")
      )
    }
    val table = dao.getTableByIdForRestaurant(restaurantId, tableId)
      ?: return Result.failure(IllegalArgumentException("Table not found"))
    val membership = dao.getMembership(restaurantId, actor.id)
    if (membership == null || !membership.isActive || membership.role != StaffRole.WAITER) {
      return Result.failure(SecurityException("${actor.name} does not have active waiter membership in ${restaurant.name}"))
    }
    val enrolled = enrollDeviceForWaiter(sessionToken, restaurantId, actor.id).getOrElse {
      return Result.failure(it)
    }
    if (enrolled.isRevoked) {
      return Result.failure(SecurityException("This handheld key (${enrolled.deviceKeyId}) has been revoked by Owner/Manager."))
    }
    val issued = ApprovalTokenCodec.issueSignedToken(
      restaurantId = restaurantId,
      tableId = table.id,
      tableNumber = table.tableNumber,
      waiterId = actor.id,
      nowMillis = nowMillis,
      ttlMillis = ttlMillis.coerceAtMost(ApprovalTokenCodec.DEFAULT_TTL_MILLIS)
    )
    return Result.success(issued)
  }

  fun rawBackendId(scopedId: String, restaurantId: String): String {
    val prefix = "$restaurantId:"
    return if (scopedId.startsWith(prefix)) scopedId.removePrefix(prefix) else scopedId
  }

  private fun inferThumbnailKey(name: String, category: String): String {
    val lower = "$name $category".lowercase()
    return when {
      lower.contains("paneer") && lower.contains("tikka") -> "paneer_tikka"
      lower.contains("fries") -> "fries"
      lower.contains("dal") -> "dal_makhani"
      lower.contains("biryani") -> "biryani"
      lower.contains("noodle") -> "noodles"
      lower.contains("naan") || lower.contains("roti") -> "naan"
      lower.contains("chaas") || lower.contains("mojito") || lower.contains("drink") || lower.contains("beverage") -> "beverage"
      lower.contains("gulab") || lower.contains("kulfi") || lower.contains("dessert") -> "dessert"
      lower.contains("chicken") || lower.contains("tandoori") -> "tandoori_chicken"
      else -> "curry_bowl"
    }
  }
}
