package com.example.data.local

import androidx.room.TypeConverter
import com.example.data.model.AlertType
import com.example.data.model.CourseType
import com.example.data.model.DishItemStatus
import com.example.data.model.KitchenCancelStatus
import com.example.data.model.KitchenStation
import com.example.data.model.StaffRole
import com.example.data.model.TableStatus

class ServeDeskConverters {
  @TypeConverter fun fromStaffRole(v: StaffRole): String = v.name
  @TypeConverter fun toStaffRole(v: String): StaffRole =
    runCatching { StaffRole.valueOf(v) }.getOrDefault(StaffRole.UNKNOWN)

  @TypeConverter fun fromTableStatus(v: TableStatus): String = v.name
  @TypeConverter fun toTableStatus(v: String): TableStatus =
    runCatching { TableStatus.valueOf(v) }.getOrDefault(TableStatus.EMPTY)

  @TypeConverter fun fromDishStatus(v: DishItemStatus): String = v.name
  @TypeConverter fun toDishStatus(v: String): DishItemStatus =
    runCatching { DishItemStatus.valueOf(v) }.getOrDefault(DishItemStatus.RECEIVED)

  @TypeConverter fun fromCourseType(v: CourseType): String = v.name
  @TypeConverter fun toCourseType(v: String): CourseType =
    runCatching { CourseType.valueOf(v) }.getOrDefault(CourseType.MAIN)

  @TypeConverter fun fromStation(v: KitchenStation): String = v.name
  @TypeConverter fun toStation(v: String): KitchenStation =
    runCatching { KitchenStation.valueOf(v) }.getOrDefault(KitchenStation.INDIAN_CURRY)

  @TypeConverter fun fromAlertType(v: AlertType): String = v.name
  @TypeConverter fun toAlertType(v: String): AlertType =
    runCatching { AlertType.valueOf(v) }.getOrDefault(AlertType.CALL_WAITER)

  @TypeConverter fun fromCancelStatus(v: KitchenCancelStatus): String = v.name
  @TypeConverter fun toCancelStatus(v: String): KitchenCancelStatus =
    runCatching { KitchenCancelStatus.valueOf(v) }.getOrDefault(KitchenCancelStatus.PENDING_KITCHEN)
}
