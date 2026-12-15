package com.example.data.model

enum class AppLanguage(val code: String, val label: String) {
  ENGLISH("en", "EN"),
  HINDI("hi", "हिं")
}

enum class StaffRole(val labelEn: String, val labelHi: String) {
  WAITER("Waiter", "वेटर"),
  CAPTAIN("Captain", "कैप्टन"),
  MANAGER("Manager", "मैनेजर"),
  OWNER("Owner", "ओनर"),
  KITCHEN("Kitchen", "किचन"),
  CASHIER("Cashier", "कैशियर"),
  UNKNOWN("Unknown", "अज्ञात")
}

enum class TableStatus(val labelEn: String, val labelHi: String) {
  EMPTY("Empty", "खाली"),
  ORDER_PLACED("Order Placed", "ऑर्डर लगा"),
  BEING_COOKED("Being Cooked", "पक रहा है"),
  READY_TO_SERVE("Ready to Serve", "परोसने को तैयार"),
  BILL_PENDING("Bill Pending", "बिल बाकी")
}

enum class DishItemStatus(val labelEn: String, val labelHi: String) {
  HELD("Held", "होल्ड"),
  RECEIVED("Received", "मिला"),
  COOKING("Cooking", "पक रहा है"),
  READY("Ready", "तैयार"),
  SERVED("Served", "परोसा गया"),
  CANCELLED("Cancelled", "रद्द")
}

enum class CourseType(val labelEn: String, val labelHi: String) {
  STARTER("Starter", "स्टार्टर"),
  MAIN("Main Course", "मेन कोर्स"),
  BEVERAGE("Beverage", "पेय"),
  DESSERT("Dessert", "मिठाई")
}

enum class KitchenStation(val labelEn: String, val labelHi: String) {
  TANDOOR("Tandoor", "तंदूर"),
  INDIAN_CURRY("Curry", "करी"),
  CHINESE("Chinese", "चाइनीज़"),
  BAR("Bar", "बार"),
  DESSERT_BAR("Dessert", "डेज़र्ट")
}

enum class AlertType(val labelEn: String, val labelHi: String) {
  FOOD_READY("Food Ready", "खाना तैयार"),
  CALL_WAITER("Call Waiter", "वेटर बुलाया"),
  WATER("Water", "पानी"),
  BILL_REQUEST("Bill Request", "बिल मांग"),
  CUTLERY("Cutlery", "कटलरी"),
  ALLERGY_HELP("Allergy Help", "एलर्जी मदद"),
  CALL_MANAGER("Call Manager", "मैनेजर बुलाया"),
  PHYSICAL_BUTTON("Table Bell", "टेबल घंटी"),
  PACING_WARNING("Slow Table", "धीमी सेवा")
}

enum class SplitMode(val labelEn: String, val labelHi: String) {
  EQUAL("Equal Split", "बराबर बांटें"),
  BY_ITEM("By Item", "डिश के अनुसार"),
  CUSTOM_AMOUNT("Custom Amount", "कस्टम राशि"),
  BY_SEAT("By Seat", "सीट के अनुसार")
}

enum class PaymentMethod(val labelEn: String, val labelHi: String) {
  UPI("UPI", "यूपीआई"),
  CARD("Card", "कार्ड"),
  CASH("Cash", "नकद")
}

enum class KitchenCancelStatus(val labelEn: String, val labelHi: String) {
  PENDING_KITCHEN("Awaiting Kitchen", "किचन पुष्टि बाकी"),
  STOPPED_IN_TIME("Stopped in Time", "समय पर रोका गया"),
  TOO_LATE_WASTAGE("Too Late (Wastage)", "देर हो गई (वेस्टेज)")
}
