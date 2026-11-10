package com.example.data

data class ShiftDayAssignment(
    val weekIndex: Int, // 0 = Tuần 1, 1 = Tuần 2, ...
    val dayOfWeek: Int, // 1 = Thứ 2, 2 = Thứ 3, ..., 6 = Thứ 7, 7 = Chủ nhật
    val stationId: String? = null,
    val targetStationName: String = "", // "ca ngày", "ca đêm", "ngày nghỉ"
    val customStartTime: String? = null // Giờ bắt đầu riêng cho ngày này (nếu có, e.g. "07:30", "19:00")
)

data class ShiftRotationConfig(
    val isEnabled: Boolean = false,
    val cycleWeeks: Int = 2,
    val anchorMondayMillis: Long = 0L,
    val switchTimeStr: String = "07:30", // Giờ dự phòng mặc định
    val notifyOnSwitch: Boolean = true,
    val notifyOnlyOnShiftChange: Boolean = true, // Chỉ thông báo khi đổi loại ca (không lặp lại khi ngày giống nhau)
    val stationStartTimes: Map<String, String> = emptyMap(), // Giờ bắt đầu riêng cho từng ca: {"ca ngày": "07:30", "ca đêm": "19:00"}
    val assignments: List<ShiftDayAssignment> = emptyList()
) {
    val enabled: Boolean get() = isEnabled
}
