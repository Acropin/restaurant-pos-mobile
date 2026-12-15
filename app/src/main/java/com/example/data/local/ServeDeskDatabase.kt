package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities = [
    RestaurantEntity::class,
    WaiterMembershipEntity::class,
    EnrolledDeviceEntity::class,
    RedeemedApprovalProofEntity::class,
    StaffEntity::class,
    RestaurantTableEntity::class,
    MenuItemEntity::class,
    MenuModifierEntity::class,
    OrderLineEntity::class,
    QrOrderEntity::class,
    ServiceAlertEntity::class,
    CancellationLogEntity::class,
    BillSettlementEntity::class,
    SyncLogEntity::class
  ],
  version = 5,
  exportSchema = true
)
@TypeConverters(ServeDeskConverters::class)
abstract class ServeDeskDatabase : RoomDatabase() {
  abstract fun waiterDao(): WaiterDao

  companion object {
    @Volatile private var INSTANCE: ServeDeskDatabase? = null

    val MIGRATION_1_2 = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE restaurant_tables ADD COLUMN posX REAL NOT NULL DEFAULT 0.12")
        db.execSQL("ALTER TABLE restaurant_tables ADD COLUMN posY REAL NOT NULL DEFAULT 0.12")
        db.execSQL("ALTER TABLE restaurant_tables ADD COLUMN shape TEXT NOT NULL DEFAULT 'SQUARE'")
      }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS restaurants (
            id TEXT NOT NULL PRIMARY KEY,
            name TEXT NOT NULL,
            slug TEXT NOT NULL,
            customerWebDomain TEXT NOT NULL,
            backendMode TEXT NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS waiter_memberships (
            id TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            staffId TEXT NOT NULL,
            role TEXT NOT NULL,
            isActive INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS enrolled_devices (
            deviceKeyId TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            waiterId TEXT NOT NULL,
            publicKeyBase64 TEXT NOT NULL,
            deviceLabel TEXT NOT NULL,
            isRevoked INTEGER NOT NULL,
            enrolledAtMillis INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS redeemed_approval_proofs (
            redemptionId TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            tableId TEXT NOT NULL,
            deviceKeyId TEXT NOT NULL,
            idempotencyKey TEXT NOT NULL,
            orderId TEXT NOT NULL,
            redeemedAtMillis INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL("ALTER TABLE restaurant_tables ADD COLUMN restaurantId TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE restaurant_tables ADD COLUMN confirmedMenuPath TEXT")
        db.execSQL("ALTER TABLE restaurant_tables ADD COLUMN menuTokenConfirmedAtMillis INTEGER")
      }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
      override fun migrate(db: SupportSQLiteDatabase) {
        listOf(
          "restaurants",
          "waiter_memberships",
          "enrolled_devices",
          "redeemed_approval_proofs",
          "staff",
          "restaurant_tables",
          "menu_items",
          "menu_modifiers",
          "order_lines",
          "qr_orders",
          "service_alerts",
          "cancellation_logs",
          "bill_settlements",
          "sync_logs"
        ).forEach { table ->
          db.execSQL("DROP TABLE IF EXISTS $table")
        }

        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS restaurants (
            id TEXT NOT NULL PRIMARY KEY,
            name TEXT NOT NULL,
            slug TEXT NOT NULL,
            customerWebDomain TEXT NOT NULL,
            checkoutApprovalEnabled INTEGER NOT NULL,
            gstEnabled INTEGER NOT NULL,
            serviceChargeEnabled INTEGER NOT NULL,
            serviceChargeBps INTEGER NOT NULL,
            supportedActionsCsv TEXT NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS waiter_memberships (
            id TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            staffId TEXT NOT NULL,
            role TEXT NOT NULL,
            isActive INTEGER NOT NULL,
            canManageStock INTEGER NOT NULL,
            canCancelCooked INTEGER NOT NULL,
            canRotateQrToken INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS enrolled_devices (
            deviceKeyId TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            waiterId TEXT NOT NULL,
            publicKeyBase64 TEXT NOT NULL,
            deviceLabel TEXT NOT NULL,
            isRevoked INTEGER NOT NULL,
            enrolledAtMillis INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS redeemed_approval_proofs (
            redemptionId TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            tableId TEXT NOT NULL,
            deviceKeyId TEXT NOT NULL,
            idempotencyKey TEXT NOT NULL,
            orderId TEXT NOT NULL,
            redeemedAtMillis INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS staff (
            id TEXT NOT NULL PRIMARY KEY,
            name TEXT NOT NULL,
            role TEXT NOT NULL,
            section TEXT NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS restaurant_tables (
            id TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            tableNumber INTEGER NOT NULL,
            section TEXT NOT NULL,
            capacity INTEGER NOT NULL,
            guestCount INTEGER NOT NULL,
            status TEXT NOT NULL,
            ownerWaiterId TEXT,
            ownerWaiterName TEXT,
            seatedAtMillis INTEGER,
            lastStepAtMillis INTEGER,
            activeCourse TEXT NOT NULL,
            runningTotalPaise INTEGER NOT NULL,
            currentItemSummary TEXT NOT NULL,
            mergedIntoTableId TEXT,
            posX REAL NOT NULL,
            posY REAL NOT NULL,
            shape TEXT NOT NULL,
            updatedAtMillis INTEGER NOT NULL,
            confirmedMenuPath TEXT,
            menuTokenConfirmedAtMillis INTEGER
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS menu_items (
            id TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            nameEn TEXT NOT NULL,
            nameHi TEXT NOT NULL,
            category TEXT NOT NULL,
            station TEXT NOT NULL,
            course TEXT NOT NULL,
            pricePaise INTEGER NOT NULL,
            gstBps INTEGER NOT NULL,
            isVeg INTEGER NOT NULL,
            isJainAvailable INTEGER NOT NULL,
            isFavorite INTEGER NOT NULL,
            isSoldOut INTEGER NOT NULL,
            remainingQty INTEGER,
            scheduledReturnTime TEXT,
            allergens TEXT NOT NULL,
            pairingHint TEXT NOT NULL,
            thumbnailKey TEXT NOT NULL,
            updatedAtMillis INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS menu_modifiers (
            id TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            nameEn TEXT NOT NULL,
            nameHi TEXT NOT NULL,
            pricePaise INTEGER NOT NULL,
            isSoldOut INTEGER NOT NULL,
            groupName TEXT NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS order_lines (
            id TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            tableId TEXT NOT NULL,
            tableNumber INTEGER NOT NULL,
            menuItemId TEXT NOT NULL,
            dishNameEn TEXT NOT NULL,
            dishNameHi TEXT NOT NULL,
            thumbnailKey TEXT NOT NULL,
            station TEXT NOT NULL,
            course TEXT NOT NULL,
            seatNumber INTEGER NOT NULL,
            quantityDelta INTEGER NOT NULL,
            unitPricePaise INTEGER NOT NULL,
            gstBps INTEGER NOT NULL,
            modifiersSummary TEXT NOT NULL,
            status TEXT NOT NULL,
            instructions TEXT NOT NULL,
            allergyFlags TEXT NOT NULL,
            waiterId TEXT NOT NULL,
            waiterName TEXT NOT NULL,
            tableSection TEXT NOT NULL,
            createdAtMillis INTEGER NOT NULL,
            firedAtMillis INTEGER,
            readyAtMillis INTEGER,
            servedAtMillis INTEGER,
            syncStatus TEXT NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS qr_orders (
            id TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            tableId TEXT NOT NULL,
            tableNumber INTEGER NOT NULL,
            guestLabel TEXT NOT NULL,
            itemsSummary TEXT NOT NULL,
            serializedItems TEXT NOT NULL,
            totalAmountPaise INTEGER NOT NULL,
            estimatedMinutes INTEGER NOT NULL,
            status TEXT NOT NULL,
            createdAtMillis INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS service_alerts (
            id TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            tableId TEXT NOT NULL,
            tableNumber INTEGER NOT NULL,
            type TEXT NOT NULL,
            titleEn TEXT NOT NULL,
            titleHi TEXT NOT NULL,
            details TEXT NOT NULL,
            targetWaiterId TEXT,
            targetWaiterName TEXT NOT NULL,
            escalatedTo TEXT,
            escalationLevel INTEGER NOT NULL,
            createdAtMillis INTEGER NOT NULL,
            acceptedAtMillis INTEGER,
            resolvedAtMillis INTEGER,
            responseTimeSec INTEGER
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS cancellation_logs (
            id TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            orderLineId TEXT NOT NULL,
            tableNumber INTEGER NOT NULL,
            dishName TEXT NOT NULL,
            quantity INTEGER NOT NULL,
            wasCookingStarted INTEGER NOT NULL,
            reason TEXT NOT NULL,
            approverName TEXT NOT NULL,
            kitchenStatus TEXT NOT NULL,
            wastageCostPaise INTEGER NOT NULL,
            createdAtMillis INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS bill_settlements (
            id TEXT NOT NULL PRIMARY KEY,
            restaurantId TEXT NOT NULL,
            tableId TEXT NOT NULL,
            tableNumber INTEGER NOT NULL,
            waiterName TEXT NOT NULL,
            subtotalPaise INTEGER NOT NULL,
            gstPaise INTEGER NOT NULL,
            serviceChargePaise INTEGER NOT NULL,
            voluntaryTipPaise INTEGER NOT NULL,
            totalPaidPaise INTEGER NOT NULL,
            splitSummary TEXT NOT NULL,
            paymentMethod TEXT NOT NULL,
            turnTimeMinutes INTEGER NOT NULL,
            settledAtMillis INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS sync_logs (
            id TEXT NOT NULL PRIMARY KEY,
            eventType TEXT NOT NULL,
            payloadJson TEXT NOT NULL,
            originDeviceId TEXT NOT NULL,
            createdAtMillis INTEGER NOT NULL,
            synced INTEGER NOT NULL
          )
          """.trimIndent()
        )
      }
    }

    /**
     * Non-destructive v4 -> v5 migration:
     * - Upgrades tenant-scoped tables to composite primaryKeys (restaurantId, id) with zero row loss
     * - Preserves all existing installed data while adding tableNumberLabel, hasAuthoritativeStatus, imageUrl, thumbUrl
     * - Creates query indexes aligned with DAO lookups
     */
    val MIGRATION_4_5 = object : Migration(4, 5) {
      override fun migrate(db: SupportSQLiteDatabase) {
        // 1. Add indexes on non-rebuilt metadata tables
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_waiter_memberships_restaurantId_staffId` ON `waiter_memberships` (`restaurantId`, `staffId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_waiter_memberships_restaurantId` ON `waiter_memberships` (`restaurantId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_enrolled_devices_restaurantId_waiterId` ON `enrolled_devices` (`restaurantId`, `waiterId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_redeemed_approval_proofs_restaurantId_idempotencyKey` ON `redeemed_approval_proofs` (`restaurantId`, `idempotencyKey`)")

        // 2. Non-destructive copy-and-swap for restaurant_tables (+composite PK +tableNumberLabel +hasAuthoritativeStatus)
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `restaurant_tables_v5` (
            `id` TEXT NOT NULL,
            `restaurantId` TEXT NOT NULL,
            `tableNumber` INTEGER NOT NULL,
            `section` TEXT NOT NULL,
            `capacity` INTEGER NOT NULL,
            `guestCount` INTEGER NOT NULL,
            `status` TEXT NOT NULL,
            `ownerWaiterId` TEXT,
            `ownerWaiterName` TEXT,
            `seatedAtMillis` INTEGER,
            `lastStepAtMillis` INTEGER,
            `activeCourse` TEXT NOT NULL,
            `runningTotalPaise` INTEGER NOT NULL,
            `currentItemSummary` TEXT NOT NULL,
            `mergedIntoTableId` TEXT,
            `posX` REAL NOT NULL,
            `posY` REAL NOT NULL,
            `shape` TEXT NOT NULL,
            `updatedAtMillis` INTEGER NOT NULL,
            `confirmedMenuPath` TEXT,
            `menuTokenConfirmedAtMillis` INTEGER,
            `tableNumberLabel` TEXT NOT NULL,
            `hasAuthoritativeStatus` INTEGER NOT NULL,
            PRIMARY KEY(`restaurantId`, `id`)
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          INSERT INTO `restaurant_tables_v5` (
            id, restaurantId, tableNumber, section, capacity, guestCount, status,
            ownerWaiterId, ownerWaiterName, seatedAtMillis, lastStepAtMillis, activeCourse,
            runningTotalPaise, currentItemSummary, mergedIntoTableId, posX, posY, shape,
            updatedAtMillis, confirmedMenuPath, menuTokenConfirmedAtMillis,
            tableNumberLabel, hasAuthoritativeStatus
          )
          SELECT
            id, restaurantId, tableNumber, section, capacity, guestCount, status,
            ownerWaiterId, ownerWaiterName, seatedAtMillis, lastStepAtMillis, activeCourse,
            runningTotalPaise, currentItemSummary, mergedIntoTableId, posX, posY, shape,
            updatedAtMillis, confirmedMenuPath, menuTokenConfirmedAtMillis,
            CAST(tableNumber AS TEXT), 1
          FROM `restaurant_tables`
          """.trimIndent()
        )
        db.execSQL("DROP TABLE `restaurant_tables`")
        db.execSQL("ALTER TABLE `restaurant_tables_v5` RENAME TO `restaurant_tables`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_restaurant_tables_restaurantId_tableNumber` ON `restaurant_tables` (`restaurantId`, `tableNumber`)")

        // 3. Non-destructive copy-and-swap for menu_items (+composite PK +imageUrl +thumbUrl)
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `menu_items_v5` (
            `id` TEXT NOT NULL,
            `restaurantId` TEXT NOT NULL,
            `nameEn` TEXT NOT NULL,
            `nameHi` TEXT NOT NULL,
            `category` TEXT NOT NULL,
            `station` TEXT NOT NULL,
            `course` TEXT NOT NULL,
            `pricePaise` INTEGER NOT NULL,
            `gstBps` INTEGER NOT NULL,
            `isVeg` INTEGER NOT NULL,
            `isJainAvailable` INTEGER NOT NULL,
            `isFavorite` INTEGER NOT NULL,
            `isSoldOut` INTEGER NOT NULL,
            `remainingQty` INTEGER,
            `scheduledReturnTime` TEXT,
            `allergens` TEXT NOT NULL,
            `pairingHint` TEXT NOT NULL,
            `thumbnailKey` TEXT NOT NULL,
            `updatedAtMillis` INTEGER NOT NULL,
            `imageUrl` TEXT,
            `thumbUrl` TEXT,
            PRIMARY KEY(`restaurantId`, `id`)
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          INSERT INTO `menu_items_v5` (
            id, restaurantId, nameEn, nameHi, category, station, course, pricePaise, gstBps,
            isVeg, isJainAvailable, isFavorite, isSoldOut, remainingQty, scheduledReturnTime,
            allergens, pairingHint, thumbnailKey, updatedAtMillis, imageUrl, thumbUrl
          )
          SELECT
            id, restaurantId, nameEn, nameHi, category, station, course, pricePaise, gstBps,
            isVeg, isJainAvailable, isFavorite, isSoldOut, remainingQty, scheduledReturnTime,
            allergens, pairingHint, thumbnailKey, updatedAtMillis, NULL, NULL
          FROM `menu_items`
          """.trimIndent()
        )
        db.execSQL("DROP TABLE `menu_items`")
        db.execSQL("ALTER TABLE `menu_items_v5` RENAME TO `menu_items`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_menu_items_restaurantId` ON `menu_items` (`restaurantId`)")

        // 4. menu_modifiers
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `menu_modifiers_v5` (
            `id` TEXT NOT NULL,
            `restaurantId` TEXT NOT NULL,
            `nameEn` TEXT NOT NULL,
            `nameHi` TEXT NOT NULL,
            `pricePaise` INTEGER NOT NULL,
            `isSoldOut` INTEGER NOT NULL,
            `groupName` TEXT NOT NULL,
            PRIMARY KEY(`restaurantId`, `id`)
          )
          """.trimIndent()
        )
        db.execSQL("INSERT INTO `menu_modifiers_v5` SELECT id, restaurantId, nameEn, nameHi, pricePaise, isSoldOut, groupName FROM `menu_modifiers`")
        db.execSQL("DROP TABLE `menu_modifiers`")
        db.execSQL("ALTER TABLE `menu_modifiers_v5` RENAME TO `menu_modifiers`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_menu_modifiers_restaurantId` ON `menu_modifiers` (`restaurantId`)")

        // 5. order_lines
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `order_lines_v5` (
            `id` TEXT NOT NULL,
            `restaurantId` TEXT NOT NULL,
            `tableId` TEXT NOT NULL,
            `tableNumber` INTEGER NOT NULL,
            `menuItemId` TEXT NOT NULL,
            `dishNameEn` TEXT NOT NULL,
            `dishNameHi` TEXT NOT NULL,
            `thumbnailKey` TEXT NOT NULL,
            `station` TEXT NOT NULL,
            `course` TEXT NOT NULL,
            `seatNumber` INTEGER NOT NULL,
            `quantityDelta` INTEGER NOT NULL,
            `unitPricePaise` INTEGER NOT NULL,
            `gstBps` INTEGER NOT NULL,
            `modifiersSummary` TEXT NOT NULL,
            `status` TEXT NOT NULL,
            `instructions` TEXT NOT NULL,
            `allergyFlags` TEXT NOT NULL,
            `waiterId` TEXT NOT NULL,
            `waiterName` TEXT NOT NULL,
            `tableSection` TEXT NOT NULL,
            `createdAtMillis` INTEGER NOT NULL,
            `firedAtMillis` INTEGER,
            `readyAtMillis` INTEGER,
            `servedAtMillis` INTEGER,
            `syncStatus` TEXT NOT NULL,
            PRIMARY KEY(`restaurantId`, `id`)
          )
          """.trimIndent()
        )
        db.execSQL("INSERT INTO `order_lines_v5` SELECT id, restaurantId, tableId, tableNumber, menuItemId, dishNameEn, dishNameHi, thumbnailKey, station, course, seatNumber, quantityDelta, unitPricePaise, gstBps, modifiersSummary, status, instructions, allergyFlags, waiterId, waiterName, tableSection, createdAtMillis, firedAtMillis, readyAtMillis, servedAtMillis, syncStatus FROM `order_lines`")
        db.execSQL("DROP TABLE `order_lines`")
        db.execSQL("ALTER TABLE `order_lines_v5` RENAME TO `order_lines`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_order_lines_restaurantId_tableId` ON `order_lines` (`restaurantId`, `tableId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_order_lines_tableId` ON `order_lines` (`tableId`)")

        // 6. qr_orders
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `qr_orders_v5` (
            `id` TEXT NOT NULL,
            `restaurantId` TEXT NOT NULL,
            `tableId` TEXT NOT NULL,
            `tableNumber` INTEGER NOT NULL,
            `guestLabel` TEXT NOT NULL,
            `itemsSummary` TEXT NOT NULL,
            `serializedItems` TEXT NOT NULL,
            `totalAmountPaise` INTEGER NOT NULL,
            `estimatedMinutes` INTEGER NOT NULL,
            `status` TEXT NOT NULL,
            `createdAtMillis` INTEGER NOT NULL,
            PRIMARY KEY(`restaurantId`, `id`)
          )
          """.trimIndent()
        )
        db.execSQL("INSERT INTO `qr_orders_v5` SELECT id, restaurantId, tableId, tableNumber, guestLabel, itemsSummary, serializedItems, totalAmountPaise, estimatedMinutes, status, createdAtMillis FROM `qr_orders`")
        db.execSQL("DROP TABLE `qr_orders`")
        db.execSQL("ALTER TABLE `qr_orders_v5` RENAME TO `qr_orders`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_qr_orders_restaurantId_status` ON `qr_orders` (`restaurantId`, `status`)")

        // 7. service_alerts
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `service_alerts_v5` (
            `id` TEXT NOT NULL,
            `restaurantId` TEXT NOT NULL,
            `tableId` TEXT NOT NULL,
            `tableNumber` INTEGER NOT NULL,
            `type` TEXT NOT NULL,
            `titleEn` TEXT NOT NULL,
            `titleHi` TEXT NOT NULL,
            `details` TEXT NOT NULL,
            `targetWaiterId` TEXT,
            `targetWaiterName` TEXT NOT NULL,
            `escalatedTo` TEXT,
            `escalationLevel` INTEGER NOT NULL,
            `createdAtMillis` INTEGER NOT NULL,
            `acceptedAtMillis` INTEGER,
            `resolvedAtMillis` INTEGER,
            `responseTimeSec` INTEGER,
            PRIMARY KEY(`restaurantId`, `id`)
          )
          """.trimIndent()
        )
        db.execSQL("INSERT INTO `service_alerts_v5` SELECT id, restaurantId, tableId, tableNumber, type, titleEn, titleHi, details, targetWaiterId, targetWaiterName, escalatedTo, escalationLevel, createdAtMillis, acceptedAtMillis, resolvedAtMillis, responseTimeSec FROM `service_alerts`")
        db.execSQL("DROP TABLE `service_alerts`")
        db.execSQL("ALTER TABLE `service_alerts_v5` RENAME TO `service_alerts`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_alerts_restaurantId_resolvedAtMillis` ON `service_alerts` (`restaurantId`, `resolvedAtMillis`)")

        // 8. cancellation_logs
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `cancellation_logs_v5` (
            `id` TEXT NOT NULL,
            `restaurantId` TEXT NOT NULL,
            `orderLineId` TEXT NOT NULL,
            `tableNumber` INTEGER NOT NULL,
            `dishName` TEXT NOT NULL,
            `quantity` INTEGER NOT NULL,
            `wasCookingStarted` INTEGER NOT NULL,
            `reason` TEXT NOT NULL,
            `approverName` TEXT NOT NULL,
            `kitchenStatus` TEXT NOT NULL,
            `wastageCostPaise` INTEGER NOT NULL,
            `createdAtMillis` INTEGER NOT NULL,
            PRIMARY KEY(`restaurantId`, `id`)
          )
          """.trimIndent()
        )
        db.execSQL("INSERT INTO `cancellation_logs_v5` SELECT id, restaurantId, orderLineId, tableNumber, dishName, quantity, wasCookingStarted, reason, approverName, kitchenStatus, wastageCostPaise, createdAtMillis FROM `cancellation_logs`")
        db.execSQL("DROP TABLE `cancellation_logs`")
        db.execSQL("ALTER TABLE `cancellation_logs_v5` RENAME TO `cancellation_logs`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_cancellation_logs_restaurantId` ON `cancellation_logs` (`restaurantId`)")

        // 9. bill_settlements
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `bill_settlements_v5` (
            `id` TEXT NOT NULL,
            `restaurantId` TEXT NOT NULL,
            `tableId` TEXT NOT NULL,
            `tableNumber` INTEGER NOT NULL,
            `waiterName` TEXT NOT NULL,
            `subtotalPaise` INTEGER NOT NULL,
            `gstPaise` INTEGER NOT NULL,
            `serviceChargePaise` INTEGER NOT NULL,
            `voluntaryTipPaise` INTEGER NOT NULL,
            `totalPaidPaise` INTEGER NOT NULL,
            `splitSummary` TEXT NOT NULL,
            `paymentMethod` TEXT NOT NULL,
            `turnTimeMinutes` INTEGER NOT NULL,
            `settledAtMillis` INTEGER NOT NULL,
            PRIMARY KEY(`restaurantId`, `id`)
          )
          """.trimIndent()
        )
        db.execSQL("INSERT INTO `bill_settlements_v5` SELECT id, restaurantId, tableId, tableNumber, waiterName, subtotalPaise, gstPaise, serviceChargePaise, voluntaryTipPaise, totalPaidPaise, splitSummary, paymentMethod, turnTimeMinutes, settledAtMillis FROM `bill_settlements`")
        db.execSQL("DROP TABLE `bill_settlements`")
        db.execSQL("ALTER TABLE `bill_settlements_v5` RENAME TO `bill_settlements`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_bill_settlements_restaurantId` ON `bill_settlements` (`restaurantId`)")
      }
    }

    fun getInstance(context: Context): ServeDeskDatabase {
      return INSTANCE ?: synchronized(this) {
        INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
      }
    }

    private fun buildDatabase(context: Context): ServeDeskDatabase {
      return Room.databaseBuilder(context, ServeDeskDatabase::class.java, "servedesk_wal.db")
        .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
        .addCallback(
          object : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
              super.onOpen(db)
              db.execSQL("PRAGMA synchronous = FULL;")
            }
          }
        )
        .build()
    }
  }
}
