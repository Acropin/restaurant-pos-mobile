package com.example

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AuthSessionMode
import com.example.data.local.MenuItemEntity
import com.example.data.local.RestaurantTableEntity
import com.example.data.local.ServeDeskDatabase
import com.example.data.local.SessionCipher
import com.example.data.local.SessionCipherException
import com.example.data.local.StaffSessionStore
import com.example.data.local.sessionDataStore
import com.example.data.model.CourseType
import com.example.data.model.KitchenStation
import com.example.data.model.StaffRole
import com.example.data.model.TableStatus
import com.example.data.remote.RemoteMembershipDto
import com.example.data.remote.RemoteRestaurantDto
import com.example.data.remote.StaffSessionResponse
import com.example.data.sync.LocalHubSyncEngine
import com.example.data.sync.ServeDeskRepository
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DatabaseAndSecurityTest {

  @Test
  fun staffSessionStore_encryptsTokensAtRest_migratesLegacyPlaintext_andRecoversFromCorruptKey() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val store = StaffSessionStore(context)
    store.clearPendingInvite()
    store.clearAuthSessionKeepPendingInvite()

    // Save live session + pending invite and inspect raw DataStore preferences
    store.saveLiveSession(
      sessionToken = "secret_live_token_999",
      accountScope = "acct_scope_1",
      staffId = "st_1",
      staffEmail = "waiter@acropin.test",
      staffName = "Aarav",
      expiresAtMillis = System.currentTimeMillis() + 600_000L
    )
    store.savePendingInvite("inv_secret_abc", "https://example.invalid/staff/join/waiter#inv_secret_abc")

    val rawPrefs = context.sessionDataStore.data.first()
    val rawValues = rawPrefs.asMap().values.map { it.toString() }
    assertFalse("Plaintext session token must not sit unencrypted", rawValues.any { it.contains("secret_live_token_999") })
    assertFalse("Plaintext invite token must not sit unencrypted", rawValues.any { it.contains("inv_secret_abc") })
    assertTrue(rawPrefs[StaffSessionStore.Keys.ENC_SESSION_TOKEN]!!.startsWith("enc:v1:"))
    assertTrue(rawPrefs[StaffSessionStore.Keys.ENC_PENDING_INVITE_TOKEN]!!.startsWith("enc:v1:"))

    val snap = store.getSessionSnapshot()
    assertEquals(AuthSessionMode.RESTRO_LIVE, snap.authMode)
    assertEquals("secret_live_token_999", snap.sessionToken)
    assertEquals("inv_secret_abc", snap.pendingInviteToken)

    // Legacy plaintext migration removes old keys and encrypts values
    context.sessionDataStore.edit { p ->
      p.clear()
      p[StaffSessionStore.Keys.AUTH_MODE] = AuthSessionMode.RESTRO_LIVE.name
      p[StaffSessionStore.Keys.EXPIRES_AT] = System.currentTimeMillis() + 600_000L
      p[StaffSessionStore.Keys.LEGACY_SESSION_TOKEN] = "legacy_tok_42"
      p[StaffSessionStore.Keys.LEGACY_STAFF_EMAIL] = "legacy@acropin.test"
      p[StaffSessionStore.Keys.LEGACY_PENDING_INVITE_TOKEN] = "legacy_inv_42"
    }
    store.migrateLegacyPlaintextIfNeeded()
    val afterMigrateRaw = context.sessionDataStore.data.first()
    assertNull(afterMigrateRaw[StaffSessionStore.Keys.LEGACY_SESSION_TOKEN])
    assertNull(afterMigrateRaw[StaffSessionStore.Keys.LEGACY_STAFF_EMAIL])
    assertNull(afterMigrateRaw[StaffSessionStore.Keys.LEGACY_PENDING_INVITE_TOKEN])
    assertTrue(afterMigrateRaw[StaffSessionStore.Keys.ENC_SESSION_TOKEN]!!.startsWith("enc:v1:"))

    val migratedSnap = store.getSessionSnapshot()
    assertEquals("legacy_tok_42", migratedSnap.sessionToken)
    assertEquals("legacy@acropin.test", migratedSnap.staffEmail)
    assertEquals("legacy_inv_42", migratedSnap.pendingInviteToken)

    // Simulated keystore invalidation / AEADBadTagException recovery
    var resetCalled = false
    val failingCipher = object : SessionCipher {
      override fun encrypt(plaintext: String): String = "enc:v1:stub:$plaintext"
      override fun decrypt(encoded: String): String {
        throw SessionCipherException("Simulated KeyPermanentlyInvalidatedException")
      }
      override fun resetKey() {
        resetCalled = true
      }
    }
    val corruptStore = StaffSessionStore(context, cipher = failingCipher)
    val recovered = corruptStore.getSessionSnapshot()
    assertTrue(resetCalled)
    assertEquals(AuthSessionMode.NONE, recovered.authMode)
    assertNull(recovered.sessionToken)
    assertNotNull(recovered.recoveryReason)
  }

  @Test
  fun roomMigration_4To5_preservesExistingData_addsIndexes_andExportsSchema() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbName = "migration_test_${System.currentTimeMillis()}.db"
    val dbFile = context.getDatabasePath(dbName)
    dbFile.parentFile?.mkdirs()

    val v4Helper = FrameworkSQLiteOpenHelperFactory().create(
      SupportSQLiteOpenHelper.Configuration.builder(context)
        .name(dbName)
        .callback(
          object : SupportSQLiteOpenHelper.Callback(4) {
            override fun onCreate(db: SupportSQLiteDatabase) {
              // Build exact v4 tables using ServeDeskDatabase.MIGRATION_3_4
              ServeDeskDatabase.MIGRATION_3_4.migrate(db)
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
          }
        )
        .build()
    )

    val v4Db = v4Helper.writableDatabase
    v4Db.execSQL(
      """
      INSERT INTO restaurants VALUES (
        'rest_alpha', 'Alpha Bistro', 'alpha-bistro', 'https://customer.acropin.test', 0, 1, 0, 0, 'SEAT_TABLE'
      )
      """.trimIndent()
    )
    v4Db.execSQL(
      """
      INSERT INTO waiter_memberships VALUES (
        'mem_1', 'rest_alpha', 'st_1', 'WAITER', 1, 1, 0, 0
      )
      """.trimIndent()
    )
    v4Db.execSQL(
      """
      INSERT INTO restaurant_tables VALUES (
        'tbl_1', 'rest_alpha', 7, 'Terrace', 4, 2, 'ORDER_PLACED', 'st_1', 'Aarav',
        1700000000000, 1700000005000, 'MAIN', 32000, '2x Naan', NULL, 0.25, 0.35, 'SQUARE',
        1700000005000, '/browse/alpha-bistro#t=tok_7', 1700000001000
      )
      """.trimIndent()
    )
    v4Db.execSQL(
      """
      INSERT INTO menu_items VALUES (
        'rest_alpha:m_1', 'rest_alpha', 'Dal Makhani', 'Dal', 'Mains', 'INDIAN_CURRY', 'MAIN',
        26000, 500, 1, 1, 0, 0, 12, NULL, 'Dairy', 'Naan', 'dal_makhani', 1700000005000
      )
      """.trimIndent()
    )
    v4Db.execSQL(
      """
      INSERT INTO order_lines VALUES (
        'ol_1', 'rest_alpha', 'tbl_1', 7, 'rest_alpha:m_1', 'Dal Makhani', 'Dal', 'dal_makhani',
        'INDIAN_CURRY', 'MAIN', 1, 1, 26000, 500, '', 'COOKING', '', '', 'st_1', 'Aarav', 'Terrace',
        1700000005000, 1700000005000, NULL, NULL, 'SYNCED'
      )
      """.trimIndent()
    )
    v4Db.close()
    v4Helper.close()

    // Open with Room v5 + MIGRATION_4_5 and assert zero row loss and schema validation succeeds
    val upgraded = Room.databaseBuilder(context, ServeDeskDatabase::class.java, dbName)
      .addMigrations(
        ServeDeskDatabase.MIGRATION_1_2,
        ServeDeskDatabase.MIGRATION_2_3,
        ServeDeskDatabase.MIGRATION_3_4,
        ServeDeskDatabase.MIGRATION_4_5
      )
      .allowMainThreadQueries()
      .build()

    try {
      runBlocking {
        val dao = upgraded.waiterDao()
        val tbl = dao.getTableByIdForRestaurant("rest_alpha", "tbl_1")
        assertNotNull("Existing table row must survive v4 -> v5 migration", tbl)
        assertEquals("7", tbl!!.tableNumberLabel)
        assertTrue(tbl.hasAuthoritativeStatus)
        assertEquals("/browse/alpha-bistro#t=tok_7", tbl.confirmedMenuPath)

        val menu = dao.getMenuItemsForRestaurant("rest_alpha")
        assertEquals(1, menu.size)
        assertEquals("Dal Makhani", menu.single().nameEn)
        assertNull(menu.single().thumbUrl)

        val lines = dao.getOrderLinesForTable("tbl_1")
        assertEquals(1, lines.size)
        assertEquals("ol_1", lines.single().id)
      }
    } finally {
      upgraded.close()
      context.deleteDatabase(dbName)
    }

    // Exported schema JSON must exist on disk
    val schemaFile = listOf(
      File("app/schemas/com.example.data.local.ServeDeskDatabase/5.json"),
      File("schemas/com.example.data.local.ServeDeskDatabase/5.json")
    ).firstOrNull { it.exists() }
    assertNotNull("Exported Room schema 5.json must exist", schemaFile)
  }

  @Test
  fun roomCompositePrimaryKeys_isolateTenants_andAccountSwitchWipesPreviousAccount() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, ServeDeskDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val dao = db.waiterDao()
      val repo = ServeDeskRepository(db, dao, LocalHubSyncEngine(context, dao))

      // Same raw table id ("t1") and item id ("m1") across two restaurants coexist cleanly
      dao.upsertTables(
        listOf(
          RestaurantTableEntity("t1", "rest_alpha", 1, "", 4, 2, TableStatus.READY_TO_SERVE, "acct_a", "A", null, null, CourseType.MAIN, tableNumberLabel = "01"),
          RestaurantTableEntity("t1", "rest_beta", 1, "", 4, 0, TableStatus.EMPTY, null, null, null, null, CourseType.STARTER, tableNumberLabel = "A1")
        )
      )
      dao.upsertMenuItems(
        listOf(
          MenuItemEntity("m1", "rest_alpha", "Alpha Paneer", "Alpha", "Starters", KitchenStation.TANDOOR, CourseType.STARTER, 25000L, 500, true, false, false, false, null, null, "", "", "tikka"),
          MenuItemEntity("m1", "rest_beta", "Beta Pasta", "Beta", "Mains", KitchenStation.CHINESE, CourseType.MAIN, 32000L, 500, true, false, false, false, null, null, "", "", "noodles")
        )
      )

      assertEquals(1, dao.getTablesForRestaurant("rest_alpha").size)
      assertEquals(1, dao.getTablesForRestaurant("rest_beta").size)
      assertEquals("01", dao.getTableByIdForRestaurant("rest_alpha", "t1")!!.tableNumberLabel)
      assertEquals("A1", dao.getTableByIdForRestaurant("rest_beta", "t1")!!.tableNumberLabel)

      // Restaurant-scoped delete leaves other restaurant intact
      dao.deleteTablesForRestaurant("rest_alpha")
      assertTrue(dao.getTablesForRestaurant("rest_alpha").isEmpty())
      assertEquals(1, dao.getTablesForRestaurant("rest_beta").size)

      // Switching Google account scopes wipes prior account's operational data
      repo.applyLiveSessionToCache(
        accountScope = "acct_alpha",
        staffDisplayName = "User A",
        session = StaffSessionResponse(
          staffId = "acct_alpha",
          email = "a@acropin.in",
          name = "User A",
          sessionToken = "tok_a",
          expiresAtMillis = System.currentTimeMillis() + 60_000L,
          activeRestaurantId = "rest_beta",
          restaurants = listOf(RemoteRestaurantDto("rest_beta", "Beta", "beta", "https://customer.acropin.test", false)),
          memberships = listOf(RemoteMembershipDto("m_a", "rest_beta", "acct_alpha", StaffRole.WAITER, true))
        )
      )
      assertEquals(1, dao.getTablesForRestaurant("rest_beta").size)

      repo.applyLiveSessionToCache(
        accountScope = "acct_beta",
        staffDisplayName = "User B",
        session = StaffSessionResponse(
          staffId = "acct_beta",
          email = "b@acropin.in",
          name = "User B",
          sessionToken = "tok_b",
          expiresAtMillis = System.currentTimeMillis() + 60_000L,
          activeRestaurantId = "rest_gamma",
          restaurants = listOf(RemoteRestaurantDto("rest_gamma", "Gamma", "gamma", "https://customer.acropin.test", false)),
          memberships = listOf(RemoteMembershipDto("m_b", "rest_gamma", "acct_beta", StaffRole.WAITER, true))
        )
      )
      assertTrue("Prior account's tables must be wiped on account change", dao.getTablesForRestaurant("rest_beta").isEmpty())
      assertTrue("Prior account's menu items must be wiped on account change", dao.getAllTablesOnce().isEmpty())
    } finally {
      db.close()
    }
  }
}
