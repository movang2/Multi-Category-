package com.example

import com.example.ai.AiScheduleService
import org.junit.Assert.*
import org.junit.Test

class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun testAiScheduleServiceFishCookingPlan() {
    val service = AiScheduleService()
    val (message, plan) = service.generateSmartLocalSchedule("kho cá ngon chuẩn vị")
    assertNotNull(plan)
    val p = plan!!
    assertTrue(p.steps.size >= 5)
    assertTrue(p.title.contains("Kho cá", ignoreCase = true))
    // Each step should have a valid time format HH:mm and non-empty title & instructions
    p.steps.forEach { step ->
      assertTrue(step.timeScheduled.contains(":"))
      assertTrue(step.title.isNotBlank())
      assertTrue(step.instruction.isNotBlank())
      // For cooking fish, hasLoudAlarm should be true to prevent burning or sleeping
      assertTrue("Cooking fish steps should have loud alarm", step.hasLoudAlarm)
    }
  }

  @Test
  fun testAiScheduleServiceDayPlan() {
    val service = AiScheduleService()
    val (message, plan) = service.generateSmartLocalSchedule("Lịch trình 1 ngày vui chơi học tập và giải trí")
    assertNotNull(plan)
    val p = plan!!
    assertTrue(p.steps.size >= 6)
    assertTrue(p.title.contains("1 ngày", ignoreCase = true) || p.title.contains("Học tập", ignoreCase = true))
    val firstStep = p.steps.first()
    assertEquals("07:00", firstStep.timeScheduled)
    // Regular study/work day should have standard quiet/normal notifications
    assertFalse("Normal day plan should have standard quiet notification", firstStep.hasLoudAlarm)
  }

  @Test
  fun testParseMultipleTimesAndFlexibleFormats() {
    val helper = com.example.utils.ShiftAlarmHelper
    assertEquals(Pair(7, 30), helper.parseHourMinute("7:30"))
    assertEquals(Pair(7, 30), helper.parseHourMinute("7h30"))
    assertEquals(Pair(7, 30), helper.parseHourMinute("7H30"))
    assertEquals(Pair(7, 0), helper.parseHourMinute("7h"))
    assertEquals(Pair(22, 15), helper.parseHourMinute("22h15"))

    val multi = helper.parseMultipleTimes("7:30, 9:20, 10:11, 12:18")
    assertEquals(listOf("07:30", "09:20", "10:11", "12:18"), multi)

    val multiWithH = helper.parseMultipleTimes("7h30, 9h20, 10h11, 12h18")
    assertEquals(listOf("07:30", "09:20", "10:11", "12:18"), multiWithH)
  }

  @Test
  fun testExtractUserSpecifiedTasksWithMultipleTimes() {
    val service = AiScheduleService()
    val steps = service.extractUserSpecifiedTasks("Kiểm tra que hàn lúc 7h30, 9h20, 10h11, 12h18")
    assertEquals(1, steps.size)
    assertEquals("07:30, 09:20, 10:11, 12:18", steps[0].timeScheduled)
    assertTrue(steps[0].title.contains("Kiểm tra que hàn", ignoreCase = true))

    val appSteps = service.extractUserSpecifiedTasks("Hẹn mở Smart Dict lúc 7:30, 9:20, 10:11, 12:18 [Mở app: com.aistudio.smartdict.krrd | Smart Dict]")
    assertEquals(1, appSteps.size)
    assertEquals("07:30, 09:20, 10:11, 12:18", appSteps[0].timeScheduled)
    assertEquals("OPEN_APP", appSteps[0].actionType)
    assertEquals("com.aistudio.smartdict.krrd", appSteps[0].targetPackageName)
  }

  @Test
  fun testShiftScheduleSteps() {
    val steps = listOf(
      com.example.ai.AiScheduleStep(timeScheduled = "11:44", title = "Sơ chế cá"),
      com.example.ai.AiScheduleStep(timeScheduled = "12:00", title = "Đun sôi bùng"),
      com.example.ai.AiScheduleStep(timeScheduled = "12:15", title = "Kho nhỏ lửa")
    )
    val parsedNewStart = Pair(12, 0)
    val newStartMinutes = 12 * 60 + 0
    val firstMinutes = 11 * 60 + 44

    val shifted = steps.map { step ->
      val parts = step.timeScheduled.split(":")
      val curMinutes = parts[0].toInt() * 60 + parts[1].toInt()
      val diff = (curMinutes - firstMinutes).let { if (it < 0) it + 1440 else it }
      val targetMin = (newStartMinutes + diff) % 1440
      val h = targetMin / 60
      val m = targetMin % 60
      step.copy(timeScheduled = String.format(java.util.Locale.getDefault(), "%02d:%02d", h, m))
    }

    assertEquals("12:00", shifted[0].timeScheduled)
    assertEquals("12:16", shifted[1].timeScheduled)
    assertEquals("12:31", shifted[2].timeScheduled)
  }

  @Test
  fun testExternalAiPromptGeneration() {
    val service = AiScheduleService()
    val prompt = service.generateExternalPrompt("lịch trình đi chơi 1 ngày ở Đà Nẵng", "07:30", "22:00")
    assertTrue(prompt.contains("Hãy giúp tôi"))
    assertTrue(prompt.contains("Thời gian bắt đầu: 07:30"))
    assertTrue(prompt.contains("Thời gian kết thúc dự kiến: 22:00"))
    assertTrue(prompt.contains("Ăn sáng"))
    assertTrue(prompt.contains("Ăn trưa"))
    assertTrue(prompt.contains("=== LỊCH TRÌNH CỦA BẠN ==="))
    assertTrue(prompt.contains("Tên lịch trình:"))
    assertTrue(prompt.contains("TIẾNG VIỆT BÌNH THƯỜNG"))
    assertFalse(prompt.contains("```json"))
    assertFalse(prompt.contains("scheduleTitle"))
  }

  @Test
  fun testExternalAiPromptWithoutFixedTimes() {
    val service = AiScheduleService()
    val prompt = service.generateExternalPrompt("lịch trình kho cá ngon chuẩn vị", "", "")
    assertTrue(prompt.contains("Hãy giúp tôi"))
    assertTrue(prompt.contains("tự sắp xếp các mốc giờ"))
    assertFalse(prompt.contains("Thời gian bắt đầu:"))
    assertFalse(prompt.contains("Thời gian kết thúc dự kiến:"))
    assertFalse(prompt.contains("07:30"))
    assertFalse(prompt.contains("22:00"))
    assertTrue(prompt.contains("TUYỆT ĐỐI KHÔNG viết lời chào"))
    assertTrue(prompt.contains("Lưu ý:"))
  }

  @Test
  fun testExternalVietnameseScheduleParsing() {
    val service = AiScheduleService()
    val aiReply = """
      Dưới đây là lịch trình chi tiết cho chuyến đi của bạn:

      === LỊCH TRÌNH CỦA BẠN ===
      Tên lịch trình: Khám phá Đà Nẵng 1 ngày
      Tên nhóm/ca: Đà Nẵng Trip
      Biểu tượng: 🏖️

      Danh sách công việc:
      - 07:30 | Ăn sáng mì Quảng | Thưởng thức mì Quảng Bà Mua | Ưu tiên: Bình thường | Chuông: Thường
      - 09:00 | Tham quan Bà Nà Hills | Đi cáp treo lên đỉnh núi Chúa | Ưu tiên: Cao | Chuông: To
      - 22:00 | Nghỉ ngơi đi ngủ | Tắt điện thoại và đi ngủ sớm | Ưu tiên: Bình thường | Chuông: Thường | Tự động: Đi ngủ

      ---
      **Bản đồ các địa điểm trong lịch trình:**
      Lưu ý: Lịch trình ưu tiên các địa điểm nổi tiếng. Nếu đi lúc 06:00 nhớ kiểm tra thời tiết.
      Nguồn
    """.trimIndent()

    val (plan, error) = service.parseExternalSchedule(aiReply)
    assertNull(error)
    assertNotNull(plan)
    assertEquals("Khám phá Đà Nẵng 1 ngày", plan!!.title)
    assertEquals("Đà Nẵng Trip", plan.suggestedStationName)
    assertEquals("🏖️", plan.suggestedIcon)
    assertEquals(3, plan.steps.size)
    assertEquals("07:30", plan.steps[0].timeScheduled)
    assertEquals("Ăn sáng mì Quảng", plan.steps[0].title)
    assertFalse(plan.steps[0].hasLoudAlarm)
    assertEquals("09:00", plan.steps[1].timeScheduled)
    assertEquals("Cao", plan.steps[1].priority)
    assertTrue(plan.steps[1].hasLoudAlarm)
    assertEquals("LOCK_SCREEN", plan.steps[2].actionType)
  }

  @Test
  fun testShiftTaskAutomation() {
    val taskOpenApp = com.example.data.ShiftTask(
      stationId = "station_1",
      timeScheduled = "06:00",
      title = "Mở TikTok",
      actionType = "OPEN_APP",
      targetPackageName = "com.zhiliaoapp.musically",
      targetAppName = "TikTok"
    )
    assertEquals("OPEN_APP", taskOpenApp.actionType)
    assertEquals("com.zhiliaoapp.musically", taskOpenApp.targetPackageName)
    assertEquals("TikTok", taskOpenApp.targetAppName)

    val taskLock = com.example.data.ShiftTask(
      stationId = "station_1",
      timeScheduled = "22:15",
      title = "Tắt app đi ngủ",
      actionType = "LOCK_SCREEN"
    )
    assertEquals("LOCK_SCREEN", taskLock.actionType)
  }

  @Test
  fun testRoadmapExternalPromptGeneration() {
    val service = AiScheduleService()
    val prompt = service.generateExternalRoadmapPrompt(
      topic = "Canh tác ngô lai 90 ngày",
      startDate = "2026-10-21",
      durationDays = 90,
      category = "Nông nghiệp"
    )
    assertTrue(prompt.contains("Lộ trình & Kế hoạch"))
    assertTrue(prompt.contains("2026-10-21"))
    assertTrue(prompt.contains("90 ngày"))
    assertTrue(prompt.contains("Nông nghiệp"))
    assertTrue(prompt.contains("=== LỘ TRÌNH KẾ HOẠCH ==="))
    assertTrue(prompt.contains("Danh sách các mốc công việc:"))
    assertTrue(prompt.contains("TIẾNG VIỆT BÌNH THƯỜNG"))
    assertFalse(prompt.contains("```json"))
    assertFalse(prompt.contains("dayOffset"))
  }

  @Test
  fun testRoadmapExternalPromptWithoutDurationLimit() {
    val service = AiScheduleService()
    val prompt = service.generateExternalRoadmapPrompt(
      topic = "gợi ý địa điểm 1 tuần đi chơi ở Hà Nội",
      startDate = "2026-11-18",
      durationDays = null,
      category = "Du lịch"
    )
    assertTrue(prompt.contains("gợi ý địa điểm 1 tuần đi chơi ở Hà Nội"))
    assertTrue(prompt.contains("Tự xác định tổng số ngày thực tế"))
    assertTrue(prompt.contains("TUYỆT ĐỐI KHÔNG viết lời chào"))
    assertFalse(prompt.contains("Số ngày mong muốn:"))
    assertFalse(prompt.contains("Tổng số ngày: 90 ngày"))
    assertFalse(prompt.contains("Tổng số ngày: 30 ngày"))

    val intent = service.analyzeRoadmapIntent("chuyến bay đi Hà Nội 2 tiếng", currentDurationDays = null)
    assertFalse(intent.isShortEventConflictWith90Days)
  }

  @Test
  fun testRoadmapExternalVietnameseParsing() {
    val service = AiScheduleService()
    val aiReply = """
      === LỘ TRÌNH KẾ HOẠCH ===
      Tên lộ trình: Canh tác Ngô lai 90 ngày
      Lĩnh vực: Nông nghiệp
      Biểu tượng: 🌽
      Tổng số ngày: 90 ngày
      Loại kế hoạch: Kế hoạch nhiều ngày
      Mô tả ngắn: Quy trình chăm sóc ngô lai từ gieo hạt đến thu hoạch

      Danh sách các mốc công việc:
      - Ngày 1 | 07:30 | Giai đoạn 1: Làm đất & Gieo hạt | Làm đất và bón phân lót | Cày bừa tơi xốp | Ưu tiên: Cao | Chuông: Thường
      - Ngày 16 | 08:00 | Giai đoạn 2: Chăm sóc cây con | Tỉa dặm định cây | Bón đạm quanh gốc | Ưu tiên: Bình thường | Chuông: Thường
      - Ngày 90 | 07:00 | Giai đoạn 3: Thu hoạch | Thu hoạch ngô chín | Bẻ bắp vào buổi sáng | Ưu tiên: Cao | Chuông: To

      Lưu ý: Nên theo dõi thời tiết ngày 91 lúc 08:00 trước khi phơi hạt.
    """.trimIndent()

    val (plan, error) = service.parseExternalRoadmap(aiReply)
    assertNull(error)
    assertNotNull(plan)
    assertEquals("Canh tác Ngô lai 90 ngày", plan!!.title)
    assertEquals("Nông nghiệp", plan.category)
    assertEquals("🌽", plan.icon)
    assertEquals(90, plan.totalDays)
    assertEquals(3, plan.tasks.size)
    assertEquals(0, plan.tasks[0].dayOffset)
    assertEquals("07:30", plan.tasks[0].scheduledTime)
    assertEquals("Làm đất và bón phân lót", plan.tasks[0].title)
    assertEquals(15, plan.tasks[1].dayOffset)
    assertEquals(89, plan.tasks[2].dayOffset)
    assertTrue(plan.tasks[2].hasLoudAlarm)
  }

  @Test
  fun testRoadmapExternalJsonParsing() {
    val service = AiScheduleService()
    val sampleJson = """
      ```json
      {
        "title": "Kế hoạch Canh tác Ngô lai 90 ngày",
        "category": "Nông nghiệp",
        "icon": "🌽",
        "totalDays": 90,
        "description": "Lộ trình chi tiết chăm sóc ngô lai năng suất cao",
        "tasks": [
          {
            "dayOffset": 0,
            "scheduledTime": "07:30",
            "phase": "Giai đoạn 1: Chuẩn bị đất & Gieo hạt",
            "title": "Làm đất và bón phân lót",
            "instruction": "Cày bừa tơi xốp, bón phân chuồng hoai mục",
            "priority": "Cao",
            "hasLoudAlarm": false
          },
          {
            "dayOffset": 15,
            "scheduledTime": "08:00",
            "phase": "Giai đoạn 2: Cây con & Bón thúc 1",
            "title": "Tỉa dặm định cây và bón thúc đạm",
            "instruction": "Tỉa giữ cây khỏe, bón đạm urê quanh gốc",
            "priority": "Bình thường",
            "hasLoudAlarm": false
          },
          {
            "dayOffset": 90,
            "scheduledTime": "07:00",
            "phase": "Giai đoạn 3: Thu hoạch",
            "title": "Bẻ bắp ngô chín vàng",
            "instruction": "Thu hoạch buổi sáng khi trời mát",
            "priority": "Cao",
            "hasLoudAlarm": true
          }
        ]
      }
      ```
    """.trimIndent()

    val (plan, error) = service.parseExternalRoadmap(sampleJson)
    assertNull(error)
    assertNotNull(plan)
    assertEquals("Kế hoạch Canh tác Ngô lai 90 ngày", plan!!.title)
    assertEquals("Nông nghiệp", plan.category)
    assertEquals("🌽", plan.icon)
    assertEquals(90, plan.totalDays)
    assertEquals(3, plan.tasks.size)
    assertEquals(0, plan.tasks[0].dayOffset)
    assertEquals("07:30", plan.tasks[0].scheduledTime)
    assertEquals("Làm đất và bón phân lót", plan.tasks[0].title)
    assertEquals(15, plan.tasks[1].dayOffset)
    assertEquals(90, plan.tasks[2].dayOffset)
    assertTrue(plan.tasks[2].hasLoudAlarm)
  }

  @Test
  fun testShiftRotationSmartStartTimes() {
    val manager = com.example.utils.ShiftRotationManager
    assertEquals(Pair(7 * 60 + 30, "07:30"), Pair(manager.parseTimeToMinutes("07:30"), manager.formatMinutesToTime(7 * 60 + 30)))
    assertEquals(Pair(19 * 60, "19:00"), Pair(manager.parseTimeToMinutes("19h"), manager.formatMinutesToTime(19 * 60)))

    val config = com.example.data.ShiftRotationConfig(
      isEnabled = true,
      cycleWeeks = 2,
      stationStartTimes = mapOf("ca ngày" to "07:30", "ca đêm" to "19:00")
    )
    val dayStartTime = manager.getEffectiveStartTime(config, "ca ngày")
    val nightStartTime = manager.getEffectiveStartTime(config, "ca đêm")
    val offStartTime = manager.getEffectiveStartTime(config, "ngày nghỉ")

    assertEquals("07:30", dayStartTime)
    assertEquals("19:00", nightStartTime)
    assertEquals("07:30", offStartTime)
  }

  @Test
  fun testResolveShiftMergePlan() {
    val stA = com.example.data.ShiftStation(id = "a", name = "Ca sáng")
    val stB = com.example.data.ShiftStation(id = "b", name = "Ca hành chính")

    // Case 1: Source (A) has fewer tasks -> keep B, delete A
    val plan1 = com.example.ui.NotesViewModel.resolveShiftMergePlan(stA, 3, stB, 8)
    assertEquals("b", plan1.keptStation.id)
    assertEquals("a", plan1.deletedStation.id)
    assertFalse(plan1.isEqualCount)

    // Case 2: Target (B) has fewer tasks -> keep A, delete B
    val plan2 = com.example.ui.NotesViewModel.resolveShiftMergePlan(stA, 10, stB, 4)
    assertEquals("a", plan2.keptStation.id)
    assertEquals("b", plan2.deletedStation.id)
    assertFalse(plan2.isEqualCount)

    // Case 3: Equal counts -> keep target (B), delete source (A)
    val plan3 = com.example.ui.NotesViewModel.resolveShiftMergePlan(stA, 5, stB, 5)
    assertEquals("b", plan3.keptStation.id)
    assertEquals("a", plan3.deletedStation.id)
    assertTrue(plan3.isEqualCount)
  }

  @Test
  fun testShiftTaskWeekdayFiltering() {
    val helper = com.example.utils.ShiftAlarmHelper

    // Empty means every day allowed
    assertTrue(helper.parseActiveDays("").isEmpty())
    assertEquals("Mỗi ngày", helper.formatActiveDaysLabel(""))
    assertEquals("", helper.formatActiveDays(setOf(1, 2, 3, 4, 5, 6, 7)))

    // Selecting Mon (1) and Tue (2)
    val monTueStr = helper.formatActiveDays(setOf(2, 1))
    assertEquals("1,2", monTueStr)
    assertEquals("Chỉ T2, T3", helper.formatActiveDaysLabel(monTueStr))

    // Check concrete calendar dates: 2026-11-23 is Monday, 2026-11-24 is Tuesday, 2026-11-25 is Wednesday
    val cal = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.NOVEMBER, 23, 8, 0, 0)
    }
    val mondayMs = cal.timeInMillis
    cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
    val tuesdayMs = cal.timeInMillis
    cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
    val wednesdayMs = cal.timeInMillis

    assertTrue(helper.isTaskAllowedOnDate(monTueStr, mondayMs))
    assertTrue(helper.isTaskAllowedOnDate(monTueStr, tuesdayMs))
    assertFalse(helper.isTaskAllowedOnDate(monTueStr, wednesdayMs))
    assertTrue(helper.isTaskAllowedOnDate("", wednesdayMs))
  }

  @Test
  fun testRoadmapPastDateAndAutoHide() {
    val today = "2026-11-24"

    // Date comparison
    assertTrue(com.example.ui.NotesViewModel.isRoadmapDateBeforeToday("2026-11-23", today))
    assertFalse(com.example.ui.NotesViewModel.isRoadmapDateBeforeToday("2026-11-24", today))
    assertFalse(com.example.ui.NotesViewModel.isRoadmapDateBeforeToday("2026-11-25", today))
    assertFalse(com.example.ui.NotesViewModel.isRoadmapDateBeforeToday("", today))

    // Task auto-hide: past OR completed
    val pastPending = com.example.data.RoadmapTask(
      roadmapId = "r1",
      scheduledDate = "2026-11-20",
      title = "Past",
      isCompleted = false
    )
    val todayPending = com.example.data.RoadmapTask(
      roadmapId = "r1",
      scheduledDate = "2026-11-24",
      title = "Today",
      isCompleted = false
    )
    val futureCompleted = com.example.data.RoadmapTask(
      roadmapId = "r1",
      scheduledDate = "2026-11-28",
      title = "Done early",
      isCompleted = true
    )

    assertTrue(com.example.ui.NotesViewModel.isRoadmapTaskAutoHidden(pastPending, today))
    assertFalse(com.example.ui.NotesViewModel.isRoadmapTaskAutoHidden(todayPending, today))
    assertTrue(com.example.ui.NotesViewModel.isRoadmapTaskAutoHidden(futureCompleted, today))

    // Entire roadmap past check
    val oldRoadmap = com.example.data.Roadmap(
      id = "r_old",
      title = "Old",
      startDate = "2026-11-01",
      totalDays = 10
    )
    val activeRoadmap = com.example.data.Roadmap(
      id = "r_active",
      title = "Active",
      startDate = "2026-11-20",
      totalDays = 10
    )

    assertTrue(com.example.ui.NotesViewModel.isRoadmapEntirelyPast(oldRoadmap, listOf(pastPending), today))
    assertFalse(com.example.ui.NotesViewModel.isRoadmapEntirelyPast(activeRoadmap, listOf(pastPending, todayPending), today))
    assertTrue(com.example.ui.NotesViewModel.isRoadmapEntirelyPast(oldRoadmap, emptyList(), today))
    assertFalse(com.example.ui.NotesViewModel.isRoadmapEntirelyPast(activeRoadmap, emptyList(), today))
  }

  @Test
  fun testBuildRoadmapDailyDigest() {
    val today = "2026-11-24"
    val allowed = setOf("kr_vn", "econ")

    val tPast = com.example.data.RoadmapTask(
      id = "1", roadmapId = "kr_vn", scheduledDate = "2026-11-23", scheduledTime = "07:00", title = "Past"
    )
    val tTodayDone = com.example.data.RoadmapTask(
      id = "2", roadmapId = "kr_vn", scheduledDate = "2026-11-24", scheduledTime = "06:30", title = "Done Today", isCompleted = true
    )
    val tTodayLate = com.example.data.RoadmapTask(
      id = "3", roadmapId = "econ", scheduledDate = "2026-11-24", scheduledTime = "14:00", title = "Tin CPI"
    )
    val tTodayMorning = com.example.data.RoadmapTask(
      id = "4", roadmapId = "kr_vn", scheduledDate = "2026-11-24", scheduledTime = "8:15", title = "Check-in sân bay"
    )
    val tFutureNear = com.example.data.RoadmapTask(
      id = "5", roadmapId = "econ", scheduledDate = "2026-11-26", scheduledTime = "09:00", title = "Tin lãi suất"
    )
    val tFutureFar = com.example.data.RoadmapTask(
      id = "6", roadmapId = "kr_vn", scheduledDate = "2026-11-30", scheduledTime = "10:00", title = "Far"
    )
    val tIgnoredRoadmap = com.example.data.RoadmapTask(
      id = "7", roadmapId = "other", scheduledDate = "2026-11-24", scheduledTime = "09:00", title = "Hidden"
    )

    val allTasks = listOf(tPast, tTodayDone, tTodayLate, tTodayMorning, tFutureNear, tFutureFar, tIgnoredRoadmap)

    // Case 1: Today has pending tasks across 2 roadmaps -> show ONLY today's pending sorted by time
    val todayDigest = com.example.ui.NotesViewModel.buildRoadmapDailyDigest(allTasks, allowed, today)
    assertTrue(todayDigest.isToday)
    assertEquals(today, todayDigest.targetDate)
    assertEquals(0, todayDigest.daysUntilTarget)
    assertEquals(listOf("4", "3"), todayDigest.pendingTasks.map { it.id })
    assertEquals(listOf("2"), todayDigest.completedTodayTasks.map { it.id })

    // Case 2: No pending tasks today -> fall back to nearest upcoming date (2026-11-26, 2 days away)
    val noTodayTasks = listOf(tPast, tTodayDone, tFutureFar, tFutureNear)
    val nearestDigest = com.example.ui.NotesViewModel.buildRoadmapDailyDigest(noTodayTasks, allowed, today)
    assertFalse(nearestDigest.isToday)
    assertEquals("2026-11-26", nearestDigest.targetDate)
    assertEquals(2, nearestDigest.daysUntilTarget)
    assertEquals(listOf("5"), nearestDigest.pendingTasks.map { it.id })
    assertEquals(listOf("2"), nearestDigest.completedTodayTasks.map { it.id })

    // Case 3: Only completed today tasks remain and no future tasks
    val onlyDoneTodayDigest = com.example.ui.NotesViewModel.buildRoadmapDailyDigest(listOf(tTodayDone), allowed, today)
    assertTrue(onlyDoneTodayDigest.isToday)
    assertTrue(onlyDoneTodayDigest.pendingTasks.isEmpty())
    assertEquals(listOf("2"), onlyDoneTodayDigest.completedTodayTasks.map { it.id })
  }

  @Test
  fun testQuickNoteWidgetDateAndTimeHelpers() {
    val helper = com.example.utils.QuickNoteAlarmHelper

    // 1. UTC DatePicker millis extraction for 12/11/2026 (month is 0-indexed NOVEMBER = 10)
    val utcCal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
      clear()
      set(2026, java.util.Calendar.NOVEMBER, 12, 0, 0, 0)
    }
    val (y, m, d) = helper.extractYmdFromUtcDatePickerMillis(utcCal.timeInMillis)
    assertEquals(2026, y)
    assertEquals(java.util.Calendar.NOVEMBER, m)
    assertEquals(12, d)

    // 2. Custom future date 12/11/2026 at 17:00 (when "now" is 2026-12-07 17:33 -> preserves exact 12/11/2026 date & 17:00)
    // Using 2026-11-10 17:33 as "now" so 2026-11-12 17:00 is in the future
    val nowCal = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.NOVEMBER, 10, 17, 33, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }
    val customReminderMs = helper.computeSpecificReminderTimeMs(
      selectedDateType = 2,
      customYear = y,
      customMonth = m,
      customDayOfMonth = d,
      selectedHour = 17,
      selectedMinute = 0,
      nowMs = nowCal.timeInMillis
    )
    val resCustom = java.util.Calendar.getInstance().apply { timeInMillis = customReminderMs }
    assertEquals(2026, resCustom.get(java.util.Calendar.YEAR))
    assertEquals(java.util.Calendar.NOVEMBER, resCustom.get(java.util.Calendar.MONTH))
    assertEquals(12, resCustom.get(java.util.Calendar.DAY_OF_MONTH))
    assertEquals(17, resCustom.get(java.util.Calendar.HOUR_OF_DAY))
    assertEquals(0, resCustom.get(java.util.Calendar.MINUTE))

    // 3. Selecting "Hôm nay" (selectedDateType = 0) at 17:00 when now is 17:33 -> auto-rolls over to next day 17:00
    val todayRolloverMs = helper.computeSpecificReminderTimeMs(
      selectedDateType = 0,
      customYear = 2026,
      customMonth = java.util.Calendar.NOVEMBER,
      customDayOfMonth = 10,
      selectedHour = 17,
      selectedMinute = 0,
      nowMs = nowCal.timeInMillis
    )
    val resRollover = java.util.Calendar.getInstance().apply { timeInMillis = todayRolloverMs }
    assertEquals(11, resRollover.get(java.util.Calendar.DAY_OF_MONTH))
    assertEquals(17, resRollover.get(java.util.Calendar.HOUR_OF_DAY))
    assertEquals(0, resRollover.get(java.util.Calendar.MINUTE))
  }

  @Test
  fun testQuickNoteLoudAlarmSupport() {
    val loudNote = com.example.data.QuickNote(
      id = "qn_loud",
      text = "Kho cá tắt bếp",
      pinned = true,
      hasNotification = true,
      reminderTime = 1_800_000_000_000L,
      hasLoudAlarm = true
    )
    val normalNote = com.example.data.QuickNote(
      id = "qn_normal",
      text = "Mua sữa",
      hasNotification = true,
      reminderTime = 1_800_000_100_000L
    )

    assertTrue(loudNote.hasLoudAlarm)
    assertFalse(normalNote.hasLoudAlarm)

    // Verify re-arm copy preserves hasLoudAlarm
    val rearmed = loudNote.copy(reminderTime = 1_800_000_200_000L, isNotificationTriggered = false)
    assertTrue(rearmed.hasLoudAlarm)

    // Verify reminder calculation works cleanly for loud-alarm quick notes
    val nowCal = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.DECEMBER, 11, 10, 0, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }
    val triggerMs = com.example.utils.QuickNoteAlarmHelper.computeSpecificReminderTimeMs(
      selectedDateType = 0,
      customYear = 2026,
      customMonth = java.util.Calendar.DECEMBER,
      customDayOfMonth = 11,
      selectedHour = 17,
      selectedMinute = 0,
      nowMs = nowCal.timeInMillis
    )
    val scheduledCal = java.util.Calendar.getInstance().apply { timeInMillis = triggerMs }
    assertEquals(11, scheduledCal.get(java.util.Calendar.DAY_OF_MONTH))
    assertEquals(17, scheduledCal.get(java.util.Calendar.HOUR_OF_DAY))
    assertEquals(0, scheduledCal.get(java.util.Calendar.MINUTE))
  }

  @Test
  fun testHiddenShiftStationArchiveAndRestore() {
    val activeStation = com.example.data.ShiftStation(
      id = "st_active",
      name = "Ca ngày",
      icon = "☀️",
      isActive = true
    )
    val hiddenStation = com.example.data.ShiftStation(
      id = "st_hidden",
      name = "Ca dự phòng cuối tuần",
      icon = "📦",
      isActive = false
    )

    val allStations = listOf(activeStation, hiddenStation)
    val visibleStations = allStations.filter { it.isActive }
    val hiddenStations = allStations.filter { !it.isActive }

    assertEquals(1, visibleStations.size)
    assertEquals("st_active", visibleStations.first().id)
    assertEquals(1, hiddenStations.size)
    assertEquals("st_hidden", hiddenStations.first().id)

    // Kéo ca ra sử dụng (unhide) giữ nguyên toàn bộ ID, tên và biểu tượng
    val restored = hiddenStation.copy(isActive = true)
    assertTrue(restored.isActive)
    assertEquals("Ca dự phòng cuối tuần", restored.name)
    assertEquals("📦", restored.icon)

    // Ẩn lại ca đang dùng
    val reArchived = restored.copy(isActive = false)
    assertFalse(reArchived.isActive)
  }

  @Test
  fun testSleepLockTimerCalculations() {
    val manager = com.example.utils.SleepLockTimerManager

    // 1. Fixed reference time: 2026-12-14 22:30:00
    val nowCal = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.DECEMBER, 14, 22, 30, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }
    val nowMs = nowCal.timeInMillis

    // Countdown 45 minutes -> 23:15
    val after45Ms = manager.computeTargetTimeFromMinutes(45, nowMs)
    assertEquals(nowMs + 45 * 60_000L, after45Ms)
    assertEquals("23:15", manager.formatTimeHHmm(after45Ms))

    // Specific clock time today (23:45 -> same day 2026-12-14)
    val sameNightMs = manager.computeTargetTimeFromClock(23, 45, nowMs)
    val sameNightCal = java.util.Calendar.getInstance().apply { timeInMillis = sameNightMs }
    assertEquals(14, sameNightCal.get(java.util.Calendar.DAY_OF_MONTH))
    assertEquals(23, sameNightCal.get(java.util.Calendar.HOUR_OF_DAY))
    assertEquals(45, sameNightCal.get(java.util.Calendar.MINUTE))

    // Specific clock time past current hour (00:30 when now is 22:30 -> rolls to next early morning 2026-12-15 00:30)
    val afterMidnightMs = manager.computeTargetTimeFromClock(0, 30, nowMs)
    val afterMidnightCal = java.util.Calendar.getInstance().apply { timeInMillis = afterMidnightMs }
    assertEquals(15, afterMidnightCal.get(java.util.Calendar.DAY_OF_MONTH))
    assertEquals(0, afterMidnightCal.get(java.util.Calendar.HOUR_OF_DAY))
    assertEquals(30, afterMidnightCal.get(java.util.Calendar.MINUTE))

    // Pre-warning lead calculation: 45 min countdown with 3 min lead -> warns at +42 min
    val pre3MinMs = manager.computePreWarningTimeMs(after45Ms, 3, nowMs)
    assertEquals(after45Ms - 3 * 60_000L, pre3MinMs)

    // Short countdown (2 minutes) with 5-minute requested lead -> still provides a late warning window before lock
    val shortTargetMs = manager.computeTargetTimeFromMinutes(2, nowMs)
    val shortPreMs = manager.computePreWarningTimeMs(shortTargetMs, 5, nowMs)
    assertNotNull(shortPreMs)
    assertTrue(shortPreMs!! > nowMs && shortPreMs < shortTargetMs)

    // Very short countdown (10 seconds) -> returns null (no pre-warning needed)
    assertNull(manager.computePreWarningTimeMs(nowMs + 10_000L, 1, nowMs))

    // Countdown formatting
    assertEquals("1 giờ 05 phút 09 giây", manager.formatRemainingCountdown(nowMs + (3600 + 300 + 9) * 1000L, nowMs))
    assertEquals("4 phút 30 giây", manager.formatRemainingCountdown(nowMs + 270 * 1000L, nowMs))
  }

  @Test
  fun testRoadmapUnifiedNearestDateSorting() {
    val today = "2026-12-15"
    val aiFutureFar = com.example.data.RoadmapTask(
      id = "ai_28",
      roadmapId = "rm_1",
      dayOffset = 13,
      scheduledDate = "2026-12-28",
      scheduledTime = "16:00",
      phase = "Giai đoạn 3",
      title = "Xác nhận kế hoạch di chuyển đến sân bay Gimhae"
    )
    val manualNear = com.example.data.RoadmapTask(
      id = "manual_16",
      roadmapId = "rm_1",
      dayOffset = 1,
      scheduledDate = "2026-12-16",
      scheduledTime = "11:00",
      phase = "",
      title = "Nhắn chủ nhà"
    )
    val manualMid = com.example.data.RoadmapTask(
      id = "manual_26",
      roadmapId = "rm_1",
      dayOffset = 11,
      scheduledDate = "2026-12-26",
      scheduledTime = "7:45",
      phase = "Giai đoạn 1",
      title = "xóa dữ liệu"
    )
    val aiTodayMorning = com.example.data.RoadmapTask(
      id = "ai_15",
      roadmapId = "rm_1",
      dayOffset = 0,
      scheduledDate = "2026-12-15",
      scheduledTime = "09:30",
      phase = "Giai đoạn 1",
      title = "Chuẩn bị hồ sơ"
    )
    val pastOrDoneTask = com.example.data.RoadmapTask(
      id = "done_16",
      roadmapId = "rm_1",
      dayOffset = 1,
      scheduledDate = "2026-12-16",
      scheduledTime = "08:00",
      phase = "",
      title = "Việc đã xong",
      isCompleted = true
    )

    // AI tasks + manual tasks merged chronologically with nearest upcoming date first, and past/done at bottom
    val sorted = com.example.ui.NotesViewModel.sortRoadmapTasksNearestFirst(
      listOf(aiFutureFar, manualMid, pastOrDoneTask, manualNear, aiTodayMorning),
      today
    )
    assertEquals(listOf("ai_15", "manual_16", "manual_26", "ai_28", "done_16"), sorted.map { it.id })
  }

  @Test
  fun testRoadmapCalendarGridAndDayGrouping() {
    // December 2026: 2026-12-01 is Tuesday -> 1 leading null (Monday), 31 days -> 35 total cells (5 weeks)
    val cells = com.example.ui.NotesViewModel.buildCalendarMonthCells(2026, java.util.Calendar.DECEMBER)
    assertEquals(35, cells.size)
    assertNull(cells[0])
    assertEquals("2026-12-01", cells[1])
    assertEquals("2026-12-16", cells[16])
    assertEquals("2026-12-31", cells[31])
    assertNull(cells[32])

    val t1 = com.example.data.RoadmapTask(
      id = "t1",
      roadmapId = "r1",
      scheduledDate = "2026-12-16",
      scheduledTime = "11:00",
      title = "Nhắn chủ nhà"
    )
    val t2 = com.example.data.RoadmapTask(
      id = "t2",
      roadmapId = "r1",
      scheduledDate = "2026-12-16",
      scheduledTime = "10:00",
      title = "Gọi 1345"
    )
    val t3 = com.example.data.RoadmapTask(
      id = "t3",
      roadmapId = "r1",
      scheduledDate = "2026-12-26",
      scheduledTime = "07:45",
      title = "Xóa dữ liệu"
    )

    val grouped = com.example.ui.NotesViewModel.groupRoadmapTasksByDate(listOf(t1, t2, t3))
    assertEquals(2, grouped["2026-12-16"]?.size)
    assertEquals(listOf("t2", "t1"), grouped["2026-12-16"]?.map { it.id })
    assertEquals(1, grouped["2026-12-26"]?.size)
    assertTrue(com.example.ui.NotesViewModel.formatVietnameseDateWithWeekday("2026-12-16").contains("16/12/2026"))
  }

  @Test
  fun testNotificationLaunchRouterResolution() {
    val router = com.example.utils.NotificationLaunchRouter

    // 1. Shift task & pre-warning notification routing
    val shiftReq = router.resolveFromValues(
      explicitTargetType = router.TYPE_SHIFT_TASK,
      itemId = "shift_task_1",
      isShiftTask = true,
      stationId = "station_A"
    )
    assertNotNull(shiftReq)
    assertEquals(router.TYPE_SHIFT_TASK, shiftReq!!.targetType)
    assertEquals("shift_task_1", shiftReq.itemId)
    assertEquals("station_A", shiftReq.parentId)

    // 2. Roadmap AI task routing
    val roadmapReq = router.resolveFromValues(
      explicitTargetType = router.TYPE_ROADMAP_TASK,
      itemId = "roadmap_task_9",
      isRoadmapTask = true,
      roadmapId = "roadmap_X"
    )
    assertNotNull(roadmapReq)
    assertEquals(router.TYPE_ROADMAP_TASK, roadmapReq!!.targetType)
    assertEquals("roadmap_task_9", roadmapReq.itemId)
    assertEquals("roadmap_X", roadmapReq.parentId)

    // 3. Quick note routing
    val quickReq = router.resolveFromValues(
      explicitTargetType = null,
      itemId = "qn_42",
      isQuickNote = true
    )
    assertNotNull(quickReq)
    assertEquals(router.TYPE_QUICK_NOTE, quickReq!!.targetType)
    assertEquals("qn_42", quickReq.itemId)

    // 4. Rotation / Shift Manager tab launch without item ID
    val managerReq = router.resolveFromValues(
      explicitTargetType = router.TYPE_SHIFT_MANAGER,
      itemId = null
    )
    assertNotNull(managerReq)
    assertEquals(router.TYPE_SHIFT_MANAGER, managerReq!!.targetType)

    // 5. Fallback refinement from untyped legacy note ID
    val untypedReq = router.resolveFromValues(explicitTargetType = null, itemId = "legacy_id")!!
    assertEquals(router.TYPE_NOTE, untypedReq.targetType)
    assertEquals(
      router.TYPE_SHIFT_TASK,
      router.refineTargetType(untypedReq, hasQuickNote = false, hasShiftTask = true, hasRoadmapTask = false)
    )
    assertEquals(
      router.TYPE_ROADMAP_TASK,
      router.refineTargetType(untypedReq, hasQuickNote = false, hasShiftTask = false, hasRoadmapTask = true)
    )
  }
}



