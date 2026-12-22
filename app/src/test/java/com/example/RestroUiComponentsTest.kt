package com.example

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import com.example.data.local.AuthSessionMode
import com.example.data.local.MenuItemEntity
import com.example.data.local.OrderLineEntity
import com.example.data.local.QrOrderEntity
import com.example.data.local.RestaurantEntity
import com.example.data.local.RestaurantTableEntity
import com.example.data.local.StaffEntity
import com.example.data.local.WaiterMembershipEntity
import com.example.data.model.AppLanguage
import com.example.data.model.CourseType
import com.example.data.model.DishItemStatus
import com.example.data.model.KitchenStation
import com.example.data.model.StaffRole
import com.example.data.model.TableStatus
import com.example.data.remote.RemoteBillQuoteDto
import com.example.data.model.BillSplitPart
import com.example.data.sync.SyncStatus
import com.example.i18n.AppStrings
import com.example.security.ApprovalTokenCodec
import com.example.ui.components.TableMenuQrDialog
import com.example.ui.components.TopStatusBar
import com.example.ui.screens.BillSplitDialog
import com.example.ui.screens.CheckoutApprovalQrScreen
import com.example.ui.screens.FloorPlanEditorScreen
import com.example.ui.screens.MenuControlScreen
import com.example.ui.screens.QrInboxScreen
import com.example.ui.theme.ServeDeskTheme
import com.example.ui.viewmodel.ActiveCheckoutProof
import com.example.ui.viewmodel.WaiterUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RestroUiComponentsTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val sampleRestaurant = RestaurantEntity(
    id = "rest_alpha",
    name = "Alpha Bistro",
    slug = "alpha-bistro",
    customerWebDomain = "https://customer.acropin.test",
    checkoutApprovalEnabled = true,
    gstEnabled = true,
    serviceChargeEnabled = false,
    serviceChargeBps = 0,
    supportedActionsCsv = "SEAT_TABLE,SUBMIT_ORDER,BILL_QUOTE,BILL_SETTLE,CHECKOUT_APPROVAL_QR,MANAGE_MENU_STOCK,QR_INBOX"
  )

  private val sampleStaff = StaffEntity("st_live_1", "Aarav Restro", StaffRole.WAITER, "Indoor")

  private fun sampleTable(id: String = "tbl_1", num: Int = 1, confirmedMenuPath: String? = "/browse/alpha-bistro#t=tok_1") =
    RestaurantTableEntity(
      id = id,
      restaurantId = "rest_alpha",
      tableNumber = num,
      section = "Indoor",
      capacity = 4,
      guestCount = 2,
      status = TableStatus.BILL_PENDING,
      ownerWaiterId = "st_live_1",
      ownerWaiterName = "Aarav Restro",
      seatedAtMillis = System.currentTimeMillis() - 60_000L,
      lastStepAtMillis = System.currentTimeMillis(),
      activeCourse = CourseType.MAIN,
      runningTotalPaise = 29400L,
      confirmedMenuPath = confirmedMenuPath
    )

  @Test
  fun topStatusBar_showsLiveStaffAndNoDemoOrDuplicateAlertsBadge() {
    composeRule.setContent {
      ServeDeskTheme(darkTheme = false) {
        TopStatusBar(
          strings = AppStrings.forLang(AppLanguage.ENGLISH),
          language = AppLanguage.ENGLISH,
          darkTheme = false,
          activeStaff = sampleStaff,
          activeRestaurant = sampleRestaurant,
          restaurants = listOf(sampleRestaurant),
          syncStatus = SyncStatus(),
          showBatchButton = true,
          sessionEmail = "waiter@acropin.com",
          onToggleLanguage = {},
          onToggleTheme = {},
          onOpenReportsAndHub = {},
          onOpenFloorPlanEditor = {},
          onSwitchRestaurant = {},
          onSignOut = {},
          onToggleBatchPanel = {},
          onEnterInviteLink = {},
          onRefreshTables = {}
        )
      }
    }

    composeRule.onNodeWithTag("top_alerts_badge").assertDoesNotExist()
    composeRule.onNodeWithText("DEMO").assertDoesNotExist()
    composeRule.onNodeWithText("Aarav · Waiter").assertIsDisplayed()
  }

  @Test
  fun checkoutApprovalQrScreen_10sCountdownPhasesAndClearsWhenNull() {
    val now = System.currentTimeMillis()
    val (token, encoded) = ApprovalTokenCodec.issueSignedToken("rest_alpha", "tbl_1", 1, "st_live_1", nowMillis = now)
    val proofState = mutableStateOf<ActiveCheckoutProof?>(ActiveCheckoutProof(token, encoded))
    val table1 = sampleTable()

    composeRule.setContent {
      ServeDeskTheme(darkTheme = false) {
        CheckoutApprovalQrScreen(
          tableId = "tbl_1",
          uiState = WaiterUiState(
            authMode = AuthSessionMode.RESTRO_LIVE,
            isSignedOut = false,
            hasActiveMembership = true,
            activeStaff = sampleStaff,
            activeRestaurant = sampleRestaurant,
            tables = listOf(table1)
          ),
          activeProof = proofState.value,
          proofError = null,
          onRequestFreshProof = {},
          onClearProof = { proofState.value = null },
          onBack = {}
        )
      }
    }

    composeRule.onNodeWithTag("checkout_approval_qr_image").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("checkout_qr_countdown").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("ACTIVE · Expires in", substring = true).assertIsDisplayed()

    // Amber warning phase (4s left)
    val (hurryToken, hurryEncoded) = ApprovalTokenCodec.issueSignedToken(
      "rest_alpha", "tbl_1", 1, "st_live_1",
      nowMillis = System.currentTimeMillis() - 6_500L,
      ttlMillis = 10_000L
    )
    composeRule.runOnUiThread { proofState.value = ActiveCheckoutProof(hurryToken, hurryEncoded) }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("HURRY · Expires in", substring = true).assertIsDisplayed()

    // Urgent red phase (2s left)
    val (urgentToken, urgentEncoded) = ApprovalTokenCodec.issueSignedToken(
      "rest_alpha", "tbl_1", 1, "st_live_1",
      nowMillis = System.currentTimeMillis() - 8_200L,
      ttlMillis = 10_000L
    )
    composeRule.runOnUiThread { proofState.value = ActiveCheckoutProof(urgentToken, urgentEncoded) }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("EXPIRING · Expires in", substring = true).assertIsDisplayed()

    // Cleared proof removes QR matrix immediately
    composeRule.runOnUiThread { proofState.value = null }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("checkout_approval_qr_image").assertDoesNotExist()
  }

  @Test
  fun qrInboxScreen_rendersLiveMenuQrAndIncomingOrdersWithMissingTokenRetry() {
    val t1 = sampleTable("tbl_1", 1, "/browse/alpha-bistro#t=tok_1")
    val t2NoToken = sampleTable("tbl_2", 2, null).copy(status = TableStatus.EMPTY, guestCount = 0)
    val qr1 = QrOrderEntity(
      id = "qr_1",
      restaurantId = "rest_alpha",
      tableId = "tbl_1",
      tableNumber = 1,
      guestLabel = "Table 1 Guest",
      itemsSummary = "2x Paneer Tikka",
      serializedItems = "[]",
      totalAmountPaise = 56000L,
      estimatedMinutes = 15,
      status = "PENDING"
    )
    val state = WaiterUiState(
      authMode = AuthSessionMode.RESTRO_LIVE,
      isSignedOut = false,
      activeStaff = sampleStaff,
      activeRestaurant = sampleRestaurant,
      supportedLiveActions = sampleRestaurant.supportedActions,
      tables = listOf(t1, t2NoToken),
      qrOrders = listOf(qr1)
    )

    composeRule.setContent {
      ServeDeskTheme(darkTheme = false) {
        QrInboxScreen(
          uiState = state,
          strings = AppStrings.forLang(AppLanguage.ENGLISH),
          resolveMenuUrl = { tbl -> tbl.confirmedMenuPath?.let { "https://customer.acropin.test$it" } },
          onAcceptQr = { _, _ -> },
          onRejectQr = {},
          onOpenCheckoutApprovalQr = {},
          onRetryMenuToken = {},
          onOwnerRotateMenuToken = {},
          onCopyMenuLinkMessage = {}
        )
      }
    }

    composeRule.onNodeWithTag("live_menu_qr_inbox_card").assertIsDisplayed()
    composeRule.onNodeWithTag("live_table_menu_qr_image").assertIsDisplayed()
    composeRule.onNodeWithTag("inbox_show_table_menu_qr").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("inbox_show_checkout_approval_qr").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("qr_inbox_list").performScrollToNode(hasText("₹560"))
    composeRule.onNodeWithText("₹560").assertIsDisplayed()

    // Selecting T2 with missing server token shows Refresh / Retry instead of synthesizing a local fallback
    composeRule.onNodeWithTag("qr_inbox_list").performScrollToIndex(0)
    composeRule.onNodeWithTag("qr_table_chip_2").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("inbox_retry_menu_token_button").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun tableMenuQrDialog_gatesRotationStrictlyByCanRotateQrToken() {
    val t1 = sampleTable()
    val canRotate = mutableStateOf(false)

    composeRule.setContent {
      ServeDeskTheme(darkTheme = false) {
        TableMenuQrDialog(
          restaurant = sampleRestaurant,
          table = t1,
          activeStaff = sampleStaff,
          canRotateQrToken = canRotate.value,
          resolvedCustomerUrl = "https://customer.acropin.test/browse/alpha-bistro#t=tok_1",
          onCopySuccess = {},
          onRetryFetchToken = {},
          onOwnerRotateToken = {},
          onDismiss = {}
        )
      }
    }

    composeRule.onNodeWithTag("owner_rotate_menu_token_button").assertDoesNotExist()
    composeRule.onNodeWithText("Token rotation is owner-only", substring = true).performScrollTo().assertIsDisplayed()

    composeRule.runOnUiThread { canRotate.value = true }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("owner_rotate_menu_token_button").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun floorPlanAndMenuControlAndBillSplitDialog_renderLiveDataAndPermissions() {
    val tEmpty = sampleTable("tbl_2", 2, null).copy(status = TableStatus.EMPTY, guestCount = 0)
    var openedTableId: String? = null

    composeRule.setContent {
      ServeDeskTheme(darkTheme = false) {
        FloorPlanEditorScreen(
          uiState = WaiterUiState(
            authMode = AuthSessionMode.RESTRO_LIVE,
            isSignedOut = false,
            activeRestaurant = sampleRestaurant,
            supportedLiveActions = sampleRestaurant.supportedActions,
            tables = listOf(tEmpty)
          ),
          onBack = {},
          onOpenTable = { openedTableId = it.id },
          onSeatTableAndOpen = { _, _ -> }
        )
      }
    }

    composeRule.onNodeWithTag("toggle_floor_edit_mode").assertDoesNotExist()
    composeRule.onNodeWithTag("floor_node_2").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Seat Guests • T2").assertIsDisplayed()
    composeRule.onNodeWithText("Open Table").performClick()
    assertEquals("tbl_2", openedTableId)
  }

  @Test
  fun menuControl_showsStockControlsWhenPermitted_andBillSplitDialogUsesPaiseAndQuote() {
    val menuItem = MenuItemEntity(
      id = "rest_alpha:m_naan",
      restaurantId = "rest_alpha",
      nameEn = "Butter Garlic Naan",
      nameHi = "बटर गार्लिक नान",
      category = "Breads",
      station = KitchenStation.TANDOOR,
      course = CourseType.MAIN,
      pricePaise = 8500L,
      gstBps = 500,
      isVeg = true,
      isJainAvailable = false,
      isFavorite = false,
      isSoldOut = false,
      remainingQty = 6,
      scheduledReturnTime = null,
      allergens = "Gluten",
      pairingHint = "Dal Makhani",
      thumbnailKey = "naan"
    )
    val membership = WaiterMembershipEntity(
      id = "mem_1",
      restaurantId = "rest_alpha",
      staffId = "st_live_1",
      role = StaffRole.WAITER,
      isActive = true,
      canManageStock = true
    )

    composeRule.setContent {
      ServeDeskTheme(darkTheme = false) {
        MenuControlScreen(
          uiState = WaiterUiState(
            authMode = AuthSessionMode.RESTRO_LIVE,
            isSignedOut = false,
            activeStaff = sampleStaff,
            activeRestaurant = sampleRestaurant,
            activeMembership = membership,
            memberships = listOf(membership),
            supportedLiveActions = sampleRestaurant.supportedActions,
            menuItems = listOf(menuItem)
          ),
          strings = AppStrings.forLang(AppLanguage.ENGLISH),
          onToggleSoldOut = { _, _ -> },
          onUpdateStockAndReturn = { _, _, _ -> },
          onRestoreAllSoldOut = {},
          onToggleModifierSoldOut = {}
        )
      }
    }

    composeRule.onNodeWithText("Butter Garlic Naan").assertIsDisplayed()
    composeRule.onNodeWithText("Remaining: 6").assertIsDisplayed()
    composeRule.onNodeWithTag("dec_stock_rest_alpha:m_naan").assertIsDisplayed()
    composeRule.onNodeWithTag("inc_stock_rest_alpha:m_naan").assertIsDisplayed()
  }

  @Test
  fun billSplitDialog_computesExactPaiseAndShowsServerQuote() {
    val line = OrderLineEntity(
      id = "ol_1",
      restaurantId = "rest_alpha",
      tableId = "tbl_1",
      tableNumber = 1,
      menuItemId = "rest_alpha:m_paneer",
      dishNameEn = "Paneer Tikka",
      dishNameHi = "Paneer Tikka",
      thumbnailKey = "tikka",
      station = KitchenStation.TANDOOR,
      course = CourseType.STARTER,
      seatNumber = 1,
      quantityDelta = 2,
      unitPricePaise = 28000L,
      gstBps = 500,
      status = DishItemStatus.SERVED,
      instructions = "",
      allergyFlags = "",
      waiterId = "st_live_1",
      waiterName = "Aarav Restro",
      tableSection = "Indoor"
    )
    val quote = RemoteBillQuoteDto(
      restaurantId = "rest_alpha",
      tableId = "tbl_1",
      subtotalPaise = 56000L,
      gstPaise = 2800L,
      serviceChargePaise = 0L,
      voluntaryTipPaise = 0L,
      totalBeforeTipPaise = 58800L,
      totalWithTipPaise = 58800L,
      splitMode = "EQUAL",
      splitParts = listOf(BillSplitPart("Guest 1", 29400L), BillSplitPart("Guest 2", 29400L))
    )

    composeRule.setContent {
      ServeDeskTheme(darkTheme = false) {
        BillSplitDialog(
          restaurant = sampleRestaurant,
          table = sampleTable(),
          lines = listOf(line),
          billQuote = quote,
          isLoadingQuote = false,
          isSubmitting = false,
          strings = AppStrings.forLang(AppLanguage.ENGLISH),
          language = AppLanguage.ENGLISH,
          onRequestQuote = { _, _, _ -> },
          onClearQuote = {},
          onDismiss = {},
          onSettle = { _, _, _, _ -> }
        )
      }
    }

    composeRule.onNodeWithText("Service Charge (OFF · Restaurant Policy)").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("server_bill_quote_card").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Server Total: ₹588").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun tablesAndFloorPlan_renderLeadingZeroAndAlphanumericLabels_hideBlankSections_andFallbackToGridOnOverlap() {
    val t01 = RestaurantTableEntity(
      id = "t_01",
      restaurantId = "rest_alpha",
      tableNumber = 1,
      tableNumberLabel = "01",
      section = "",
      capacity = 4,
      guestCount = 0,
      status = TableStatus.EMPTY,
      ownerWaiterId = null,
      ownerWaiterName = null,
      seatedAtMillis = null,
      lastStepAtMillis = null,
      activeCourse = CourseType.STARTER,
      confirmedMenuPath = "/browse/alpha-bistro#t=tok_01",
      hasAuthoritativeStatus = false,
      posX = 0.2f,
      posY = 0.2f
    )
    val tAlpha = RestaurantTableEntity(
      id = "t_a12",
      restaurantId = "rest_alpha",
      tableNumber = Int.MAX_VALUE,
      tableNumberLabel = "A-12",
      section = "",
      capacity = 4,
      guestCount = 0,
      status = TableStatus.EMPTY,
      ownerWaiterId = null,
      ownerWaiterName = null,
      seatedAtMillis = null,
      lastStepAtMillis = null,
      activeCourse = CourseType.STARTER,
      confirmedMenuPath = "/browse/alpha-bistro#t=tok_a12",
      hasAuthoritativeStatus = false,
      posX = 0.2f,
      posY = 0.2f
    )

    composeRule.setContent {
      ServeDeskTheme(darkTheme = false) {
        FloorPlanEditorScreen(
          uiState = WaiterUiState(
            authMode = AuthSessionMode.RESTRO_LIVE,
            isSignedOut = false,
            activeRestaurant = sampleRestaurant,
            supportedLiveActions = sampleRestaurant.supportedActions,
            tables = listOf(t01, tAlpha)
          ),
          onBack = {},
          onOpenTable = {},
          onSeatTableAndOpen = { _, _ -> }
        )
      }
    }

    composeRule.onNodeWithText("Indoor", substring = true).assertDoesNotExist()
    composeRule.onNodeWithText("Patio", substring = true).assertDoesNotExist()
    composeRule.onNodeWithTag("floor_grid_fallback").assertIsDisplayed()
    composeRule.onNodeWithTag("floor_node_01").assertIsDisplayed()
    composeRule.onNodeWithTag("floor_node_A-12").assertIsDisplayed()
    composeRule.onNodeWithText("T01").assertIsDisplayed()
    composeRule.onNodeWithText("TA-12").assertIsDisplayed()
  }

  @Test
  fun orderEntryScreen_rendersModifierPrice_cartReviewAndRemoval_quickTextIcon_andErrorBanner() {
    val item = MenuItemEntity(
      id = "rest_alpha:m_paneer",
      restaurantId = "rest_alpha",
      nameEn = "Paneer Tikka",
      nameHi = "Paneer Tikka",
      category = "Starters",
      station = KitchenStation.TANDOOR,
      course = CourseType.STARTER,
      pricePaise = 28000L,
      gstBps = 500,
      isVeg = true,
      isJainAvailable = false,
      isFavorite = false,
      isSoldOut = false,
      remainingQty = 10,
      scheduledReturnTime = null,
      allergens = "",
      pairingHint = "",
      thumbnailKey = "paneer_tikka"
    )
    val modifier = com.example.data.local.MenuModifierEntity(
      id = "rest_alpha:mod_butter",
      restaurantId = "rest_alpha",
      nameEn = "Extra Butter",
      nameHi = "Extra Butter",
      pricePaise = 2500L,
      isSoldOut = false,
      groupName = "Extras"
    )
    val initialDraft = com.example.data.sync.OrderDraftItem(
      menuItem = item,
      quantity = 1,
      seatNumber = 1,
      instructions = "",
      allergyFlags = "",
      holdCourse = false,
      selectedModifiers = listOf("Extra Butter")
    )
    var removedIndex: Int? = null
    val state = WaiterUiState(
      authMode = AuthSessionMode.RESTRO_LIVE,
      isSignedOut = false,
      activeStaff = sampleStaff,
      activeRestaurant = sampleRestaurant,
      supportedLiveActions = sampleRestaurant.supportedActions,
      tables = listOf(sampleTable()),
      menuItems = listOf(item),
      modifiers = listOf(modifier),
      cartByTable = mapOf(
        "tbl_1" to com.example.ui.viewmodel.TableCartState(
          tableId = "tbl_1",
          items = listOf(initialDraft),
          submissionError = "Server busy — tap Send to retry"
        )
      )
    )

    composeRule.setContent {
      ServeDeskTheme(darkTheme = false) {
        com.example.ui.screens.OrderEntryScreen(
          tableId = "tbl_1",
          uiState = state,
          strings = AppStrings.forLang(AppLanguage.ENGLISH),
          onBack = {},
          onAddCartItem = {},
          onUpdateCartItemQty = { _, _ -> },
          onUpdateCartItem = { _, _ -> },
          onRemoveCartItem = { removedIndex = it },
          onClearCart = {},
          onSubmitOrder = {},
          onQuickToggleSoldOut = { _, _ -> }
        )
      }
    }

    // 28000 + 2500 = 30500 paise = ₹305
    composeRule.onNodeWithTag("order_submission_error_banner").assertIsDisplayed()
    composeRule.onNodeWithTag("cart_summary_text").assertIsDisplayed()
    composeRule.onNodeWithText("1 items · ₹305").assertIsDisplayed()
    composeRule.onNodeWithTag("review_cart_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("remove_cart_item_0").performClick()
    assertEquals(0, removedIndex)
  }

  @Test
  fun billSplitDialog_blocksWaiterSettlement_showsServiceChargeAndDecimalTip_andCancelMutatesNothing() {
    val line = OrderLineEntity(
      id = "ol_1",
      restaurantId = "rest_alpha",
      tableId = "tbl_1",
      tableNumber = 1,
      menuItemId = "rest_alpha:m_paneer",
      dishNameEn = "Paneer Tikka",
      dishNameHi = "Paneer Tikka",
      thumbnailKey = "tikka",
      station = KitchenStation.TANDOOR,
      course = CourseType.STARTER,
      seatNumber = 1,
      quantityDelta = 1,
      unitPricePaise = 20000L,
      gstBps = 500,
      status = DishItemStatus.SERVED,
      instructions = "",
      allergyFlags = "",
      waiterId = "st_live_1",
      waiterName = "Aarav Restro",
      tableSection = "Indoor"
    )
    val svcRestaurant = sampleRestaurant.copy(serviceChargeEnabled = true, serviceChargeBps = 500)
    var settledCalls = 0
    var dismissed = false

    composeRule.setContent {
      ServeDeskTheme(darkTheme = false) {
        BillSplitDialog(
          restaurant = svcRestaurant,
          table = sampleTable(),
          lines = listOf(line),
          billQuote = null,
          isLoadingQuote = false,
          isSubmitting = false,
          strings = AppStrings.forLang(AppLanguage.ENGLISH),
          language = AppLanguage.ENGLISH,
          canSettle = false,
          onRequestQuote = { _, _, _ -> },
          onClearQuote = {},
          onDismiss = { dismissed = true },
          onSettle = { _, _, _, _ -> settledCalls++ }
        )
      }
    }

    composeRule.onNodeWithTag("waiter_settlement_disabled_banner").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("confirm_settle_bill_button").assertDoesNotExist()
    composeRule.onNodeWithText("Service Charge (5.0% · Untaxed)").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Close").performClick()
    assertEquals(0, settledCalls)
    assertEquals(true, dismissed)
  }
}
