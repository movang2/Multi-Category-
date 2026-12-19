package com.example.ai

import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

class AiScheduleService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun generateSchedule(
        userPrompt: String,
        history: List<AiChatMessage> = emptyList()
    ): AiScheduleResponse = withContext(Dispatchers.IO) {
        val apiKey = try {
            BuildConfig.GEMINI_API_KEY
        } catch (e: Throwable) {
            ""
        }

        val hasValidKey = apiKey.isNotBlank() &&
                apiKey != "MY_GEMINI_API_KEY" &&
                apiKey != "YOUR_GEMINI_API_KEY"

        if (!hasValidKey) {
            Log.d("AiScheduleService", "Gemini API key is placeholder or empty. Using smart local generator.")
            return@withContext generateSmartLocalSchedule(userPrompt)
        }

        try {
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent?key=$apiKey"

            val cal = Calendar.getInstance()
            val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
            val currentTimeStr = timeFormat.format(cal.time)

            val systemInstructionText = """
                Bạn là Trợ lý Lập lịch trình & Chia bước thông minh bằng tiếng Việt (AI Schedule Planner).
                Thời gian hiện tại của người dùng là $currentTimeStr.
                
                Nhiệm vụ của bạn:
                1. Hiểu mục tiêu của người dùng (tạo lịch trình công việc, hoặc lập chu kỳ xoay ca làm việc tuần hoàn giữa ca ngày/ca đêm/ngày nghỉ).
                2. Đưa ra lời tư vấn ngắn gọn, hữu ích và thân thiện bằng tiếng Việt.
                3. NẾU người dùng yêu cầu xoay ca tuần hoàn (ví dụ: tuần ca ngày, tuần ca đêm, làm T2-T6, T7-CN nghỉ...):
                   BẮT BUỘC cung cấp khối JSON trong cặp ```json ... ```:
                   ```json
                   {
                     "rotationPlan": {
                       "title": "Chu kỳ xoay ca 2 tuần (Ca ngày / Ca đêm)",
                       "cycleWeeks": 2,
                       "description": "Tuần 1: T2-T6 Ca ngày, T7-CN Nghỉ. Tuần 2: T2-T6 Ca đêm, T7-CN Nghỉ.",
                       "weeks": [
                         {
                           "weekNumber": 1,
                           "weekTitle": "Tuần 1: Ca ngày",
                           "days": [
                             { "dayOfWeek": 1, "dayName": "Thứ 2", "stationName": "ca ngày" },
                             { "dayOfWeek": 2, "dayName": "Thứ 3", "stationName": "ca ngày" },
                             { "dayOfWeek": 3, "dayName": "Thứ 4", "stationName": "ca ngày" },
                             { "dayOfWeek": 4, "dayName": "Thứ 5", "stationName": "ca ngày" },
                             { "dayOfWeek": 5, "dayName": "Thứ 6", "stationName": "ca ngày" },
                             { "dayOfWeek": 6, "dayName": "Thứ 7", "stationName": "ngày nghỉ" },
                             { "dayOfWeek": 7, "dayName": "Chủ nhật", "stationName": "ngày nghỉ" }
                           ]
                         },
                         {
                           "weekNumber": 2,
                           "weekTitle": "Tuần 2: Ca đêm",
                           "days": [
                             { "dayOfWeek": 1, "dayName": "Thứ 2", "stationName": "ca đêm" },
                             { "dayOfWeek": 2, "dayName": "Thứ 3", "stationName": "ca đêm" },
                             { "dayOfWeek": 3, "dayName": "Thứ 4", "stationName": "ca đêm" },
                             { "dayOfWeek": 4, "dayName": "Thứ 5", "stationName": "ca đêm" },
                             { "dayOfWeek": 5, "dayName": "Thứ 6", "stationName": "ca đêm" },
                             { "dayOfWeek": 6, "dayName": "Thứ 7", "stationName": "ngày nghỉ" },
                             { "dayOfWeek": 7, "dayName": "Chủ nhật", "stationName": "ngày nghỉ" }
                           ]
                         }
                       ]
                     }
                   }
                   ```
                4. NẾU người dùng lập lịch trình các bước công việc 1 ngày, lịch sinh hoạt, hoặc quy trình nấu nướng / tự động hóa thiết bị:
                   Ứng dụng có các TÁC VỤ TỰ ĐỘNG HÓA KHI ĐẾN GIỜ (actionType):
                   - "" (hoặc "NONE"): Chỉ nhắc việc bình thường qua thông báo.
                   - "OPEN_APP": Tự động mở ứng dụng trên điện thoại khi đến giờ (cần "targetPackageName" và "targetAppName"). Ví dụ người dùng yêu cầu mở TikTok, YouTube, Chrome, Zalo, hoặc prompt có chứa "[Mở app: TênApp (package.name)]", hãy đặt actionType: "OPEN_APP", targetPackageName, targetAppName tương ứng.
                   - "LOCK_SCREEN": Khóa màn hình & Tắt ứng dụng (Chế độ đi ngủ).
                   - "SILENT_MODE": Tắt âm thanh (Chế độ Im lặng - lúc vào cuộc họp, vào ca làm việc, hoặc giờ đi ngủ).
                   - "VIBRATE_MODE": Chuyển sang chế độ Rung.
                   - "NORMAL_SOUND": Bật lại chuông bình thường (lúc tan ca hoặc buổi sáng thức dậy).
                   - "BLUETOOTH_ON": Tự động BẬT Bluetooth.
                   - "BLUETOOTH_OFF": Tự động TẮT Bluetooth (tiết kiệm pin, bảo mật ban đêm).
                   - "WIFI_PANEL": Mở nhanh bảng bật/tắt Wi-Fi.
                   - "MOBILE_DATA_PANEL": Mở nhanh bảng bật/tắt dữ liệu di động 4G/5G.

                   BẮT BUỘC cung cấp khối JSON trong cặp ```json ... ```:
                   ```json
                   {
                     "scheduleTitle": "Tiêu đề lịch trình",
                     "suggestedStationName": "Tên ngắn gọn cho vị trí/kế hoạch",
                     "suggestedIcon": "Biểu tượng cảm xúc phù hợp",
                     "steps": [
                       {
                         "timeScheduled": "HH:mm",
                         "title": "Tên bước/công việc",
                         "instruction": "Hướng dẫn thực hiện",
                         "priority": "Bình thường",
                         "hasLoudAlarm": false,
                         "actionType": "",
                         "targetPackageName": "",
                         "targetAppName": ""
                       }
                     ]
                   }
                   ```
            """.trimIndent()

            val requestBodyJson = JSONObject().apply {
                val contentsArray = JSONArray()

                // Add recent history for context
                history.takeLast(6).forEach { msg ->
                    val contentObj = JSONObject().apply {
                        put("role", if (msg.isUser) "user" else "model")
                        val partsArr = JSONArray().apply {
                            put(JSONObject().apply { put("text", msg.text) })
                        }
                        put("parts", partsArr)
                    }
                    contentsArray.put(contentObj)
                }

                // Add current user prompt
                contentsArray.put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", userPrompt) })
                    })
                })
                put("contents", contentsArray)

                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", systemInstructionText) })
                    })
                })

                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.7)
                })
            }

            val request = Request.Builder()
                .url(endpoint)
                .post(requestBodyJson.toString().toRequestBody(jsonMediaType))
                .build()

            val response = client.newCall(request).execute()
            val responseBody = response.body?.string() ?: ""

            if (!response.isSuccessful) {
                Log.e("AiScheduleService", "API error: ${response.code} - $responseBody")
                return@withContext generateSmartLocalSchedule(userPrompt)
            }

            val respJson = JSONObject(responseBody)
            val candidates = respJson.optJSONArray("candidates")
            val firstCandidate = candidates?.optJSONObject(0)
            val contentObj = firstCandidate?.optJSONObject("content")
            val partsArr = contentObj?.optJSONArray("parts")
            val text = partsArr?.optJSONObject(0)?.optString("text") ?: ""

            if (text.isBlank()) {
                return@withContext generateSmartLocalSchedule(userPrompt)
            }

            parseAiResponse(text, userPrompt)
        } catch (e: Exception) {
            Log.e("AiScheduleService", "Call failed, falling back to local engine: ${e.message}", e)
            generateSmartLocalSchedule(userPrompt)
        }
    }

    private fun parseAiResponse(rawText: String, prompt: String): AiScheduleResponse {
        try {
            var jsonString: String? = null
            var chatText = rawText

            val jsonBlockRegex = "```(?:json)?\\s*([\\s\\S]*?)\\s*```".toRegex()
            val match = jsonBlockRegex.find(rawText)
            if (match != null) {
                jsonString = match.groupValues[1].trim()
                chatText = rawText.replace(match.value, "").trim()
            } else if (rawText.contains("{") && rawText.contains("}")) {
                val start = rawText.indexOf("{")
                val end = rawText.lastIndexOf("}")
                if (start in 0 until end) {
                    jsonString = rawText.substring(start, end + 1)
                    chatText = (rawText.substring(0, start) + "\n" + rawText.substring(end + 1)).trim()
                }
            }

            if (jsonString != null) {
                val planJson = JSONObject(jsonString)

                if (planJson.has("rotationPlan")) {
                    val rObj = planJson.getJSONObject("rotationPlan")
                    val title = rObj.optString("title", "Chu kỳ xoay ca")
                    val cycleWeeks = rObj.optInt("cycleWeeks", 2)
                    val switchTime = rObj.optString("switchTime", "07:30")
                    val desc = rObj.optString("description", "")
                    val weeksArr = rObj.optJSONArray("weeks")
                    val weeksList = mutableListOf<AiRotationWeek>()
                    if (weeksArr != null) {
                        for (w in 0 until weeksArr.length()) {
                            val wObj = weeksArr.getJSONObject(w)
                            val wNum = wObj.optInt("weekNumber", w + 1)
                            val wTitle = wObj.optString("weekTitle", "Tuần $wNum")
                            val daysArr = wObj.optJSONArray("days")
                            val daysList = mutableListOf<AiRotationDay>()
                            if (daysArr != null) {
                                for (d in 0 until daysArr.length()) {
                                    val dObj = daysArr.getJSONObject(d)
                                    daysList.add(
                                        AiRotationDay(
                                            dayOfWeek = dObj.optInt("dayOfWeek", d + 1),
                                            dayName = dObj.optString("dayName", "Thứ ${d + 2}"),
                                            stationName = dObj.optString("stationName", "ca ngày")
                                        )
                                    )
                                }
                            }
                            weeksList.add(AiRotationWeek(wNum, wTitle, daysList))
                        }
                    }
                    val rotPlan = AiRotationPlan(
                        title = title,
                        cycleWeeks = cycleWeeks,
                        description = desc,
                        weeks = weeksList,
                        switchTime = switchTime
                    )
                    return AiScheduleResponse(chatText.ifBlank { "Tôi đã lập kế hoạch chu kỳ xoay ca theo yêu cầu của bạn:" }, null, rotPlan)
                }

                val title = planJson.optString("scheduleTitle", "Lịch trình đề xuất")
                val suggestedStation = planJson.optString("suggestedStationName", "Kế hoạch AI")
                val suggestedIcon = planJson.optString("suggestedIcon", "✨")
                val stepsArray = planJson.optJSONArray("steps")

                val stepsList = mutableListOf<AiScheduleStep>()
                if (stepsArray != null) {
                    for (i in 0 until stepsArray.length()) {
                        val sObj = stepsArray.optJSONObject(i) ?: continue
                        val time = sObj.optString("timeScheduled", "08:00")
                        val stepTitle = sObj.optString("title", "Bước ${i + 1}")
                        val instr = sObj.optString("instruction", "")
                        val priority = sObj.optString("priority", "Bình thường")
                        val isCookingOrFish = (prompt + title).lowercase().let { p ->
                            p.contains("kho cá") || p.contains("cá") || p.contains("nấu") || p.contains("bếp") || p.contains("nướng") || p.contains("báo thức")
                        }
                        val hasLoudAlarm = if (sObj.has("hasLoudAlarm")) sObj.optBoolean("hasLoudAlarm") else isCookingOrFish

                        val rawAction = sObj.optString("actionType", "")
                        val rawPkg = sObj.optString("targetPackageName", "")
                        val rawApp = sObj.optString("targetAppName", "")
                        val (effAction, effPkg, effApp) = if (rawAction.isNotBlank() && rawAction != "NONE") {
                            Triple(rawAction, rawPkg, rawApp)
                        } else {
                            detectAutomationAction(stepTitle, instr, prompt)
                        }

                        val cleanStepTitle = stepTitle
                            .replace(Regex("""\[ACTION:[A-Za-z0-9_]+\]""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""\[Mở app:[^\]]+\]""", RegexOption.IGNORE_CASE), "")
                            .trim()
                            .trim(',', '.', ';', ':', '-', ' ')
                            .ifBlank {
                                when (effAction) {
                                    "LOCK_SCREEN" -> "Khóa máy đi ngủ"
                                    "SILENT_MODE" -> "Tắt âm thanh (Im lặng)"
                                    "VIBRATE_MODE" -> "Chế độ Rung"
                                    "NORMAL_SOUND" -> "Bật lại chuông"
                                    "BLUETOOTH_ON" -> "Bật Bluetooth"
                                    "BLUETOOTH_OFF" -> "Tắt Bluetooth"
                                    "WIFI_PANEL" -> "Bật/Tắt Wi-Fi"
                                    "MOBILE_DATA_PANEL" -> "Bật/Tắt 4G/5G"
                                    "OPEN_APP" -> if (effApp.isNotBlank()) "Mở $effApp" else "Mở ứng dụng"
                                    else -> stepTitle
                                }
                            }

                        stepsList.add(
                            AiScheduleStep(
                                timeScheduled = normalizeTime(time),
                                title = cleanStepTitle,
                                instruction = instr,
                                priority = priority,
                                hasLoudAlarm = hasLoudAlarm,
                                actionType = effAction,
                                targetPackageName = effPkg,
                                targetAppName = effApp
                            )
                        )
                    }
                }

                if (stepsList.isNotEmpty()) {
                    val plan = AiSchedulePlan(
                        title = title,
                        suggestedStationName = suggestedStation,
                        suggestedIcon = suggestedIcon,
                        steps = stepsList
                    )
                    return AiScheduleResponse(chatText.ifBlank { "Dưới đây là lịch trình chi tiết tôi đã lập riêng cho bạn:" }, plan, null)
                }
            }
        } catch (e: Exception) {
            Log.e("AiScheduleService", "Failed to parse json block: ${e.message}", e)
        }

        // If JSON wasn't cleanly extracted, fall back to local plan for the prompt
        return generateSmartLocalSchedule(prompt)
    }

    private fun normalizeTime(timeStr: String): String {
        val parsedList = com.example.utils.ShiftAlarmHelper.parseMultipleTimes(timeStr)
        if (parsedList.isNotEmpty()) {
            return parsedList.joinToString(", ")
        }
        val parsed = com.example.utils.ShiftAlarmHelper.parseHourMinute(timeStr)
        if (parsed != null) {
            return String.format(Locale.getDefault(), "%02d:%02d", parsed.first, parsed.second)
        }
        return "08:00"
    }

    private fun calculateTimeFromNow(addMinutes: Int): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.MINUTE, addMinutes)
        val format = SimpleDateFormat("HH:mm", Locale.getDefault())
        return format.format(cal.time)
    }

    /**
     * Tự động phát hiện tác vụ tự động hóa từ tiêu đề, hướng dẫn hoặc văn bản prompt
     */
    fun detectAutomationAction(
        title: String,
        instruction: String = "",
        fullPrompt: String = ""
    ): Triple<String, String, String> { // actionType, targetPackageName, targetAppName
        val combined = "$title $instruction $fullPrompt"
        val lower = combined.lowercase(Locale.getDefault())

        // 0. Kiểm tra cú pháp tag mã định danh tiếng Anh chuẩn: [ACTION:LOCK_SCREEN], [ACTION:SILENT_MODE], v.v.
        val actionCodeRegex = """\[ACTION:([A-Za-z0-9_]+)\]""".toRegex(RegexOption.IGNORE_CASE)
        val actionCodeMatch = actionCodeRegex.find(combined)
        if (actionCodeMatch != null) {
            val code = actionCodeMatch.groupValues[1].uppercase(Locale.getDefault())
            when (code) {
                "LOCK_SCREEN", "SILENT_MODE", "VIBRATE_MODE", "NORMAL_SOUND",
                "BLUETOOTH_ON", "BLUETOOTH_OFF", "WIFI_PANEL", "MOBILE_DATA_PANEL" -> {
                    return Triple(code, "", "")
                }
            }
        }

        // 1. Kiểm tra cú pháp tag: [Mở app: AppName (com.package.name)]
        val openAppTagRegex = """\[Mở app:\s*([^()]+?)\s*\(([^()]+?)\)\]""".toRegex(RegexOption.IGNORE_CASE)
        val tagMatch = openAppTagRegex.find(combined)
        if (tagMatch != null) {
            val appName = tagMatch.groupValues[1].trim()
            val pkgName = tagMatch.groupValues[2].trim()
            return Triple("OPEN_APP", pkgName, appName)
        }

        // 2. Mở app
        if (lower.contains("mở app") || lower.contains("hẹn mở app") || lower.contains("bật app") || lower.contains("mở ứng dụng") || lower.contains("bật ứng dụng")) {
            return when {
                lower.contains("tiktok") -> Triple("OPEN_APP", "com.zhiliaoapp.musically", "TikTok")
                lower.contains("youtube") -> Triple("OPEN_APP", "com.google.android.youtube", "YouTube")
                lower.contains("facebook") -> Triple("OPEN_APP", "com.facebook.katana", "Facebook")
                lower.contains("zalo") -> Triple("OPEN_APP", "com.zing.zalo", "Zalo")
                lower.contains("chrome") -> Triple("OPEN_APP", "com.android.chrome", "Chrome")
                lower.contains("báo thức") || lower.contains("đồng hồ") || lower.contains("clock") -> Triple("OPEN_APP", "com.google.android.deskclock", "Đồng hồ")
                lower.contains("nhạc") || lower.contains("spotify") -> Triple("OPEN_APP", "com.spotify.music", "Spotify")
                else -> Triple("OPEN_APP", "", "Ứng dụng")
            }
        }

        // 3. Khóa máy / Đi ngủ
        if (lower.contains("khóa máy") || lower.contains("đi ngủ") || lower.contains("tắt màn hình") || lower.contains("khóa màn hình")) {
            return Triple("LOCK_SCREEN", "", "")
        }

        // 4. Chế độ âm thanh
        if (lower.contains("im lặng") || lower.contains("tắt âm thanh") || lower.contains("tắt âm") || lower.contains("không làm phiền")) {
            return Triple("SILENT_MODE", "", "")
        }
        if (lower.contains("bật rung") || lower.contains("chế độ rung") || lower.contains("đổi sang rung")) {
            return Triple("VIBRATE_MODE", "", "")
        }
        if (lower.contains("bật chuông") || lower.contains("chuông bình thường") || lower.contains("bật lại chuông") || lower.contains("bật âm thanh")) {
            return Triple("NORMAL_SOUND", "", "")
        }

        // 5. Bluetooth
        if (lower.contains("bật bluetooth") || lower.contains("kết nối bluetooth") || (lower.contains("bluetooth") && lower.contains("bật"))) {
            return Triple("BLUETOOTH_ON", "", "")
        }
        if (lower.contains("tắt bluetooth") || lower.contains("ngắt bluetooth") || (lower.contains("bluetooth") && (lower.contains("tắt") || lower.contains("ngắt")))) {
            return Triple("BLUETOOTH_OFF", "", "")
        }

        // 6. Wi-Fi & Mạng di động
        if (lower.contains("wifi") || lower.contains("wi-fi")) {
            return Triple("WIFI_PANEL", "", "")
        }
        if (lower.contains("4g") || lower.contains("5g") || lower.contains("mạng di động") || lower.contains("dữ liệu di động")) {
            return Triple("MOBILE_DATA_PANEL", "", "")
        }

        return Triple("", "", "")
    }

    /**
     * Trích xuất chính xác các mốc thời gian và hành động tự động hóa mà người dùng trực tiếp yêu cầu.
     * Hỗ trợ cú pháp phân cách bằng dấu phẩy, chấm phẩy, xuống dòng hoặc từ nối ('khóa máy đi ngủ lúc 22h30, tắt âm lúc 22h10, bật bluetooth lúc 10h11').
     */
    fun extractUserSpecifiedTasks(prompt: String): List<AiScheduleStep> {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isBlank()) return emptyList()

        val allPromptTimes = com.example.utils.ShiftAlarmHelper.parseMultipleTimes(cleanPrompt)
        val (detectedAction, detectedPkg, detectedApp) = detectAutomationAction(cleanPrompt)

        // KIỂM TRA TRƯỜNG HỢP ĐẶC BIỆT: Toàn bộ yêu cầu là 1 công việc duy nhất lặp lại ở nhiều khung thời gian!
        // Ví dụ: "Kiểm tra que hàn lúc 7h30, 9h20, 10h11, 12h18" hoặc "Hẹn mở Smart Dict lúc 7:30, 9:20, 10:11, 12:18"
        if (allPromptTimes.size >= 2) {
            val textWithoutTimes = cleanPrompt
                .replace(Regex("""(?i)\b([0-1]?[0-9]|2[0-3])\s*(?:[:\.]\s*([0-5]?[0-9])|(?:[hHgG]|giờ)\s*([0-5]?[0-9])?)\b"""), "")
                .replace(Regex("""(?i)\b(?:vào\s+)?lúc\s*"""), "")
                .replace(Regex("""\[ACTION:[A-Za-z0-9_]+\]""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\[Mở app:[^\]]+\]""", RegexOption.IGNORE_CASE), "")
                .trim(',', '.', ';', ':', '-', ' ', '\t')

            val subTaskDescriptions = textWithoutTimes.split(Regex("[,;|\n\r]+"))
                .map { it.trim() }
                .filter { it.isNotBlank() }

            if (subTaskDescriptions.size <= 1) {
                // Người dùng chỉ có đúng 1 hành động nhưng muốn đặt ở nhiều khung giờ!
                val rawTitleText = subTaskDescriptions.firstOrNull() ?: ""
                val cleanTitle = rawTitleText
                    .replace(Regex("""(?i)^(?:bước\s*\d+[:.]?|\d+[:.]|-|\*)\s*"""), "")
                    .trim(',', '.', ';', ':', '-', ' ', '\t')

                val title = if (cleanTitle.isNotBlank()) {
                    cleanTitle.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
                } else {
                    when (detectedAction) {
                        "LOCK_SCREEN" -> "Khóa máy đi ngủ"
                        "SILENT_MODE" -> "Tắt âm thanh (Im lặng)"
                        "VIBRATE_MODE" -> "Chế độ Rung"
                        "NORMAL_SOUND" -> "Bật lại chuông"
                        "BLUETOOTH_ON" -> "Bật Bluetooth"
                        "BLUETOOTH_OFF" -> "Tắt Bluetooth"
                        "WIFI_PANEL" -> "Bật/Tắt Wi-Fi"
                        "MOBILE_DATA_PANEL" -> "Bật/Tắt 4G/5G"
                        "OPEN_APP" -> if (detectedApp.isNotBlank()) "Mở $detectedApp" else "Mở ứng dụng"
                        else -> "Công việc lặp lại"
                    }
                }

                val defaultInstruction = when (detectedAction) {
                    "LOCK_SCREEN" -> "Khóa màn hình thiết bị và tắt ứng dụng để đi ngủ"
                    "SILENT_MODE" -> "Chuyển điện thoại về chế độ Im lặng, không làm phiền"
                    "VIBRATE_MODE" -> "Chuyển điện thoại về chế độ Rung"
                    "NORMAL_SOUND" -> "Bật lại chuông điện thoại bình thường"
                    "BLUETOOTH_ON" -> "Tự động kích hoạt kết nối Bluetooth"
                    "BLUETOOTH_OFF" -> "Tắt kết nối Bluetooth để tiết kiệm pin và bảo mật"
                    "WIFI_PANEL" -> "Mở bảng điều khiển kết nối Wi-Fi"
                    "MOBILE_DATA_PANEL" -> "Mở cài đặt dữ liệu di động 4G/5G"
                    "OPEN_APP" -> if (detectedApp.isNotBlank()) "Tự động mở ứng dụng $detectedApp" else "Tự động mở ứng dụng đã chọn"
                    else -> "Thực hiện công việc vào các mốc: ${allPromptTimes.joinToString(", ")}"
                }

                return listOf(
                    AiScheduleStep(
                        timeScheduled = allPromptTimes.joinToString(", "),
                        title = title,
                        instruction = defaultInstruction,
                        priority = if (detectedAction == "LOCK_SCREEN" || detectedAction == "SILENT_MODE") "Cao" else "Bình thường",
                        hasLoudAlarm = false,
                        actionType = detectedAction,
                        targetPackageName = detectedPkg,
                        targetAppName = detectedApp
                    )
                )
            }
        }

        // 1. Tách các phân đoạn dựa trên dấu phẩy, chấm phẩy, xuống dòng, gạch đầu dòng, từ nối 'và', 'rồi', 'sau đó'
        val delimitersRegex = Regex("""(?i)(?:[,;|\n\r]+|\s+(?:và|rồi|sau\s+đó)\s+)""")
        var rawChunks = cleanPrompt.split(delimitersRegex)
            .map { it.trim() }
            .filter { it.isNotBlank() }

        // Biểu thức chính quy phát hiện mốc giờ: ví dụ "22h30", "22:10", "10h11", "lúc 8h", "vào lúc 08:00"
        val timePattern = Regex("""(?i)(?:(?:vào\s+)?lúc\s*)?(\b\d{1,2})\s*[:hH]\s*(\d{1,2})?\b""")

        // Nếu người dùng không dùng dấu phẩy nhưng viết nhiều mốc giờ liên tiếp (ví dụ: "8h họp 10h uống nước 12h ăn trưa")
        if (rawChunks.size <= 1) {
            val matches = timePattern.findAll(cleanPrompt).toList()
            if (matches.size > 1) {
                val subChunks = mutableListOf<String>()
                for (i in matches.indices) {
                    val start = matches[i].range.first
                    val end = if (i + 1 < matches.size) matches[i + 1].range.first else cleanPrompt.length
                    val sub = cleanPrompt.substring(start, end).trim()
                    if (sub.isNotBlank()) subChunks.add(sub)
                }
                if (subChunks.isNotEmpty()) {
                    rawChunks = subChunks
                }
            }
        }

        val steps = mutableListOf<AiScheduleStep>()
        for (chunk in rawChunks) {
            val match = timePattern.find(chunk)
            val timeScheduled: String
            val cleanText: String

            if (match != null) {
                val h = match.groupValues[1].toIntOrNull() ?: continue
                val m = match.groupValues[2].takeIf { it.isNotBlank() }?.toIntOrNull() ?: 0
                if (h !in 0..23 || m !in 0..59) continue
                timeScheduled = String.format(Locale.getDefault(), "%02d:%02d", h, m)
                // Loại bỏ mốc giờ khỏi nội dung văn bản để lấy tên công việc/hành động
                cleanText = chunk.removeRange(match.range)
                    .replace(Regex("""(?i)^(?:bước\s*\d+[:.]?|\d+[:.]|-|\*)\s*"""), "")
                    .replace(Regex("""\[ACTION:[A-Za-z0-9_]+\]""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""\[Mở app:[^\]]+\]""", RegexOption.IGNORE_CASE), "")
                    .trim()
                    .trim(',', '.', ';', ':', '-', ' ')
            } else {
                // Không có mốc giờ rõ ràng, kiểm tra xem có tác vụ tự động hóa không
                val (act, _, _) = detectAutomationAction(chunk)
                if (act.isBlank()) continue
                timeScheduled = calculateTimeFromNow(15 * (steps.size + 1))
                cleanText = chunk.replace(Regex("""(?i)^(?:bước\s*\d+[:.]?|\d+[:.]|-|\*)\s*"""), "")
                    .replace(Regex("""\[ACTION:[A-Za-z0-9_]+\]""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""\[Mở app:[^\]]+\]""", RegexOption.IGNORE_CASE), "")
                    .trim()
                    .trim(',', '.', ';', ':', '-', ' ')
            }

            val (actionType, targetPkg, targetAppName) = detectAutomationAction(chunk)

            // Nếu phân đoạn này chỉ là một mốc giờ lẻ (không có mô tả việc riêng) và đã có bước trước:
            // Tự động gộp mốc giờ này vào bước trước!
            if (cleanText.isBlank() && actionType.isBlank() && steps.isNotEmpty()) {
                val prevStep = steps.last()
                val prevTimes = com.example.utils.ShiftAlarmHelper.parseMultipleTimes(prevStep.timeScheduled)
                val newTimes = (prevTimes + timeScheduled).distinct().sorted()
                prevStep.timeScheduled = newTimes.joinToString(", ")
                continue
            }

            // Tên tiêu đề công việc
            val rawTitle = if (cleanText.isNotBlank()) {
                cleanText.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
            } else {
                when (actionType) {
                    "LOCK_SCREEN" -> "Khóa máy đi ngủ"
                    "SILENT_MODE" -> "Tắt âm thanh (Im lặng)"
                    "VIBRATE_MODE" -> "Chế độ Rung"
                    "NORMAL_SOUND" -> "Bật lại chuông"
                    "BLUETOOTH_ON" -> "Bật Bluetooth"
                    "BLUETOOTH_OFF" -> "Tắt Bluetooth"
                    "WIFI_PANEL" -> "Bật/Tắt Wi-Fi"
                    "MOBILE_DATA_PANEL" -> "Bật/Tắt 4G/5G"
                    "OPEN_APP" -> if (targetAppName.isNotBlank()) "Mở $targetAppName" else "Mở ứng dụng"
                    else -> "Nhiệm vụ $timeScheduled"
                }
            }

            val defaultInstruction = when (actionType) {
                "LOCK_SCREEN" -> "Khóa màn hình thiết bị và tắt ứng dụng để đi ngủ"
                "SILENT_MODE" -> "Chuyển điện thoại về chế độ Im lặng, không làm phiền"
                "VIBRATE_MODE" -> "Chuyển điện thoại về chế độ Rung"
                "NORMAL_SOUND" -> "Bật lại chuông điện thoại bình thường"
                "BLUETOOTH_ON" -> "Tự động kích hoạt kết nối Bluetooth"
                "BLUETOOTH_OFF" -> "Tắt kết nối Bluetooth để tiết kiệm pin và bảo mật"
                "WIFI_PANEL" -> "Mở bảng điều khiển kết nối Wi-Fi"
                "MOBILE_DATA_PANEL" -> "Mở cài đặt dữ liệu di động 4G/5G"
                "OPEN_APP" -> if (targetAppName.isNotBlank()) "Tự động mở ứng dụng $targetAppName" else "Tự động mở ứng dụng đã chọn"
                else -> "Thực hiện theo lịch trình: $rawTitle"
            }

            steps.add(
                AiScheduleStep(
                    timeScheduled = timeScheduled,
                    title = rawTitle,
                    instruction = defaultInstruction,
                    priority = if (actionType == "LOCK_SCREEN" || actionType == "SILENT_MODE") "Cao" else "Bình thường",
                    hasLoudAlarm = false,
                    actionType = actionType,
                    targetPackageName = targetPkg,
                    targetAppName = targetAppName
                )
            )
        }

        // Gộp các công việc trùng tiêu đề và hành động tự động hóa thành 1 bước duy nhất với nhiều mốc giờ
        val groupedSteps = mutableListOf<AiScheduleStep>()
        for (step in steps) {
            val existing = groupedSteps.find {
                it.title.equals(step.title, ignoreCase = true) &&
                it.actionType == step.actionType &&
                it.targetPackageName == step.targetPackageName
            }
            if (existing != null) {
                val existingTimes = com.example.utils.ShiftAlarmHelper.parseMultipleTimes(existing.timeScheduled)
                val newTimes = com.example.utils.ShiftAlarmHelper.parseMultipleTimes(step.timeScheduled)
                val combined = (existingTimes + newTimes).distinct().sorted()
                existing.timeScheduled = combined.joinToString(", ")
            } else {
                groupedSteps.add(step)
            }
        }

        return groupedSteps
    }

    /**
     * Smart local schedule generator when offline or before Gemini API key is configured.
     * Accurately supports recipes (kho cá), day planning (vui chơi, học tập), shifts, and custom activities.
     */
    fun generateSmartLocalSchedule(prompt: String): AiScheduleResponse {
        val p = prompt.lowercase(Locale.getDefault())

        if (p.contains("xoay ca") || p.contains("tuần hoàn") || (p.contains("ca ngày") && (p.contains("ca đêm") || p.contains("tuần"))) || (p.contains("bật tắt") && p.contains("ca")) || (p.contains("thứ 2") && p.contains("thứ 6") && p.contains("ca"))) {
            val rotPlan = AiRotationPlan(
                title = "Chu kỳ xoay ca 2 tuần (Ca ngày / Ca đêm)",
                cycleWeeks = 2,
                description = "Tuần 1: Thứ 2 đến Thứ 6 bật 'ca ngày', Thứ 7 & CN bật 'ngày nghỉ'. Tuần 2: Thứ 2 đến Thứ 6 bật 'ca đêm', Thứ 7 & CN bật 'ngày nghỉ'.",
                weeks = listOf(
                    AiRotationWeek(
                        weekNumber = 1,
                        weekTitle = "Tuần 1: Ca ngày (T2-T6 làm ngày, T7-CN nghỉ)",
                        days = listOf(
                            AiRotationDay(1, "Thứ 2", "ca ngày"),
                            AiRotationDay(2, "Thứ 3", "ca ngày"),
                            AiRotationDay(3, "Thứ 4", "ca ngày"),
                            AiRotationDay(4, "Thứ 5", "ca ngày"),
                            AiRotationDay(5, "Thứ 6", "ca ngày"),
                            AiRotationDay(6, "Thứ 7", "ngày nghỉ"),
                            AiRotationDay(7, "Chủ nhật", "ngày nghỉ")
                        )
                    ),
                    AiRotationWeek(
                        weekNumber = 2,
                        weekTitle = "Tuần 2: Ca đêm (T2-T6 làm đêm, T7-CN nghỉ)",
                        days = listOf(
                            AiRotationDay(1, "Thứ 2", "ca đêm"),
                            AiRotationDay(2, "Thứ 3", "ca đêm"),
                            AiRotationDay(3, "Thứ 4", "ca đêm"),
                            AiRotationDay(4, "Thứ 5", "ca đêm"),
                            AiRotationDay(5, "Thứ 6", "ca đêm"),
                            AiRotationDay(6, "Thứ 7", "ngày nghỉ"),
                            AiRotationDay(7, "Chủ nhật", "ngày nghỉ")
                        )
                    )
                )
            )
            val msg = "Tôi đã lập kế hoạch chu kỳ xoay ca 2 tuần tuần hoàn theo đúng yêu cầu:\n" +
                    "• Tuần 1: Thứ 2 đến Thứ 6 tự động bắt đầu 'ca ngày', Thứ 7 & CN tự động bật 'ngày nghỉ'.\n" +
                    "• Tuần 2: Thứ 2 đến Thứ 6 tự động bắt đầu 'ca đêm', Thứ 7 & CN tự động bật 'ngày nghỉ'.\n" +
                    "• Chu kỳ tự động tuần hoàn giữa 2 tuần theo giờ bắt đầu chuẩn: Ca ngày (07:30) và Ca đêm (19:00).\n\n" +
                    "Bạn hãy kiểm tra bảng kế hoạch bên dưới và nhấn 'Áp dụng chu kỳ xoay ca' để kích hoạt ngay!"
            return AiScheduleResponse(msg, null, rotPlan)
        }

        // ƯU TIÊN 1: Trích xuất chính xác các mốc thời gian và hành động tự động mà người dùng đã chỉ định
        val customSteps = extractUserSpecifiedTasks(prompt)
        if (customSteps.isNotEmpty()) {
            val stepsSummary = customSteps.joinToString("\n") { step ->
                val actionNote = when (step.actionType) {
                    "LOCK_SCREEN" -> " (🔒 Khóa máy đi ngủ)"
                    "SILENT_MODE" -> " (🔕 Tắt âm thanh)"
                    "VIBRATE_MODE" -> " (📳 Bật rung)"
                    "NORMAL_SOUND" -> " (🔔 Bật chuông)"
                    "BLUETOOTH_ON" -> " (🔵 Bật Bluetooth)"
                    "BLUETOOTH_OFF" -> " (⚫ Tắt Bluetooth)"
                    "WIFI_PANEL" -> " (📶 Bật/Tắt Wi-Fi)"
                    "MOBILE_DATA_PANEL" -> " (📶 Bật/Tắt 4G/5G)"
                    "OPEN_APP" -> if (step.targetAppName.isNotBlank()) " (🚀 Mở ${step.targetAppName})" else " (🚀 Mở app)"
                    else -> ""
                }
                "• ${step.timeScheduled}: ${step.title}$actionNote"
            }
            val message = """
                Tôi đã thiết lập chính xác các mốc thời gian và tác vụ theo yêu cầu của bạn:
                $stepsSummary

                Khi bạn bấm 'Tạo vị trí mới' hoặc 'Thêm vào ca đã tạo', hệ thống sẽ tự động lên lịch và kích hoạt các tác vụ đúng thời gian!
            """.trimIndent()

            val plan = AiSchedulePlan(
                title = "Lịch trình tác vụ theo thời gian",
                suggestedStationName = if (customSteps.any { it.actionType.isNotBlank() }) "Tác vụ tự động ⚡" else "Lịch trình cá nhân ⏱️",
                suggestedIcon = if (customSteps.any { it.actionType.isNotBlank() }) "⚡" else "⏱️",
                steps = customSteps
            )
            return AiScheduleResponse(message, plan, null)
        }

        return when {
            p.contains("kho cá") || (p.contains("cá") && (p.contains("kho") || p.contains("nấu"))) -> {
                val t1 = calculateTimeFromNow(5)
                val t2 = calculateTimeFromNow(20)
                val t3 = calculateTimeFromNow(35)
                val t4 = calculateTimeFromNow(55)
                val t5 = calculateTimeFromNow(70)

                val message = """
                    Tôi đã chia quy trình Kho cá chuẩn vị thành 5 bước với mốc thời gian tăng dần từ lúc này.
                    Mỗi bước tương ứng một mốc chuông báo để bạn yên tâm không bị khét cá hay quên tắt bếp!
                    Bạn có thể chỉnh sửa lại số phút hoặc đổi hướng dẫn trước khi bấm Bắt đầu ca.
                """.trimIndent()

                val plan = AiSchedulePlan(
                    title = "Quy trình Kho cá ngon chuẩn vị",
                    suggestedStationName = "Kho cá 🐟",
                    suggestedIcon = "🐟",
                    steps = listOf(
                        AiScheduleStep(
                            timeScheduled = t1,
                            title = "1. Sơ chế & Ướp cá",
                            instruction = "Cá rửa sạch, ướp với nước mắm, đường, hành tỏi băm, tiêu, ớt và chút nước màu trong 15 phút.",
                            priority = "Cao",
                            hasLoudAlarm = true
                        ),
                        AiScheduleStep(
                            timeScheduled = t2,
                            title = "2. Bật lửa lớn đun sôi bùng",
                            instruction = "Bật bếp lửa to để nồi cá sôi bùng lên trong 3-5 phút cho thịt cá săn chắc lại.",
                            priority = "Cao",
                            hasLoudAlarm = true
                        ),
                        AiScheduleStep(
                            timeScheduled = t3,
                            title = "3. Thêm nước sôi & Hạ nhỏ lửa",
                            instruction = "Chế thêm nước sôi ngập xâm xấp mặt cá, đậy hé vung và hạ lửa nhỏ liu riu để cá ngấm gia vị.",
                            priority = "Bình thường",
                            hasLoudAlarm = true
                        ),
                        AiScheduleStep(
                            timeScheduled = t4,
                            title = "4. Nêm lại & Kiểm tra độ sánh",
                            instruction = "Mở vung, nêm lại gia vị vừa ăn, rưới nước kho lên mặt cá để tạo độ bóng và sánh kẹo.",
                            priority = "Cao",
                            hasLoudAlarm = true
                        ),
                        AiScheduleStep(
                            timeScheduled = t5,
                            title = "5. Rắc hành tiêu & Tắt bếp",
                            instruction = "Thêm hành lá cắt khúc, tiêu xay và vài lát ớt tươi. Tắt bếp và thưởng thức món cá kho đậm đà!",
                            priority = "Bình thường",
                            hasLoudAlarm = true
                        )
                    )
                )
                AiScheduleResponse(message, plan, null)
            }

            (p.contains("1 ngày") || p.contains("một ngày") || p.contains("lịch sinh hoạt")) || (p.contains("vui chơi") && p.contains("học tập")) -> {
                val message = """
                    Tôi đã lên lịch trình cân bằng hoàn hảo cho 1 ngày trọn vẹn: kết hợp giữa năng suất học tập, vận động thể chất và thư giãn giải trí.
                    Các mốc thời gian được phân bổ khoa học để bạn duy trì sự hứng khởi cả ngày!
                """.trimIndent()

                val plan = AiSchedulePlan(
                    title = "Lịch trình 1 ngày Học tập, Vui chơi & Giải trí",
                    suggestedStationName = "Kế hoạch Ngày 🎯",
                    suggestedIcon = "🎯",
                    steps = listOf(
                        AiScheduleStep(
                            timeScheduled = "07:00",
                            title = "Khởi động ngày mới & Ăn sáng",
                            instruction = "Uống 1 ly nước ấm, tập thể dục nhẹ 15 phút và ăn bữa sáng đầy đủ năng lượng.",
                            priority = "Bình thường"
                        ),
                        AiScheduleStep(
                            timeScheduled = "08:30",
                            title = "Phiên học tập & Làm việc sâu (Deep Work)",
                            instruction = "Tập trung giải quyết các bài tập hoặc nhiệm vụ khó nhất trong không gian yên tĩnh.",
                            priority = "Cao"
                        ),
                        AiScheduleStep(
                            timeScheduled = "11:30",
                            title = "Ăn trưa & Nghỉ ngơi ngắn",
                            instruction = "Thưởng thức bữa trưa và chợp mắt 20-30 phút để nạp lại năng lượng cho buổi chiều.",
                            priority = "Bình thường"
                        ),
                        AiScheduleStep(
                            timeScheduled = "14:00",
                            title = "Học kỹ năng mới hoặc Ôn tập nhẹ",
                            instruction = "Đọc tài liệu, luyện tiếng Anh hoặc nghiên cứu thêm chủ đề bạn yêu thích.",
                            priority = "Bình thường"
                        ),
                        AiScheduleStep(
                            timeScheduled = "16:30",
                            title = "Hoạt động thể thao & Vui chơi ngoài trời",
                            instruction = "Chạy bộ, đi dạo, chơi thể thao hoặc giao lưu bạn bè để thư giãn gân cốt.",
                            priority = "Cao"
                        ),
                        AiScheduleStep(
                            timeScheduled = "19:00",
                            title = "Bữa tối ấm cúng cùng gia đình",
                            instruction = "Tận hưởng bữa cơm ngon và trò chuyện thân mật, ngắt kết nối với màn hình công việc.",
                            priority = "Bình thường"
                        ),
                        AiScheduleStep(
                            timeScheduled = "20:30",
                            title = "Giải trí tự do & Nghe nhạc / Xem phim",
                            instruction = "Xem bộ phim yêu thích, chơi game hoặc đọc sách giải trí thư giãn.",
                            priority = "Thấp"
                        ),
                        AiScheduleStep(
                            timeScheduled = "22:30",
                            title = "Chuẩn bị giấc ngủ & Viết nhật ký",
                            instruction = "Tổng kết những điều tốt đẹp trong ngày, tắt thiết bị điện tử và đi ngủ đúng giờ.",
                            priority = "Bình thường"
                        )
                    )
                )
                AiScheduleResponse(message, plan, null)
            }

            (p.contains("vận hành máy") || p.contains("trực máy") || p.contains("bảo dưỡng máy") || (p.contains("ca làm") && (p.contains("xưởng") || p.contains("nhà máy") || p.contains("sản xuất")))) && !p.contains("khóa máy") -> {
                val message = """
                    Tôi đã chuẩn bị danh mục công việc theo các khung giờ trọng tâm cho ca làm việc vận hành tại vị trí máy.
                    Khi bạn bấm 'Bắt đầu ca', hệ thống sẽ thiết lập chuông nhắc nhở chuẩn xác theo từng mốc kiểm tra.
                """.trimIndent()

                val plan = AiSchedulePlan(
                    title = "Lịch trình Ca làm việc Vận hành & Kiểm tra",
                    suggestedStationName = "Ca trực Máy 🏭",
                    suggestedIcon = "🏭",
                    steps = listOf(
                        AiScheduleStep(
                            timeScheduled = "08:00",
                            title = "Nhận ca & Kiểm tra an toàn lao động",
                            instruction = "Kiểm tra trang bị bảo hộ, kiểm tra tình trạng máy móc và ghi nhận thông số ban đầu.",
                            priority = "Cao"
                        ),
                        AiScheduleStep(
                            timeScheduled = "10:00",
                            title = "Kiểm tra nhiệt độ & Áp suất định kỳ",
                            instruction = "Đo nhiệt độ vòng bi, kiểm tra mức dầu bôi trơn và hệ thống làm mát.",
                            priority = "Cao"
                        ),
                        AiScheduleStep(
                            timeScheduled = "12:00",
                            title = "Nghỉ giữa ca & Bàn giao tạm",
                            instruction = "Nghỉ ăn trưa, đảm bảo máy duy trì chế độ tự động an toàn.",
                            priority = "Bình thường"
                        ),
                        AiScheduleStep(
                            timeScheduled = "14:30",
                            title = "Đo kiểm chất lượng thành phẩm",
                            instruction = "Lấy mẫu ngẫu nhiên kiểm tra sai số và độ hoàn thiện bề mặt.",
                            priority = "Cao"
                        ),
                        AiScheduleStep(
                            timeScheduled = "16:30",
                            title = "Vệ sinh vị trí & Viết bàn giao ca",
                            instruction = "Lau dọn máy móc, thu gom phế liệu và ghi chép nhật ký bàn giao cho ca tiếp theo.",
                            priority = "Cao"
                        )
                    )
                )
                AiScheduleResponse(message, plan, null)
            }

            else -> {
                val t1 = calculateTimeFromNow(15)
                val t2 = calculateTimeFromNow(60)
                val t3 = calculateTimeFromNow(120)
                val t4 = calculateTimeFromNow(180)

                val message = """
                    Tôi đã phác thảo các mốc thời gian và hành động cụ thể dựa trên yêu cầu: "$prompt".
                    Bạn có thể chỉnh sửa lại thời gian và nội dung từng bước trước khi áp dụng vào ca làm việc!
                """.trimIndent()

                val plan = AiSchedulePlan(
                    title = "Kế hoạch thực hiện: $prompt",
                    suggestedStationName = "Kế hoạch AI ✨",
                    suggestedIcon = "✨",
                    steps = listOf(
                        AiScheduleStep(
                            timeScheduled = t1,
                            title = "1. Chuẩn bị & Bắt đầu",
                            instruction = "Chuẩn bị đầy đủ công cụ, nguyên vật liệu và không gian cần thiết.",
                            priority = "Cao"
                        ),
                        AiScheduleStep(
                            timeScheduled = t2,
                            title = "2. Thực hiện giai đoạn chính",
                            instruction = "Tập trung triển khai nội dung quan trọng nhất theo kế hoạch.",
                            priority = "Cao"
                        ),
                        AiScheduleStep(
                            timeScheduled = t3,
                            title = "3. Rà soát & Đánh giá tiến độ",
                            instruction = "Kiểm tra chất lượng công việc đã làm, chỉnh sửa điểm chưa đạt.",
                            priority = "Bình thường"
                        ),
                        AiScheduleStep(
                            timeScheduled = t4,
                            title = "4. Hoàn tất & Tổng kết",
                            instruction = "Dọn dẹp, lưu trữ kết quả và ghi nhận hoàn thành mục tiêu.",
                            priority = "Bình thường"
                        )
                    )
                )
                AiScheduleResponse(message, plan, null)
            }
        }
    }

    /**
     * Sinh đoạn văn bản yêu cầu hoàn chỉnh bằng tiếng Việt dễ đọc để người dùng sao chép
     * sang AI ngoài (ChatGPT, Gemini, Claude...) và dán lại câu trả lời vào app.
     */
    fun generateExternalPrompt(
        topic: String,
        startTime: String = "",
        endTime: String = ""
    ): String {
        val cleanTopic = topic.trim().ifBlank { "lịch trình công việc phù hợp" }
        val lower = cleanTopic.lowercase()
        val cleanStart = startTime.trim()
        val cleanEnd = endTime.trim()

        val timeConstraints = buildString {
            if (cleanStart.isNotBlank()) appendLine("Thời gian bắt đầu: $cleanStart")
            if (cleanEnd.isNotBlank()) appendLine("Thời gian kết thúc dự kiến: $cleanEnd")
        }.trim()

        val activitiesList = when {
            lower.contains("đà nẵng") || lower.contains("du lịch") || lower.contains("đi chơi") || lower.contains("nghỉ mát") || lower.contains("tham quan") -> """
Tôi muốn lịch trình có:
- Ăn sáng
- Tham quan một số địa điểm nổi tiếng ở ${if (lower.contains("đà nẵng")) "Đà Nẵng" else "địa phương"}
- Ăn trưa
- Nghỉ ngơi
- Tham quan/đi chơi buổi chiều
- Ăn tối
- Hoạt động buổi tối
- Có thời gian di chuyển hợp lý giữa các địa điểm
            """.trimIndent()

            lower.contains("kho cá") || lower.contains("nấu") || lower.contains("ẩm thực") || lower.contains("bếp") -> """
Tôi muốn lịch trình có:
- Sơ chế nguyên liệu và ướp gia vị
- Bật bếp đun sôi và khóa vị
- Canh lửa và hạ nhỏ lửa liu riu
- Kiểm tra cạn nước, nêm nếm hoàn thiện và tắt bếp
- Thời gian giữa các bước hợp lý chuẩn vị
            """.trimIndent()

            lower.contains("ca làm") || lower.contains("xưởng") || lower.contains("máy") || lower.contains("trực") -> """
Tôi muốn lịch trình có:
- Nhận ca làm và kiểm tra an toàn vận hành thiết bị
- Các mốc kiểm tra thông số kỹ thuật định kỳ
- Xử lý các công đoạn trọng tâm trong ca
- Vệ sinh máy móc, ghi nhật ký và chuẩn bị bàn giao ca
            """.trimIndent()

            else -> """
Tôi muốn lịch trình có:
- Chia nhỏ thành các bước rõ ràng từ đầu đến cuối
- Có thời gian nghỉ ngơi hoặc giãn cách hợp lý
- Các mốc giờ phù hợp với nội dung và thời gian tôi đã nêu
            """.trimIndent()
        }

        val isCooking = lower.contains("kho cá") || lower.contains("nấu") || lower.contains("bếp") || lower.contains("cháy")
        val defaultBell = if (isCooking) "To" else "Thường"
        val sampleTime = cleanStart.ifBlank { "08:00" }

        val promptLead = if (cleanTopic.startsWith("lập lịch", ignoreCase = true) || cleanTopic.startsWith("hãy", ignoreCase = true)) {
            cleanTopic
        } else {
            "lập $cleanTopic"
        }

        val timeInstruction = if (timeConstraints.isNotBlank()) {
            "$timeConstraints\n\nHãy tự sắp xếp các mốc giờ hợp lý trong khung thời gian trên và tránh xếp lịch quá sát nhau."
        } else {
            "Hãy tự đọc thời gian trong yêu cầu của tôi (nếu có) và tự sắp xếp các mốc giờ thực tế, hợp lý nhất, tránh xếp lịch quá sát nhau."
        }

        return """
Hãy giúp tôi $promptLead.

$activitiesList

$timeInstruction

Sau khi lập lịch, hãy trình bày câu trả lời hoàn toàn bằng TIẾNG VIỆT BÌNH THƯỜNG, sạch sẽ, dễ đọc theo đúng mẫu dưới đây để tôi sao chép dán thẳng vào ứng dụng:

=== LỊCH TRÌNH CỦA BẠN ===
Tên lịch trình: [Viết tên lịch trình ngắn gọn]
Tên nhóm/ca: [Viết tên ngắn gọn cho lịch hoặc ca làm]
Biểu tượng: [Chỉ 1 biểu tượng cảm xúc phù hợp, ví dụ 📅 hoặc 🏭]

Danh sách công việc:
- $sampleTime | Tên công việc đầu tiên | Hướng dẫn chi tiết cần làm | Ưu tiên: Bình thường | Chuông: $defaultBell
- 09:30 | Tên công việc tiếp theo | Hướng dẫn chi tiết cần làm | Ưu tiên: Cao | Chuông: $defaultBell

Quy tắc trình bày bắt buộc:
1. CHỈ trả lời đúng phần mẫu từ "=== LỊCH TRÌNH CỦA BẠN ===" đến dòng công việc cuối cùng để tôi sao chép ngay. TUYỆT ĐỐI KHÔNG viết lời chào mở đầu, KHÔNG thêm mục "Lưu ý:", "Ghi chú:", "Mẹo:", "Bản đồ", nguồn tham khảo hay bất kỳ giải thích nào ở cuối câu trả lời.
2. Trình bày toàn bộ bằng tiếng Việt dễ hiểu, KHÔNG dùng mã lập trình hay ký hiệu ngoặc nhọn.
3. Mỗi công việc nằm trên 1 dòng bắt đầu bằng dấu "-", các phần ngăn cách bằng dấu "|".
4. Giờ bắt đầu mỗi việc dùng định dạng 24 giờ (ví dụ 08:00, 14:15) và sắp xếp theo thứ tự thực hiện.
5. Mức ưu tiên chỉ ghi 1 trong 3 mức: Cao, Bình thường, Thấp.
6. Mục Chuông chỉ ghi "To" (nếu là việc quan trọng dễ quên/nguy hiểm như nấu nướng, kho cá, uống thuốc, trực máy quan trọng) hoặc "Thường" (cho các hoạt động bình thường).
7. Nếu có thao tác tự động trên điện thoại (như mở ứng dụng, khóa màn hình đi ngủ, im lặng, bật rung, bật chuông, bật Bluetooth, tắt Bluetooth...), hãy ghi thêm ở cuối dòng "| Tự động: Mở app [Tên app]" hoặc "| Tự động: Đi ngủ" / "Im lặng" / "Bật rung" / "Bật chuông". Nếu không có thì không cần ghi mục này.
        """.trimIndent()
    }

    private fun stripMarkdownDecoration(input: String): String {
        return input
            .replace("**", "")
            .replace("__", "")
            .replace("`", "")
            .trim()
    }

    private fun normalizeIconCandidate(raw: String, fallback: String): String {
        val cleaned = stripMarkdownDecoration(raw)
            .removePrefix("[")
            .removeSuffix("]")
            .trim()
        if (cleaned.isBlank()) return fallback
        val firstToken = cleaned.split(" ", "\t").firstOrNull { it.isNotBlank() } ?: return fallback
        return if (firstToken.length <= 6) firstToken else fallback
    }

    /**
     * Bóc tách câu trả lời tiếng Việt (hoặc dữ liệu JSON cũ) từ AI khác dán vào ứng dụng.
     */
    fun parseExternalSchedule(rawInput: String): Pair<AiSchedulePlan?, String?> {
        val rawText = rawInput.trim()
        if (rawText.isBlank()) {
            return Pair(null, "Nội dung dán vào đang trống. Vui lòng dán câu trả lời lịch trình từ AI khác.")
        }

        // 1. Vẫn hỗ trợ tương thích ngược nếu người dùng dán khối JSON cũ
        try {
            var jsonString: String? = null
            val jsonBlockRegex = "```(?:json)?\\s*([\\s\\S]*?)\\s*```".toRegex()
            val match = jsonBlockRegex.find(rawText)
            if (match != null) {
                jsonString = match.groupValues[1].trim()
            } else if (rawText.contains("{") && rawText.contains("}") && rawText.contains("\"steps\"")) {
                val start = rawText.indexOf("{")
                val end = rawText.lastIndexOf("}")
                if (start in 0 until end) {
                    jsonString = rawText.substring(start, end + 1).trim()
                }
            }

            if (!jsonString.isNullOrBlank() && jsonString.contains("{") && jsonString.contains("\"steps\"")) {
                val planJson = JSONObject(jsonString)
                val title = planJson.optString("scheduleTitle", "Lịch trình từ AI ngoài")
                val suggestedStation = planJson.optString("suggestedStationName", "Lịch trình AI")
                val suggestedIcon = planJson.optString("suggestedIcon", "📅")
                val stepsArray = planJson.optJSONArray("steps")

                if (stepsArray != null && stepsArray.length() > 0) {
                    val stepsList = mutableListOf<AiScheduleStep>()
                    for (i in 0 until stepsArray.length()) {
                        val sObj = stepsArray.optJSONObject(i) ?: continue
                        val rawTime = sObj.optString("timeScheduled", "08:00")
                        val stepTitle = sObj.optString("title", "Bước ${i + 1}")
                        val instr = sObj.optString("instruction", "")
                        val priority = sObj.optString("priority", "Bình thường")
                        val hasLoudAlarm = sObj.optBoolean("hasLoudAlarm", false)
                        val rawAction = sObj.optString("actionType", "")
                        val rawPkg = sObj.optString("targetPackageName", "")
                        val rawApp = sObj.optString("targetAppName", "")
                        val (effAction, effPkg, effApp) = if (rawAction.isNotBlank() && rawAction != "NONE") {
                            Triple(rawAction, rawPkg, rawApp)
                        } else {
                            detectAutomationAction(stepTitle, instr, "")
                        }

                        stepsList.add(
                            AiScheduleStep(
                                timeScheduled = normalizeTime(rawTime),
                                title = stepTitle,
                                instruction = instr,
                                priority = priority,
                                hasLoudAlarm = hasLoudAlarm,
                                actionType = effAction,
                                targetPackageName = effPkg,
                                targetAppName = effApp
                            )
                        )
                    }
                    if (stepsList.isNotEmpty()) {
                        return Pair(
                            AiSchedulePlan(
                                title = title,
                                suggestedStationName = suggestedStation,
                                suggestedIcon = suggestedIcon.ifBlank { "📅" },
                                steps = stepsList
                            ),
                            null
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.d("AiScheduleService", "Not legacy JSON or malformed JSON, trying Vietnamese text parser: ${e.message}")
        }

        // 2. Phân tích văn bản tiếng Việt chuẩn (nhân văn, dễ đọc) hoặc văn bản tự do
        val vietnamesePlan = parseVietnameseScheduleText(rawText)
        if (vietnamesePlan != null && vietnamesePlan.steps.isNotEmpty()) {
            return Pair(vietnamesePlan, null)
        }

        val fallbackPlan = parsePlainTextSchedule(rawText)
        if (fallbackPlan != null && fallbackPlan.steps.isNotEmpty()) {
            return Pair(fallbackPlan, null)
        }

        return Pair(
            null,
            "Chưa nhận diện được các mốc giờ công việc trong nội dung vừa dán. Hãy đảm bảo mỗi việc có ghi giờ (ví dụ: - 07:30 | Tên việc | Chi tiết) hoặc bấm 'Tạo yêu cầu ngay' để gửi cho AI ngoài."
        )
    }

    private fun parseVietnameseScheduleText(rawText: String): AiSchedulePlan? {
        var title = ""
        var stationName = ""
        var icon = "📅"
        val steps = mutableListOf<AiScheduleStep>()

        val timeRegex = """(?:^|[\s\[\(])([0-2]?\d[:h][0-5]\d|[0-2]?\d\s*giờ(?:\s*[0-5]?\d)?)\b""".toRegex(RegexOption.IGNORE_CASE)
        val lines = rawText.lines()

        for (rawLine in lines) {
            val cleanLine = stripMarkdownDecoration(rawLine)
            if (cleanLine.isBlank()) continue
            val lowerLine = cleanLine.lowercase(Locale.getDefault())

            // Dừng đọc nếu gặp phần lưu ý / bản đồ / nguồn tham khảo thừa ở cuối sau khi đã đọc xong các bước
            if (steps.isNotEmpty() && isTrailingAiNoteLine(lowerLine)) {
                break
            }

            // Bỏ qua dòng tiêu đề phần hoặc ghi chú quy tắc
            if (lowerLine.startsWith("===") || lowerLine.startsWith("danh sách công việc") || lowerLine.startsWith("quy tắc")) {
                continue
            }

            // Bóc tách tiêu đề & thông tin đầu bảng
            when {
                lowerLine.startsWith("tên lịch trình:") || lowerLine.startsWith("tiêu đề:") -> {
                    val v = cleanLine.substringAfter(":").trim()
                    if (v.isNotBlank() && !v.startsWith("[")) title = v
                    continue
                }
                lowerLine.startsWith("tên nhóm/ca:") || lowerLine.startsWith("tên nhóm:") ||
                    lowerLine.startsWith("tên ca:") || lowerLine.startsWith("vị trí:") -> {
                    val v = cleanLine.substringAfter(":").trim()
                    if (v.isNotBlank() && !v.startsWith("[")) stationName = v
                    continue
                }
                lowerLine.startsWith("biểu tượng:") || lowerLine.startsWith("icon:") -> {
                    val v = cleanLine.substringAfter(":").trim()
                    icon = normalizeIconCandidate(v, icon)
                    continue
                }
            }

            // Xử lý dòng có dấu ngăn cách "|"
            if (cleanLine.contains("|")) {
                val segments = cleanLine.split("|").map { it.trim() }.filter { it.isNotBlank() }
                val firstSeg = segments.firstOrNull()?.trimStart('-', '•', '*', ' ')?.trim() ?: ""
                val timeMatch = timeRegex.find(firstSeg)
                if (timeMatch != null) {
                    val timeStr = normalizeVietnameseTimeMatch(timeMatch.groupValues[1])
                    var stepTitle = ""
                    val instructionParts = mutableListOf<String>()
                    var priority = "Bình thường"
                    var hasLoudAlarm: Boolean? = null
                    var explicitActionText = ""

                    // Nếu segment đầu còn chứa tên việc ngay sau giờ (VD: "07:30 - Ăn sáng")
                    val leftoverFirst = firstSeg
                        .replace(timeMatch.value, "")
                        .replace("""^\s*[-–~:]\s*[0-2]?\d[:h][0-5]\d""".toRegex(), "")
                        .trim(' ', '-', '–', ':', ']', '[', ')', '(')
                    if (leftoverFirst.isNotBlank()) {
                        stepTitle = leftoverFirst
                    }

                    for (idx in 1 until segments.size) {
                        val seg = segments[idx]
                        val segLower = seg.lowercase(Locale.getDefault())
                        when {
                            segLower.startsWith("ưu tiên:") || segLower.startsWith("mức ưu tiên:") -> {
                                val pVal = seg.substringAfter(":").trim().lowercase(Locale.getDefault())
                                priority = when {
                                    pVal.contains("cao") -> "Cao"
                                    pVal.contains("thấp") -> "Thấp"
                                    else -> "Bình thường"
                                }
                            }
                            segLower.startsWith("chuông:") || segLower.startsWith("báo thức:") || segLower.startsWith("loại chuông:") -> {
                                val bVal = seg.substringAfter(":").trim().lowercase(Locale.getDefault())
                                hasLoudAlarm = when {
                                    bVal.contains("thường") || bVal.contains("êm") || bVal.contains("nhẹ") || bVal.contains("không") || bVal.contains("tắt") -> false
                                    bVal.contains("to") || bVal.contains("lớn") || bVal.contains("mạnh") || bVal.contains("có") || bVal.contains("bật") -> true
                                    else -> false
                                }
                            }
                            segLower.startsWith("tự động:") || segLower.startsWith("thao tác:") -> {
                                explicitActionText = seg.substringAfter(":").trim()
                            }
                            else -> {
                                val cleanedVal = seg
                                    .removePrefix("Hướng dẫn:")
                                    .removePrefix("hướng dẫn:")
                                    .removePrefix("Chi tiết:")
                                    .removePrefix("chi tiết:")
                                    .trim()
                                if (stepTitle.isBlank()) {
                                    stepTitle = cleanedVal
                                } else if (cleanedVal.isNotBlank()) {
                                    instructionParts.add(cleanedVal)
                                }
                            }
                        }
                    }

                    if (stepTitle.isBlank()) stepTitle = "Công việc ${steps.size + 1}"
                    val instr = instructionParts.joinToString(". ")
                    val autoAlarm = hasLoudAlarm ?: (lowerLine.contains("chuông to") || lowerLine.contains("báo thức lớn") || lowerLine.contains("kho cá"))
                    val (effAction, effPkg, effApp) = detectAutomationAction(stepTitle, "$instr $explicitActionText", explicitActionText)

                    steps.add(
                        AiScheduleStep(
                            timeScheduled = normalizeTime(timeStr),
                            title = stepTitle,
                            instruction = instr,
                            priority = priority,
                            hasLoudAlarm = autoAlarm,
                            actionType = effAction,
                            targetPackageName = effPkg,
                            targetAppName = effApp
                        )
                    )
                    continue
                }
            }
        }

        if (steps.isEmpty()) return null

        val finalTitle = title.ifBlank { "Lịch trình từ AI ngoài" }
        val finalStation = stationName.ifBlank { finalTitle.take(28) }
        return AiSchedulePlan(
            title = finalTitle,
            suggestedStationName = finalStation,
            suggestedIcon = icon.ifBlank { "📅" },
            steps = steps
        )
    }

    private fun normalizeVietnameseTimeMatch(rawTime: String): String {
        val cleaned = rawTime.trim().lowercase(Locale.getDefault())
        if (cleaned.contains("giờ")) {
            val parts = cleaned.split("giờ")
            val h = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 8
            val m = parts.getOrNull(1)?.replace("phút", "")?.trim()?.toIntOrNull() ?: 0
            return String.format(Locale.getDefault(), "%02d:%02d", h.coerceIn(0, 23), m.coerceIn(0, 59))
        }
        return cleaned.replace('h', ':')
    }

    private fun parsePlainTextSchedule(text: String): AiSchedulePlan? {
        val lines = text.lines().map { stripMarkdownDecoration(it) }.filter { it.isNotBlank() }
        val timeRegex = """(?:^|\b)(\d{1,2}[:h]\d{2})\b""".toRegex()
        val steps = mutableListOf<AiScheduleStep>()

        for (line in lines) {
            val lowerLine = line.lowercase(Locale.getDefault())
            if (steps.isNotEmpty() && isTrailingAiNoteLine(lowerLine)) {
                break
            }
            val match = timeRegex.find(line)
            if (match != null) {
                val timeStr = match.groupValues[1].replace('h', ':')
                val normalizedTime = normalizeTime(timeStr)
                val remaining = line.replace(match.value, "")
                    .replace("""^\s*[-–~]\s*\d{1,2}[:h]\d{2}""".toRegex(), "")
                    .trim(' ', '-', '–', ':', '•', '*', '\t', '[', ']')
                val parts = remaining.split(" - ", " : ", " | ")
                val title = parts.firstOrNull()?.trim() ?: "Công việc"
                val instr = if (parts.size > 1) parts.drop(1).joinToString(" - ").trim() else ""
                val isCooking = line.lowercase().let {
                    it.contains("chuông to") || it.contains("báo thức to") || it.contains("kho cá")
                }

                val (effAction, effPkg, effApp) = detectAutomationAction(title, instr, "")

                steps.add(
                    AiScheduleStep(
                        timeScheduled = normalizedTime,
                        title = title.ifBlank { "Hoạt động" },
                        instruction = instr,
                        priority = if (line.lowercase().contains("ưu tiên cao")) "Cao" else "Bình thường",
                        hasLoudAlarm = isCooking,
                        actionType = effAction,
                        targetPackageName = effPkg,
                        targetAppName = effApp
                    )
                )
            }
        }

        if (steps.isNotEmpty()) {
            return AiSchedulePlan(
                title = "Lịch trình từ văn bản",
                suggestedStationName = "Lịch trình 📅",
                suggestedIcon = "📅",
                steps = steps
            )
        }
        return null
    }

    data class RoadmapIntentAnalysis(
        val detectedType: RoadmapPlanType,
        val isShortEvent: Boolean,
        val isTimeBound: Boolean,
        val isMultiDay: Boolean,
        val isHybrid: Boolean,
        val detectedEventDate: String? = null,
        val detectedEventTime: String? = null,
        val detectedDurationHours: Double? = null,
        val detectedPrepDays: Int? = null,
        val detectedFollowUpDays: Int? = null,
        val detectedOrigin: String? = null,
        val detectedDestination: String? = null,
        val detectedTimezone: String? = null,
        val isShortEventConflictWith90Days: Boolean = false,
        val suggestedDurationDays: Int = 30,
        val conflictReason: String = ""
    )

    fun analyzeRoadmapIntent(
        topic: String,
        currentDurationDays: Int? = null,
        selectedPlanType: RoadmapPlanType = RoadmapPlanType.AUTO
    ): RoadmapIntentAnalysis {
        val lower = topic.lowercase().trim()

        // 1. Phân tích thực thể: Ngày giờ, thời lượng, địa điểm
        val dateRegex = "(?:ngày\\s*)?(\\d{1,2}[/-]\\d{1,2}(?:[/-]\\d{4})?)".toRegex()
        val timeRegex = "(\\b[0-2]?\\d[:h][0-5]\\d\\b|\\b[0-2]?\\d\\s*(?:giờ|h|g)\\b)".toRegex()
        val durationRegex = "(\\d+(?:\\.\\d+)?)\\s*(?:tiếng|giờ|h|hour)".toRegex()
        val prepRegex = "chuẩn bị\\s*(\\d+)?\\s*(?:ngày|tháng)?".toRegex()
        val followUpRegex = "(?:sau\\s*(?:khi\\s*)?(?:về|sự kiện)|ổn định)\\s*(\\d+)?\\s*ngày".toRegex()

        val detectedDateMatch = dateRegex.find(lower)?.value
        val detectedTimeMatch = timeRegex.find(lower)?.value
        val detectedDurationMatch = durationRegex.find(lower)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        val detectedPrepMatch = prepRegex.find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val detectedFollowUpMatch = followUpRegex.find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()

        var origin: String? = null
        var destination: String? = null
        if (lower.contains("busan")) origin = "Busan, Hàn Quốc"
        if (lower.contains("việt nam") || lower.contains("vn") || lower.contains("về nước")) destination = "Việt Nam"

        val timezone = when {
            lower.contains("giờ hàn") || lower.contains("hàn quốc") || lower.contains("kst") -> "KST (UTC+9)"
            lower.contains("giờ việt") || lower.contains("ict") -> "ICT (UTC+7)"
            else -> null
        }

        // 2. Nhận diện các loại sự kiện
        val shortKeywords = listOf(
            "bay", "chuyến bay", "vé máy bay", "flight", "máy bay",
            "khám", "bác sĩ", "bệnh viện", "phỏng vấn", "cuộc hẹn",
            "buổi thi", "thi cử", "lấy giấy tờ", "tiệc", "đám cưới",
            "họp", "hội thảo", "lễ", "nhận bằng"
        )
        val timeBoundKeywords = listOf(
            "chuyển nhà", "dọn nhà", "hoàn thành dự án", "làm hồ sơ",
            "thủ tục trong", "dự án trong", "xong trong 7 ngày", "xong trong 10 ngày",
            "xong trong 14 ngày", "hoàn tất trong"
        )
        val multiDayKeywords = listOf(
            "trồng", "canh tác", "nuôi", "chăm sóc cây", "học",
            "tiếng hàn", "tiếng anh", "ielts", "tập gym", "thể hình",
            "marathon", "du lịch", "phượt", "100 ngày", "90 ngày", "60 ngày"
        )

        val hasShort = shortKeywords.any { lower.contains(it) }
        val hasTimeBound = timeBoundKeywords.any { lower.contains(it) }
        val hasMultiDay = multiDayKeywords.any { lower.contains(it) }
        val hasPrep = lower.contains("chuẩn bị") || detectedPrepMatch != null
        val hasFollowUp = lower.contains("ổn định") || lower.contains("sau khi") || detectedFollowUpMatch != null

        val autoType = when {
            hasShort && (hasPrep || hasFollowUp) -> RoadmapPlanType.HYBRID
            hasShort -> RoadmapPlanType.SHORT_EVENT
            hasTimeBound -> RoadmapPlanType.TIME_BOUND
            hasMultiDay -> RoadmapPlanType.MULTI_DAY
            else -> RoadmapPlanType.MULTI_DAY
        }

        val effectiveType = if (selectedPlanType != RoadmapPlanType.AUTO) selectedPlanType else autoType

        // 3. Chỉ cảnh báo xung đột khi người dùng CHỦ ĐỘNG nhập số ngày lớn (>= 60) cho sự kiện ngắn
        val isConflict = currentDurationDays != null && currentDurationDays >= 60 &&
                (effectiveType == RoadmapPlanType.SHORT_EVENT || (effectiveType == RoadmapPlanType.AUTO && hasShort && !hasPrep))

        val suggestedDays = when (effectiveType) {
            RoadmapPlanType.SHORT_EVENT -> if (lower.contains("qua đêm") || (detectedTimeMatch?.contains("23") == true)) 2 else 1
            RoadmapPlanType.TIME_BOUND -> 7
            RoadmapPlanType.HYBRID -> (detectedPrepMatch ?: 60) + (detectedFollowUpMatch ?: 3) + 2
            RoadmapPlanType.MULTI_DAY -> currentDurationDays ?: 0
            RoadmapPlanType.AUTO -> if (hasShort) 2 else (currentDurationDays ?: 0)
        }

        val conflictReason = if (isConflict) {
            "Yêu cầu này có vẻ là một sự kiện ngắn (${if (detectedDurationMatch != null) "${detectedDurationMatch.toInt()} tiếng" else "vài tiếng/1-2 ngày"}), nhưng bạn đang nhập $currentDurationDays ngày. Bạn muốn tạo lịch trình sự kiện hay giữ $currentDurationDays ngày?"
        } else ""

        return RoadmapIntentAnalysis(
            detectedType = effectiveType,
            isShortEvent = effectiveType == RoadmapPlanType.SHORT_EVENT,
            isTimeBound = effectiveType == RoadmapPlanType.TIME_BOUND,
            isMultiDay = effectiveType == RoadmapPlanType.MULTI_DAY,
            isHybrid = effectiveType == RoadmapPlanType.HYBRID,
            detectedEventDate = detectedDateMatch,
            detectedEventTime = detectedTimeMatch,
            detectedDurationHours = detectedDurationMatch,
            detectedPrepDays = detectedPrepMatch,
            detectedFollowUpDays = detectedFollowUpMatch,
            detectedOrigin = origin,
            detectedDestination = destination,
            detectedTimezone = timezone,
            isShortEventConflictWith90Days = isConflict,
            suggestedDurationDays = suggestedDays,
            conflictReason = conflictReason
        )
    }

    suspend fun generateRoadmapPlan(
        userPrompt: String,
        startDateStr: String,
        history: List<AiRoadmapChatMessage> = emptyList()
    ): Pair<String, AiRoadmapPlan?> = withContext(Dispatchers.IO) {
        val apiKey = try {
            BuildConfig.GEMINI_API_KEY
        } catch (e: Throwable) {
            ""
        }

        val hasValidKey = apiKey.isNotBlank() &&
                apiKey != "MY_GEMINI_API_KEY" &&
                apiKey != "YOUR_GEMINI_API_KEY"

        if (!hasValidKey) {
            Log.d("AiScheduleService", "Gemini API key is placeholder or empty. Using smart local roadmap generator.")
            return@withContext generateSmartLocalRoadmap(userPrompt, startDateStr)
        }

        try {
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent?key=$apiKey"

            val systemInstructionText = """
                Bạn là Trợ lý Lập lộ trình & Kế hoạch AI chuyên nghiệp (AI Multi-Month & Event Roadmap Specialist) bằng tiếng Việt.
                Ngày bắt đầu kế hoạch: $startDateStr.

                QUY TẮC PHÂN LOẠI YÊU CẦU THÀNH 4 LOẠI:
                A. SỰ KIỆN NGẮN (SHORT_EVENT): Chuyến bay, đi khám bác sĩ, cuộc hẹn, thi cử, phỏng vấn, lấy giấy tờ (vài tiếng đến 1-2 ngày).
                   - Tạo 5-12 nhiệm vụ thực tế quanh sự kiện.
                   - KHÔNG trải dài thành 30 hay 90 ngày.
                B. CÔNG VIỆC CÓ THỜI HẠN (TIME_BOUND): Chuyển nhà, hoàn tất hồ sơ dự án trong 3 - 14 ngày.
                C. KẾ HOẠCH DÀI HẠN (MULTI_DAY): Trồng cà chua 100 ngày, học tiếng Hàn 90 ngày, rèn luyện 30-60 ngày. Phân bổ các giai đoạn phát triển.
                D. LỊCH TRÌNH HỖN HỢP (HYBRID): Tách riêng Thời gian chuẩn bị trước + Thời lượng sự kiện + Thời gian theo dõi/ổn định sau sự kiện.

                QUY TẮC THỜI GIAN VÀ QUA ĐÊM:
                - Nếu sự kiện bắt đầu đêm (ví dụ 23:00) và kéo dài qua nửa đêm (ví dụ đến 03:00 sáng hôm sau): các nhiệm vụ sau 00:00 PHẢI có dayOffset = 1 (hoặc mốc ngày kế tiếp).
                - Ghi rõ múi giờ nếu có chênh lệch (ví dụ Hàn Quốc KST UTC+9 sang Việt Nam ICT UTC+7).
                - Không tự bịa số hiệu chuyến bay / sân bay chưa xác nhận, ghi chú "cần đối chiếu vé thật".

                BẮT BUỘC trả về khối JSON trong ```json ... ```:
                ```json
                {
                  "roadmapTitle": "Tiêu đề lộ trình",
                  "category": "Nông nghiệp", // Hoặc: Du lịch, Học tập, Sức khỏe, Đời sống, Sự kiện
                  "icon": "🌱",
                  "totalDays": 90, // Số ngày thực tế (1-2 ngày đối với sự kiện ngắn)
                  "planType": "SHORT_EVENT", // SHORT_EVENT, TIME_BOUND, MULTI_DAY, HYBRID
                  "eventDate": "29/12/2026", // Nếu có
                  "eventTime": "23:00", // Nếu có
                  "eventDurationMinutes": 240, // Nếu có
                  "timezone": "KST / ICT", // Nếu có
                  "description": "Tóm tắt lộ trình",
                  "tasks": [
                    {
                      "dayOffset": 0,
                      "scheduledTime": "19:00",
                      "phase": "Giai đoạn 1: Chuẩn bị",
                      "title": "Tên nhiệm vụ",
                      "instruction": "Chi tiết hướng dẫn",
                      "priority": "Cao",
                      "hasLoudAlarm": false,
                      "timezone": "KST"
                    }
                  ]
                }
                ```
            """.trimIndent()

            val requestBodyJson = JSONObject().apply {
                val contentsArray = JSONArray()

                history.takeLast(6).forEach { msg ->
                    val contentObj = JSONObject().apply {
                        put("role", if (msg.isUser) "user" else "model")
                        val partsArr = JSONArray().apply {
                            put(JSONObject().apply { put("text", msg.text) })
                        }
                        put("parts", partsArr)
                    }
                    contentsArray.put(contentObj)
                }

                contentsArray.put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", userPrompt) })
                    })
                })
                put("contents", contentsArray)

                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", systemInstructionText) })
                    })
                })

                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.7)
                })
            }

            val request = Request.Builder()
                .url(endpoint)
                .post(requestBodyJson.toString().toRequestBody(jsonMediaType))
                .build()

            val response = client.newCall(request).execute()
            val responseBody = response.body?.string() ?: ""

            if (!response.isSuccessful) {
                Log.e("AiScheduleService", "Roadmap API error: ${response.code} - $responseBody")
                return@withContext generateSmartLocalRoadmap(userPrompt, startDateStr)
            }

            val respJson = JSONObject(responseBody)
            val candidates = respJson.optJSONArray("candidates")
            val firstCandidate = candidates?.optJSONObject(0)
            val contentObj = firstCandidate?.optJSONObject("content")
            val partsArr = contentObj?.optJSONArray("parts")
            val text = partsArr?.optJSONObject(0)?.optString("text") ?: ""

            if (text.isBlank()) {
                return@withContext generateSmartLocalRoadmap(userPrompt, startDateStr)
            }

            val (chatMessage, plan) = parseAiRoadmapResponse(text, userPrompt, startDateStr)
            Pair(chatMessage, plan)
        } catch (e: Exception) {
            Log.e("AiScheduleService", "Roadmap AI call failed: ${e.message}", e)
            generateSmartLocalRoadmap(userPrompt, startDateStr)
        }
    }

    private fun parseAiRoadmapResponse(rawText: String, prompt: String, startDateStr: String): Pair<String, AiRoadmapPlan?> {
        try {
            var jsonString: String? = null
            var chatText = rawText

            val jsonBlockRegex = "```(?:json)?\\s*([\\s\\S]*?)\\s*```".toRegex()
            val match = jsonBlockRegex.find(rawText)
            if (match != null) {
                jsonString = match.groupValues[1].trim()
                chatText = rawText.replace(match.value, "").trim()
            } else if (rawText.contains("{") && rawText.contains("}")) {
                val start = rawText.indexOf("{")
                val end = rawText.lastIndexOf("}")
                if (start in 0 until end) {
                    jsonString = rawText.substring(start, end + 1)
                    chatText = (rawText.substring(0, start) + "\n" + rawText.substring(end + 1)).trim()
                }
            }

            if (jsonString != null) {
                val planJson = JSONObject(jsonString)
                val title = planJson.optString("roadmapTitle", "Lộ trình đề xuất")
                val category = planJson.optString("category", "Đời sống")
                val icon = planJson.optString("icon", "🌱")
                var totalDays = planJson.optInt("totalDays", 30)
                val desc = planJson.optString("description", "")
                val planType = planJson.optString("planType", "MULTI_DAY")
                val eventDate = if (planJson.has("eventDate")) planJson.optString("eventDate") else null
                val eventTime = if (planJson.has("eventTime")) planJson.optString("eventTime") else null
                val durationMin = if (planJson.has("eventDurationMinutes")) planJson.optInt("eventDurationMinutes") else null
                val timezone = if (planJson.has("timezone")) planJson.optString("timezone") else null
                val prepDays = if (planJson.has("preparationDays")) planJson.optInt("preparationDays") else null
                val followUpDays = if (planJson.has("followUpDays")) planJson.optInt("followUpDays") else null

                val tasksArray = planJson.optJSONArray("tasks")
                val tasksList = mutableListOf<AiRoadmapTaskStep>()
                if (tasksArray != null) {
                    var prevTimeMinutes = -1
                    var currentDayOffsetAccum = 0

                    for (i in 0 until tasksArray.length()) {
                        val tObj = tasksArray.optJSONObject(i) ?: continue
                        var dayOffset = tObj.optInt("dayOffset", i)
                        val rawTime = tObj.optString("scheduledTime", "08:00")
                        val time = normalizeTime(rawTime)
                        val phase = tObj.optString("phase", "Giai đoạn ${i / 4 + 1}")
                        val taskTitle = tObj.optString("title", "Công việc ${i + 1}")
                        val instr = tObj.optString("instruction", "")
                        val priority = tObj.optString("priority", "Bình thường")
                        val hasLoudAlarm = tObj.optBoolean("hasLoudAlarm", false)
                        val tTimezone = if (tObj.has("timezone")) tObj.optString("timezone") else timezone

                        // Kiểm tra nếu sự kiện kéo dài qua đêm (ví dụ 23:00 -> 02:00) mà dayOffset chưa tăng
                        val timeParts = time.split(":")
                        val curMinutes = (timeParts.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (timeParts.getOrNull(1)?.toIntOrNull() ?: 0)
                        if (prevTimeMinutes >= 20 * 60 && curMinutes <= 6 * 60 && dayOffset == 0 && currentDayOffsetAccum == 0) {
                            currentDayOffsetAccum = 1
                        }
                        if (currentDayOffsetAccum > 0 && dayOffset == 0) {
                            dayOffset += currentDayOffsetAccum
                        }
                        prevTimeMinutes = curMinutes

                        tasksList.add(
                            AiRoadmapTaskStep(
                                dayOffset = dayOffset,
                                scheduledTime = time,
                                phase = phase,
                                title = taskTitle,
                                instruction = instr,
                                priority = priority,
                                hasLoudAlarm = hasLoudAlarm,
                                timezone = tTimezone
                            )
                        )
                    }
                }

                if (tasksList.isNotEmpty()) {
                    val maxOffset = tasksList.maxOfOrNull { it.dayOffset } ?: 0
                    // Chuẩn hóa totalDays nếu là sự kiện ngắn
                    if (planType == "SHORT_EVENT" || (maxOffset <= 1 && totalDays >= 30)) {
                        totalDays = maxOffset + 1
                    } else {
                        totalDays = totalDays.coerceAtLeast(maxOffset + 1)
                    }

                    val roadmapPlan = AiRoadmapPlan(
                        title = title,
                        category = category,
                        icon = icon,
                        totalDays = totalDays,
                        description = desc,
                        tasks = tasksList,
                        planType = planType,
                        eventDate = eventDate,
                        eventTime = eventTime,
                        eventDurationMinutes = durationMin,
                        timezone = timezone,
                        preparationDays = prepDays,
                        followUpDays = followUpDays
                    )
                    return Pair(chatText.ifBlank { "Dưới đây là lộ trình chi tiết theo loại hình đã nhận diện:" }, roadmapPlan)
                }
            }
        } catch (e: Exception) {
            Log.e("AiScheduleService", "Failed to parse roadmap json: ${e.message}", e)
        }
        return generateSmartLocalRoadmap(prompt, startDateStr)
    }

    private fun generateSmartLocalRoadmap(prompt: String, startDateStr: String): Pair<String, AiRoadmapPlan?> {
        val p = prompt.lowercase()
        val analysis = analyzeRoadmapIntent(prompt)

        return when {
            // Case 1: Chuyến bay Busan -> Việt Nam (Sự kiện ngắn hoặc Hỗn hợp)
            p.contains("bay") || p.contains("chuyến bay") || p.contains("máy bay") || p.contains("busan") -> {
                val isHybrid = p.contains("chuẩn bị") || p.contains("về nước") || p.contains("60 ngày") || analysis.isHybrid

                if (isHybrid) {
                    val tasks = listOf(
                        AiRoadmapTaskStep(
                            dayOffset = 0,
                            scheduledTime = "09:00",
                            phase = "Giai đoạn 1: Lập kế hoạch chuẩn bị (Trước 60 ngày)",
                            title = "Rà soát thủ tục về nước & Giấy tờ tùy thân",
                            instruction = "Kiểm tra hạn hộ chiếu, hạn visa xuất cảnh Hàn Quốc, lập danh mục đồ đạc cần mang về hoặc gửi hàng trước.",
                            priority = "Cao"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 15,
                            scheduledTime = "14:00",
                            phase = "Giai đoạn 1: Lập kế hoạch chuẩn bị (Trước 45 ngày)",
                            title = "Thanh lý đồ dùng & Thông báo trả phòng trọ",
                            instruction = "Thông báo chủ nhà về thời điểm trả phòng, thanh lý đồ điện tử, bàn ghế và gửi các kiện hàng cồng kềnh qua bưu điện/đường biển.",
                            priority = "Bình thường"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 30,
                            scheduledTime = "10:00",
                            phase = "Giai đoạn 2: Xác nhận lịch trình & Vé máy bay",
                            title = "Kiểm tra xác nhận vé máy bay & Quy định hành lý",
                            instruction = "Xác nhận giờ khởi hành 23:00 ngày 29/12/2026 tại sân bay Gimhae (Busan) đi Việt Nam. Cần đối chiếu vé thật để xác nhận sân bay đến.",
                            priority = "Cao"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 55,
                            scheduledTime = "15:00",
                            phase = "Giai đoạn 2: Đóng gói & Hoàn tất thủ tục tại Hàn",
                            title = "Đóng gói hành lý ký gửi & Đổi tiền mặt",
                            instruction = "Cân hành lý đúng tiêu chuẩn hãng, đóng gói kỹ quà biếu, đổi tiền Won sang VND/USD phòng thân.",
                            priority = "Cao"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 61,
                            scheduledTime = "19:00",
                            phase = "Giai đoạn 3: Sự kiện chính - Chuyến bay (29/12/2026)",
                            title = "Khởi hành ra sân bay Gimhae Busan",
                            instruction = "Có mặt tại sân bay trước 3 tiếng. Kiểm tra kỹ hộ chiếu, vé điện tử và CCCD.",
                            priority = "Cao",
                            hasLoudAlarm = true,
                            timezone = "KST (UTC+9)"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 61,
                            scheduledTime = "20:30",
                            phase = "Giai đoạn 3: Sự kiện chính - Chuyến bay (29/12/2026)",
                            title = "Check-in tại quầy & Gửi hành lý ký gửi",
                            instruction = "Cân hành lý, nhận thẻ lên tàu bay (boarding pass) và kiểm tra cửa ra máy bay (gate).",
                            priority = "Cao",
                            timezone = "KST (UTC+9)"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 61,
                            scheduledTime = "23:00",
                            phase = "Giai đoạn 3: Sự kiện chính - Chuyến bay (29/12/2026)",
                            title = "Chuyến bay cất cánh từ Busan đi Việt Nam",
                            instruction = "Thời gian bay dự kiến khoảng 4 tiếng. Cài dây an toàn và nghỉ ngơi trên chuyến bay.",
                            priority = "Cao",
                            timezone = "KST (UTC+9)"
                        ),
                        // Nhiệm vụ qua đêm sang ngày hôm sau
                        AiRoadmapTaskStep(
                            dayOffset = 62,
                            scheduledTime = "02:00",
                            phase = "Giai đoạn 3: Sự kiện chính - Hạ cánh (30/12/2026)",
                            title = "Hạ cánh an toàn tại sân bay Việt Nam",
                            instruction = "Máy bay hạ cánh dự kiến 02:00 sáng (giờ Việt Nam ICT, chênh lệch -2h so với Hàn Quốc). Bật điện thoại di động.",
                            priority = "Cao",
                            timezone = "ICT (UTC+7)"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 62,
                            scheduledTime = "03:00",
                            phase = "Giai đoạn 3: Sự kiện chính - Hạ cánh (30/12/2026)",
                            title = "Nhập cảnh & Nhận hành lý tại băng chuyền",
                            instruction = "Xuất trình hộ chiếu qua cổng kiểm soát xuất nhập cảnh, lấy hành lý ký gửi và qua cửa hải quan.",
                            priority = "Bình thường",
                            timezone = "ICT (UTC+7)"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 62,
                            scheduledTime = "04:30",
                            phase = "Giai đoạn 4: Theo dõi & Ổn định sau sự kiện (Ngày 1)",
                            title = "Về đến nơi lưu trú / nhà riêng & Nghỉ ngơi",
                            instruction = "Về đến nhà an toàn, báo tin cho người thân và ngủ nghỉ hồi phục sức khỏe sau chuyến bay đêm.",
                            priority = "Bình thường",
                            timezone = "ICT (UTC+7)"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 63,
                            scheduledTime = "10:00",
                            phase = "Giai đoạn 4: Theo dõi & Ổn định sau sự kiện (Ngày 2)",
                            title = "Mở kiện hành lý & Lắp SIM điện thoại nội địa",
                            instruction = "Sắp xếp lại tư trang, kiểm tra quà tặng mang về, kích hoạt gói cước data SIM tại Việt Nam.",
                            priority = "Bình thường"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 64,
                            scheduledTime = "09:00",
                            phase = "Giai đoạn 4: Theo dõi & Ổn định sau sự kiện (Ngày 3)",
                            title = "Đăng ký cư trú & Hoàn tất ổn định sinh hoạt",
                            instruction = "Làm thủ tục khai báo tạm trú/thường trú tại địa phương nếu cần, hoàn tất lộ trình về nước thành công.",
                            priority = "Bình thường"
                        )
                    )
                    val plan = AiRoadmapPlan(
                        title = "Lộ trình Chuẩn bị về nước & Chuyến bay Busan - Việt Nam",
                        category = "Du lịch",
                        icon = "✈️",
                        totalDays = 65,
                        description = "Lịch trình hỗn hợp kết hợp 60 ngày chuẩn bị kỹ lưỡng tại Hàn Quốc, chuyến bay 4 tiếng qua đêm 29-30/12/2026 và 3 ngày ổn định sau khi về Việt Nam.",
                        tasks = tasks,
                        planType = "HYBRID",
                        eventDate = "29/12/2026",
                        eventTime = "23:00",
                        eventDurationMinutes = 240,
                        timezone = "KST (UTC+9) -> ICT (UTC+7)",
                        preparationDays = 60,
                        followUpDays = 3
                    )
                    Pair("Tôi đã thiết lập Lịch trình Hỗn hợp (Chuẩn bị 60 ngày + Chuyến bay 4h + Ổn định 3 ngày) cho bạn:", plan)
                } else {
                    // Sự kiện ngắn (Short Event) tập trung quanh chuyến bay
                    val tasks = listOf(
                        AiRoadmapTaskStep(
                            dayOffset = 0,
                            scheduledTime = "18:00",
                            phase = "Trước chuyến bay (29/12/2026)",
                            title = "Kiểm tra túi giấy tờ & Hộ chiếu lần cuối",
                            instruction = "Đảm bảo mang theo Hộ chiếu, CCCD, vé điện tử, sạc dự phòng không để trong hành lý ký gửi.",
                            priority = "Cao",
                            hasLoudAlarm = true,
                            timezone = "KST (UTC+9)"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 0,
                            scheduledTime = "19:30",
                            phase = "Trước chuyến bay (29/12/2026)",
                            title = "Di chuyển đến Sân bay Quốc tế Gimhae (Busan)",
                            instruction = "Đi tàu điện ngầm hoặc taxi đến sân bay Gimhae, tính toán trừ hao kẹt xe giờ cao điểm.",
                            priority = "Cao",
                            timezone = "KST (UTC+9)"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 0,
                            scheduledTime = "20:30",
                            phase = "Tại sân bay Busan (29/12/2026)",
                            title = "Làm thủ tục check-in & Ký gửi hành lý",
                            instruction = "Đến quầy hãng bay làm thủ tục, gửi kiện hành lý, lấy vé lên máy bay và kiểm tra số cổng xuất cảnh.",
                            priority = "Cao",
                            timezone = "KST (UTC+9)"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 0,
                            scheduledTime = "21:30",
                            phase = "Tại sân bay Busan (29/12/2026)",
                            title = "Qua cửa kiểm tra an ninh & Hải quan xuất cảnh",
                            instruction = "Tháo thắt lưng, bỏ áo khoác và thiết bị điện tử ra khay soi chiếu. Vào khu vực phòng chờ.",
                            priority = "Cao",
                            timezone = "KST (UTC+9)"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 0,
                            scheduledTime = "22:30",
                            phase = "Lên tàu bay (Boarding)",
                            title = "Lên máy bay & Cài dây an toàn",
                            instruction = "Di chuyển vào cửa lên tàu bay trước 30 phút, cất hành lý xách tay vào khoang trên đầu.",
                            priority = "Cao",
                            timezone = "KST (UTC+9)"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 0,
                            scheduledTime = "23:00",
                            phase = "Sự kiện: Chuyến bay Busan - Việt Nam",
                            title = "Máy bay cất cánh từ Busan đi Việt Nam",
                            instruction = "Thời gian bay dự kiến 4 tiếng. Điểm đến cụ thể cần xác nhận theo vé thật. Chuyển điện thoại sang chế độ máy bay.",
                            priority = "Cao",
                            timezone = "KST (UTC+9)"
                        ),
                        // Nhiệm vụ qua đêm sang ngày hôm sau (dayOffset = 1)
                        AiRoadmapTaskStep(
                            dayOffset = 1,
                            scheduledTime = "02:00",
                            phase = "Hạ cánh tại Việt Nam (30/12/2026)",
                            title = "Máy bay hạ cánh an toàn tại Việt Nam",
                            instruction = "Giờ Việt Nam (ICT, chậm hơn Hàn Quốc 2 tiếng). Ngồi yên cho đến khi đèn báo hiệu cài dây an toàn tắt.",
                            priority = "Cao",
                            timezone = "ICT (UTC+7)"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 1,
                            scheduledTime = "02:45",
                            phase = "Sau chuyến bay",
                            title = "Nhập cảnh & Lấy hành lý tại băng chuyền",
                            instruction = "Đến quầy nhập cảnh trình hộ chiếu, đi theo bảng chỉ dẫn đến băng chuyền nhận kiện hành lý ký gửi.",
                            priority = "Cao",
                            timezone = "ICT (UTC+7)"
                        ),
                        AiRoadmapTaskStep(
                            dayOffset = 1,
                            scheduledTime = "03:45",
                            phase = "Sau chuyến bay",
                            title = "Di chuyển về nơi lưu trú & Nghỉ ngơi",
                            instruction = "Đón taxi hoặc xe gia đình đón, về đến nhà và nghỉ ngơi phục hồi sức khỏe sau chuyến bay đêm.",
                            priority = "Bình thường",
                            timezone = "ICT (UTC+7)"
                        )
                    )
                    val plan = AiRoadmapPlan(
                        title = "Lịch trình Chuyến bay Busan - Việt Nam (4 tiếng qua đêm)",
                        category = "Du lịch",
                        icon = "✈️",
                        totalDays = 2,
                        description = "Sự kiện ngắn có thời điểm cố định: Khởi hành 23:00 (giờ Hàn Quốc) ngày 29/12/2026 từ Busan, bay 4 tiếng và hạ cánh 02:00 sáng hôm sau tại Việt Nam (giờ ICT).",
                        tasks = tasks,
                        planType = "SHORT_EVENT",
                        eventDate = "29/12/2026",
                        eventTime = "23:00",
                        eventDurationMinutes = 240,
                        timezone = "KST (UTC+9) / ICT (UTC+7)"
                    )
                    Pair("Tôi đã thiết lập Lịch trình Sự kiện Ngắn tập trung đúng vào chuyến bay qua đêm của bạn:", plan)
                }
            }

            // Case 2: Cà chua 100 ngày
            p.contains("cà chua") -> {
                val tasks = listOf(
                    AiRoadmapTaskStep(dayOffset = 0, scheduledTime = "07:30", phase = "Giai đoạn 1: Chuẩn bị giá thể & Ươm giống", title = "Ngâm ủ hạt giống cà chua & Làm đất bầu", instruction = "Ngâm hạt nước ấm 50°C trong 4-6 giờ, ủ vải ẩm. Đất trộn tro trấu, xơ dừa, phân chuồng hoai mục."),
                    AiRoadmapTaskStep(dayOffset = 5, scheduledTime = "08:00", phase = "Giai đoạn 1: Chuẩn bị giá thể & Ươm giống", title = "Gieo hạt vào khay ươm & Tưới phun sương", instruction = "Gieo sâu 0.5cm, tưới phun sương nhẹ giữ ẩm, che lưới đen tránh nắng gắt."),
                    AiRoadmapTaskStep(dayOffset = 20, scheduledTime = "16:30", phase = "Giai đoạn 2: Cấy cây con ra luống & Bón lót", title = "Trồng cây con ra luống đất chính", instruction = "Chọn cây 4-5 lá thật mập mạp. Bón lót lân và phân hữu cơ vi sinh, trồng cách nhau 50cm, tưới đẫm nước."),
                    AiRoadmapTaskStep(dayOffset = 35, scheduledTime = "08:00", phase = "Giai đoạn 3: Cắm cọc giàn & Tỉa chồi nách", title = "Làm giàn chữ A & Tỉa bỏ toàn bộ chồi nách", instruction = "Cắm cọc tre cố định thân cây chống đổ. Tỉa sạch các chồi phụ mọc ở nách lá, chỉ giữ lại thân chính."),
                    AiRoadmapTaskStep(dayOffset = 50, scheduledTime = "08:00", phase = "Giai đoạn 4: Ra hoa rộ & Bón thúc nuôi hoa", title = "Bón thúc đợt 1 & Rung cây trợ thụ phấn", instruction = "Bón NPK cân đối, rung nhẹ giàn cây vào lúc 8-9h sáng để tăng tỷ lệ đậu quả."),
                    AiRoadmapTaskStep(dayOffset = 65, scheduledTime = "08:30", phase = "Giai đoạn 5: Quả non phát triển & Phòng nứt quả", title = "Bổ sung Canxi-Bo & Phòng nấm mốc sương mai", instruction = "Phun phân bón lá Canxi-Bo để vỏ dày chống nứt quả và thối đít. Cắt bỏ lá già sát gốc tạo độ thông thoáng."),
                    AiRoadmapTaskStep(dayOffset = 80, scheduledTime = "08:00", phase = "Giai đoạn 6: Quả già & Chuyển màu chín", title = "Bón tăng cường Kali & Giảm lượng nước tưới", instruction = "Bón kali sulphate giúp quả ngọt đậm, màu đỏ bóng đẹp. Giảm nước tưới tránh nứt vỏ khi chín."),
                    AiRoadmapTaskStep(dayOffset = 100, scheduledTime = "07:00", phase = "Giai đoạn 7: Thu hoạch cà chua chín rộ", title = "Thu hoạch chùm quả cà chua tươi mọng", instruction = "Cắt cuống nhẹ nhàng lúc quả chín đỏ đều 90%. Xếp vào sọt có lót giấy mềm để bảo quản.")
                )
                val plan = AiRoadmapPlan(
                    title = "Quy trình Trồng Cà chua Hữu cơ Năng suất cao (100 ngày)",
                    category = "Nông nghiệp",
                    icon = "🍅",
                    totalDays = 100,
                    description = "Lộ trình 100 ngày từ gieo ươm, làm giàn cọc, tỉa chồi nách, nuôi hoa thụ phấn đến thu hoạch quả mọng ngọt.",
                    tasks = tasks,
                    planType = "MULTI_DAY"
                )
                Pair("Tôi đã thiết lập lộ trình 100 ngày trồng cà chua chuẩn nông nghiệp cho bạn:", plan)
            }

            // Case 3: Học tiếng Hàn 90 ngày
            p.contains("tiếng hàn") || p.contains("hàn ngữ") || p.contains("topik") -> {
                val tasks = listOf(
                    AiRoadmapTaskStep(dayOffset = 0, scheduledTime = "19:00", phase = "Tháng 1: Nhập môn & Bảng chữ cái Hangeul", title = "Học thuộc 21 nguyên âm và 19 phụ âm Hangeul", instruction = "Luyện viết chuẩn nét chữ Hangeul, học cách ghép âm tiết và quy tắc âm đệm cơ bản."),
                    AiRoadmapTaskStep(dayOffset = 10, scheduledTime = "19:30", phase = "Tháng 1: Nhập môn & Bảng chữ cái Hangeul", title = "Nắm vững 7 quy tắc biến âm & Nối âm", instruction = "Luyện quy tắc nối âm (연음), nhũ hóa (유음화), biến âm mũi (비음화) để phát âm chuẩn xác."),
                    AiRoadmapTaskStep(dayOffset = 25, scheduledTime = "20:00", phase = "Tháng 1: Nhập môn & Bảng chữ cái Hangeul", title = "Học 300 từ vựng căn bản & Đuôi câu -ㅂ/습니다", instruction = "Học từ vựng đồ vật, gia đình, nghề nghiệp. Cách dùng câu trần thuật và nghi vấn trang trọng."),
                    AiRoadmapTaskStep(dayOffset = 40, scheduledTime = "19:30", phase = "Tháng 2: Ngữ pháp Giao tiếp Sơ cấp", title = "Luyện đuôi câu thân mật -아/어요 & Thì quá khứ", instruction = "Nắm vững cách chia nguyên âm dương/âm, thì quá khứ -았/었어요 và trợ từ chủ ngữ/tân ngữ."),
                    AiRoadmapTaskStep(dayOffset = 55, scheduledTime = "20:00", phase = "Tháng 2: Ngữ pháp Giao tiếp Sơ cấp", title = "Học số đếm Thuần Hàn, Hán Hàn & Mua sắm", instruction = "Phân biệt dùng số đếm giờ giấc, tuổi tác, giá tiền. Thực hành hội thoại hỏi đường, mua đồ."),
                    AiRoadmapTaskStep(dayOffset = 70, scheduledTime = "19:30", phase = "Tháng 3: Phản xạ Hội thoại & Đời sống Hàn", title = "Luyện nghe Podcast tiếng Hàn & Shadowing ngắn", instruction = "Nghe các đoạn hội thoại thực tế về công việc xưởng/công ty, nhà hàng, bệnh viện tại Hàn."),
                    AiRoadmapTaskStep(dayOffset = 90, scheduledTime = "09:00", phase = "Tổng kết & Đánh giá năng lực", title = "Giải đề thi thử TOPIK I & Kiểm tra phản xạ", instruction = "Làm trọn vẹn 1 đề thi TOPIK cấp độ 1-2, đánh giá điểm nghe hiểu và đọc hiểu sau 90 ngày nỗ lực.")
                )
                val plan = AiRoadmapPlan(
                    title = "Lộ trình Tự học Tiếng Hàn Giao tiếp & TOPIK I (90 ngày)",
                    category = "Học tập",
                    icon = "🇰🇷",
                    totalDays = 90,
                    description = "Kế hoạch 3 tháng toàn diện từ bảng chữ Hangeul, ngữ pháp sơ cấp đến phản xạ nghe nói đời sống tại Hàn Quốc.",
                    tasks = tasks,
                    planType = "MULTI_DAY"
                )
                Pair("Tôi đã thiết lập lộ trình học tiếng Hàn 90 ngày từng giai đoạn vững chắc cho bạn:", plan)
            }

            // Case 4: Đi khám bác sĩ (Sự kiện ngắn 2 tiếng)
            p.contains("khám") || p.contains("bác sĩ") || p.contains("bệnh viện") -> {
                val tasks = listOf(
                    AiRoadmapTaskStep(
                        dayOffset = 0,
                        scheduledTime = "07:30",
                        phase = "Trước buổi khám (Chuẩn bị)",
                        title = "Chuẩn bị hồ sơ khám, BHYT & Nhịn ăn sáng",
                        instruction = "Mang theo CCCD, thẻ BHYT, sổ khám cũ và đơn thuốc đang dùng. Nhịn ăn sáng nếu cần làm xét nghiệm máu/nước tiểu.",
                        priority = "Cao",
                        hasLoudAlarm = true
                    ),
                    AiRoadmapTaskStep(
                        dayOffset = 0,
                        scheduledTime = "08:30",
                        phase = "Tại bệnh viện / phòng khám",
                        title = "Lấy số thứ tự & Đăng ký phòng khám chuyên khoa",
                        instruction = "Đến quầy tiếp đón, đo huyết áp, nhiệt độ ban đầu và nhận số vào phòng khám chuyên khoa.",
                        priority = "Bình thường"
                    ),
                    AiRoadmapTaskStep(
                        dayOffset = 0,
                        scheduledTime = "09:00",
                        phase = "Sự kiện chính: Khám bệnh (Thời lượng ~2 tiếng)",
                        title = "Bác sĩ thăm khám lâm sàng trực tiếp",
                        instruction = "Trình bày rõ các triệu chứng, thời gian xuất hiện và thói quen sinh hoạt. Nhận chỉ định cận lâm sàng.",
                        priority = "Cao"
                    ),
                    AiRoadmapTaskStep(
                        dayOffset = 0,
                        scheduledTime = "09:40",
                        phase = "Sự kiện chính: Khám bệnh (Thời lượng ~2 tiếng)",
                        title = "Lấy mẫu xét nghiệm, siêu âm / chụp chiếu",
                        instruction = "Di chuyển đến phòng xét nghiệm và chẩn đoán hình ảnh theo chỉ dẫn của y tá, chờ kết quả.",
                        priority = "Cao"
                    ),
                    AiRoadmapTaskStep(
                        dayOffset = 0,
                        scheduledTime = "10:30",
                        phase = "Sự kiện chính: Khám bệnh (Thời lượng ~2 tiếng)",
                        title = "Nghe bác sĩ kết luận chẩn đoán & Kê đơn thuốc",
                        instruction = "Quay lại phòng khám ban đầu, nghe bác sĩ giải thích kết quả xét nghiệm, tư vấn hướng điều trị và nhận đơn thuốc.",
                        priority = "Cao"
                    ),
                    AiRoadmapTaskStep(
                        dayOffset = 0,
                        scheduledTime = "11:00",
                        phase = "Sau buổi khám",
                        title = "Thanh toán viện phí & Lĩnh thuốc tại quầy dược",
                        instruction = "Quyết toán viện phí BHYT, nhận thuốc và nghe dược sĩ hướng dẫn liều uống chi tiết. Ghi nhớ lịch hẹn tái khám.",
                        priority = "Bình thường"
                    )
                )
                val plan = AiRoadmapPlan(
                    title = "Lịch trình Đi khám bệnh chuyên khoa (~2 tiếng)",
                    category = "Sức khỏe",
                    icon = "🏥",
                    totalDays = 1,
                    description = "Sự kiện ngắn có thời điểm cố định: Đi khám bệnh lúc 09:00 sáng, thời lượng dự kiến 2 tiếng bao gồm chuẩn bị, thăm khám và nhận thuốc.",
                    tasks = tasks,
                    planType = "SHORT_EVENT",
                    eventDate = "Hôm nay / Ngày mai",
                    eventTime = "09:00",
                    eventDurationMinutes = 120
                )
                Pair("Tôi đã thiết lập Lịch trình Sự kiện Ngắn đi khám bác sĩ cho bạn:", plan)
            }

            p.contains("ngô") || p.contains("bắp") -> {
                val tasks = listOf(
                    AiRoadmapTaskStep(dayOffset = 0, scheduledTime = "07:30", phase = "Giai đoạn 1: Chuẩn bị & Gieo hạt", title = "Làm đất & Bón phân lót", instruction = "Cày bừa tơi xốp, bón lót phân chuồng hoai mục và NPK, lên luống rộng 1.2m, rãnh thoát nước tốt."),
                    AiRoadmapTaskStep(dayOffset = 1, scheduledTime = "08:00", phase = "Giai đoạn 1: Chuẩn bị & Gieo hạt", title = "Gieo hạt ngô giống & Tưới ẩm", instruction = "Tra hạt cách nhau 25-30cm, phủ lớp đất mỏng 2-3cm, tưới ẩm giữ nước cho hạt nảy mầm."),
                    AiRoadmapTaskStep(dayOffset = 5, scheduledTime = "08:00", phase = "Giai đoạn 1: Chuẩn bị & Gieo hạt", title = "Kiểm tra nảy mầm & Dặm cây", instruction = "Kiểm tra tỷ lệ nảy mầm, dặm lại các hốc hạt không lên để mật độ đồng đều."),
                    AiRoadmapTaskStep(dayOffset = 15, scheduledTime = "08:00", phase = "Giai đoạn 2: Cây con & Bón thúc đợt 1", title = "Làm cỏ, tỉa định cây & Bón thúc đợt 1", instruction = "Tỉa mỗi hốc để lại 1 cây khỏe nhất. Bón thúc đạm urê và kali quanh gốc, tưới nước ngay sau khi bón."),
                    AiRoadmapTaskStep(dayOffset = 30, scheduledTime = "08:00", phase = "Giai đoạn 3: Sinh trưởng mạnh & Vun xới", title = "Bón thúc đợt 2 & Vun gốc cao", instruction = "Bón thúc NPK lượng nhiều hơn, xới đất vun cao vào gốc để chống đổ ngã khi mưa gió."),
                    AiRoadmapTaskStep(dayOffset = 45, scheduledTime = "08:30", phase = "Giai đoạn 3: Sinh trưởng mạnh & Vun xới", title = "Kiểm tra sâu keo mùa thu & Phun phòng", instruction = "Quan sát nõn ngô xem có sâu keo cắn lá không. Phun chế phẩm sinh học phòng ngừa sâu đục thân."),
                    AiRoadmapTaskStep(dayOffset = 60, scheduledTime = "08:00", phase = "Giai đoạn 4: Trỗ cờ & Phun râu thụ phấn", title = "Tưới nước đẫm & Bón đón bắp", instruction = "Giai đoạn trỗ cờ thụ phấn cần đủ nước. Tưới ẩm đều, bón bổ sung kali để hạt ngô mẩy chắc."),
                    AiRoadmapTaskStep(dayOffset = 75, scheduledTime = "08:00", phase = "Giai đoạn 5: Vào hạt & Chín sữa", title = "Kiểm tra độ chín sữa & Phòng chuột", instruction = "Bắp bắt đầu vào giai đoạn chín sữa ngọt. Đặt bẫy sinh học phòng chuột cắn phá bắp."),
                    AiRoadmapTaskStep(dayOffset = 90, scheduledTime = "07:00", phase = "Giai đoạn 6: Thu hoạch", title = "Thu hoạch ngô bắp tươi", instruction = "Râu bắp khô đen, hạt căng bóng đầy đặn. Bẻ bắp sáng sớm để giữ độ ngọt tươi ngon nhất.")
                )
                val plan = AiRoadmapPlan(
                    title = "Quy trình Trồng ngô lai năng suất cao (90 ngày)",
                    category = "Nông nghiệp",
                    icon = "🌽",
                    totalDays = 90,
                    description = "Lộ trình chi tiết từng mốc từ làm đất, gieo hạt, bón lót, tỉa dặm, bón thúc, phòng sâu bệnh đến khi bẻ bắp thu hoạch.",
                    tasks = tasks,
                    planType = "MULTI_DAY"
                )
                Pair("Tôi đã thiết lập lộ trình 90 ngày chuẩn nông nghiệp cho vụ ngô của bạn:", plan)
            }
            p.contains("du lịch") || p.contains("xuyên việt") || p.contains("phượt") -> {
                val tasks = listOf(
                    AiRoadmapTaskStep(dayOffset = 0, scheduledTime = "07:00", phase = "Chặng 1: Miền Bắc (Hà Nội - Ninh Bình)", title = "Khởi hành từ Hà Nội -> Khám phá Ninh Bình", instruction = "Xuất phát sớm, tham quan Quần thể danh thắng Tràng An, check-in Hang Múa, thưởng thức dê núi."),
                    AiRoadmapTaskStep(dayOffset = 2, scheduledTime = "08:00", phase = "Chặng 1: Miền Bắc (Hà Nội - Ninh Bình)", title = "Khám phá Vịnh Hạ Long & Ngủ đêm tàu", instruction = "Di chuyển ra Quảng Ninh, lên du thuyền vịnh Hạ Long, chèo thuyền kayak qua hang Luồn."),
                    AiRoadmapTaskStep(dayOffset = 5, scheduledTime = "08:00", phase = "Chặng 2: Bắc Trung Bộ (Quảng Bình - Huế)", title = "Thám hiểm Động Phong Nha & Hang Tối", instruction = "Đến Quảng Bình, trải nghiệm đu dây zipline và chèo thuyền khám phá hang động kỳ vĩ."),
                    AiRoadmapTaskStep(dayOffset = 8, scheduledTime = "08:30", phase = "Chặng 2: Bắc Trung Bộ (Quảng Bình - Huế)", title = "Cố đô Huế - Đại Nội & Ca Huế sông Hương", instruction = "Tham quan Hoàng thành Huế, lăng Tự Đức, chiều tối đi thuyền rồng nghe ca Huế trên sông Hương."),
                    AiRoadmapTaskStep(dayOffset = 12, scheduledTime = "09:00", phase = "Chặng 3: Miền Trung (Đà Nẵng - Hội An)", title = "Vượt đèo Hải Vân -> Đà Nẵng & Phố cổ Hội An", instruction = "Check-in cầu Rồng, bán đảo Sơn Trà. Tối thả hoa đăng lung linh trên sông Hoài phố cổ Hội An."),
                    AiRoadmapTaskStep(dayOffset = 16, scheduledTime = "08:00", phase = "Chặng 4: Duyên hải Nam Trung Bộ (Quy Nhơn - Phú Yên)", title = "Eo Gió Quy Nhơn & Ghềnh Đá Đĩa Phú Yên", instruction = "Ngắm bình minh Kỳ Co - Eo Gió, ghé thăm Ghềnh Đá Đĩa độc nhất vô nhị và hải đăng Đại Lãnh."),
                    AiRoadmapTaskStep(dayOffset = 20, scheduledTime = "08:00", phase = "Chặng 5: Biển đảo & Cao nguyên (Nha Trang - Đà Lạt)", title = "Thành phố biển Nha Trang -> Thành phố sương mù Đà Lạt", instruction = "Tắm biển vịnh Nha Trang, leo đèo Khánh Lê lên Đà Lạt mộng mơ, săn mây đồi chè Cầu Đất."),
                    AiRoadmapTaskStep(dayOffset = 25, scheduledTime = "08:30", phase = "Chặng 6: Đông Nam Bộ (TP. Hồ Chí Minh)", title = "Khám phá Sài Gòn phồn hoa", instruction = "Tham quan Dinh Độc Lập, Nhà thờ Đức Bà, Bưu điện trung tâm, dạo phố đi bộ Nguyễn Huệ."),
                    AiRoadmapTaskStep(dayOffset = 28, scheduledTime = "07:30", phase = "Chặng 7: Miền Tây sông nước (Cần Thơ - Cà Mau)", title = "Chợ nổi Cái Răng & Rừng tràm Trà Sư", instruction = "Đi thuyền chợ nổi Cái Răng sáng sớm, ngắm rừng tràm xanh mướt, thưởng thức lẩu mắm miền Tây."),
                    AiRoadmapTaskStep(dayOffset = 30, scheduledTime = "09:00", phase = "Chặng 7: Miền Tây sông nước (Cần Thơ - Cà Mau)", title = "Chạm mốc Đất Mũi Cà Mau - Hoàn thành chuyến đi", instruction = "Chụp ảnh lưu niệm tại cột mốc tọa độ quốc gia GPS 0001 Đất Mũi Cà Mau. Kết thúc hành trình tuyệt vời!")
                )
                val plan = AiRoadmapPlan(
                    title = "Hành trình Phượt Xuyên Việt 30 ngày (Bắc - Trung - Nam)",
                    category = "Du lịch",
                    icon = "🛵",
                    totalDays = 30,
                    description = "Lộ trình xuyên suốt chiều dài đất nước qua các điểm đến biểu tượng từ Thủ đô Hà Nội qua Cố đô Huế, Hội An, Đà Lạt đến Cột mốc Đất Mũi Cà Mau.",
                    tasks = tasks,
                    planType = "MULTI_DAY"
                )
                Pair("Tôi đã lên lịch trình chi tiết 30 ngày phượt Xuyên Việt từ Bắc vào Nam cho bạn:", plan)
            }
            p.contains("lúa") || p.contains("gạo") -> {
                val tasks = listOf(
                    AiRoadmapTaskStep(dayOffset = 0, scheduledTime = "07:00", phase = "Giai đoạn 1: Chuẩn bị giống & Làm đất", title = "Ngâm ủ hạt giống lúa & Cày bừa ruộng", instruction = "Xử lý giống bằng nước ấm 3 sôi 2 lạnh, ngâm ủ nứt nanh. Cày bừa trục phẳng mặt ruộng."),
                    AiRoadmapTaskStep(dayOffset = 3, scheduledTime = "07:30", phase = "Giai đoạn 1: Chuẩn bị giống & Làm đất", title = "Gieo mạ / Gieo sạ hàng", instruction = "Sạ đều tay trên mặt luống có rãnh thoát nước, giữ ẩm mặt ruộng cho rễ mạ bám sâu."),
                    AiRoadmapTaskStep(dayOffset = 15, scheduledTime = "07:30", phase = "Giai đoạn 2: Cây con & Đẻ nhánh", title = "Bón thúc đợt 1 (Thúc đẻ nhánh)", instruction = "Bón phân đạm và lân kích thích đẻ nhánh sớm, giữ mức nước nông 2-3cm."),
                    AiRoadmapTaskStep(dayOffset = 35, scheduledTime = "07:30", phase = "Giai đoạn 3: Phân hóa đòng", title = "Bón đón đòng & Rút nước phơi ruộng", instruction = "Rút nước phơi ruộng nứt chân chim để hãm nhánh vô hiệu, bón đón đòng đủ kali."),
                    AiRoadmapTaskStep(dayOffset = 55, scheduledTime = "08:00", phase = "Giai đoạn 4: Trỗ bông & Phòng sâu rầy", title = "Phòng ngừa đạo ôn cổ bông & Rầy nâu", instruction = "Kiểm tra sâu cuốn lá và rầy nâu trước khi lúa trỗ, phun thuốc bảo vệ đòng lúa."),
                    AiRoadmapTaskStep(dayOffset = 75, scheduledTime = "08:00", phase = "Giai đoạn 5: Ngậm sữa & Chắc hạt", title = "Bơm nước ngọt nuôi hạt & Giữ lá đòng", instruction = "Giữ lá đòng xanh bền để quang hợp nuôi hạt mẩy vàng, phòng chuột cắn phá."),
                    AiRoadmapTaskStep(dayOffset = 100, scheduledTime = "06:30", phase = "Giai đoạn 6: Thu hoạch", title = "Gặt lúa mùa chín vàng rộ", instruction = "Lúa chín trên 85% diện tích bông, điều máy gặt đập liên hợp thu hoạch nhanh gọn.")
                )
                val plan = AiRoadmapPlan(
                    title = "Kế hoạch Canh tác Lúa nước chất lượng cao (100 ngày)",
                    category = "Nông nghiệp",
                    icon = "🌾",
                    totalDays = 100,
                    description = "Quy trình chăm sóc lúa từng giai đoạn từ ngâm giống, sạ mạ, đẻ nhánh, bón đón đòng đến gặt lúa vàng.",
                    tasks = tasks,
                    planType = "MULTI_DAY"
                )
                Pair("Tôi đã thiết lập lộ trình canh tác lúa 100 ngày cho bạn:", plan)
            }
            p.contains("học") || p.contains("tiếng anh") || p.contains("thi") -> {
                val tasks = listOf(
                    AiRoadmapTaskStep(dayOffset = 0, scheduledTime = "08:00", phase = "Tháng 1: Củng cố Nền tảng", title = "Đánh giá trình độ & Lập danh sách 1000 từ vựng cốt lõi", instruction = "Làm bài test đầu vào, ghi chú từ vựng theo chủ đề gia đình, công việc, du lịch."),
                    AiRoadmapTaskStep(dayOffset = 10, scheduledTime = "19:30", phase = "Tháng 1: Củng cố Nền tảng", title = "Chuẩn hóa bảng phiên âm IPA & Nghe cơ bản", instruction = "Luyện phát âm chuẩn 44 âm IPA, nghe podcast tiếng Anh 20 phút mỗi ngày."),
                    AiRoadmapTaskStep(dayOffset = 25, scheduledTime = "19:30", phase = "Tháng 1: Củng cố Nền tảng", title = "Nắm vững 6 thì thông dụng trong giao tiếp", instruction = "Luyện tập thì Hiện tại đơn, Quá khứ đơn, Tương lai đơn, Hiện tại tiếp diễn và Hoàn thành."),
                    AiRoadmapTaskStep(dayOffset = 40, scheduledTime = "19:30", phase = "Tháng 2: Phát triển Kỹ năng Phản xạ", title = "Thực hành phương pháp Shadowing (Nói nhại)", instruction = "Chọn video ngắn 3-5 phút, nói nhại theo ngữ điệu người bản xứ để tăng độ trôi chảy."),
                    AiRoadmapTaskStep(dayOffset = 50, scheduledTime = "20:00", phase = "Tháng 2: Phát triển Kỹ năng Phản xạ", title = "Tập viết nhật ký tiếng Anh ngắn & Tự thuyết trình", instruction = "Viết 1 đoạn văn 100 từ kể về ngày hôm nay, quay video tự nói lại bằng tiếng Anh."),
                    AiRoadmapTaskStep(dayOffset = 60, scheduledTime = "09:00", phase = "Tổng kết & Đánh giá", title = "Kiểm tra tiến bộ & Giao tiếp thực chiến", instruction = "Làm bài kiểm tra đánh giá sau 2 tháng, tham gia câu lạc bộ tiếng Anh giao tiếp.")
                )
                val plan = AiRoadmapPlan(
                    title = "Lộ trình Tự học Tiếng Anh Giao tiếp bứt phá (60 ngày)",
                    category = "Học tập",
                    icon = "📚",
                    totalDays = 60,
                    description = "Phương pháp học từ vựng, phát âm IPA, ngữ pháp nền tảng đến phản xạ nói nhại và giao tiếp tự tin.",
                    tasks = tasks,
                    planType = "MULTI_DAY"
                )
                Pair("Tôi đã thiết lập lộ trình học tập 60 ngày dành cho bạn:", plan)
            }
            else -> {
                val tasks = listOf(
                    AiRoadmapTaskStep(dayOffset = 0, scheduledTime = "08:00", phase = "Chặng 1: Khởi động & Chuẩn bị", title = "Khởi đầu kế hoạch: $prompt", instruction = "Chuẩn bị nguồn lực, dụng cụ và tài liệu cần thiết để bắt đầu hành trình thuận lợi."),
                    AiRoadmapTaskStep(dayOffset = 5, scheduledTime = "08:30", phase = "Chặng 1: Khởi động & Chuẩn bị", title = "Thực hiện bước tiền đề & Đánh giá sơ bộ", instruction = "Tiến hành các bước cơ bản ban đầu, ghi chép lại kết quả để điều chỉnh kịp thời."),
                    AiRoadmapTaskStep(dayOffset = 12, scheduledTime = "09:00", phase = "Chặng 2: Tăng tốc & Triển khai chính", title = "Đẩy mạnh các hoạt động trọng tâm", instruction = "Tập trung triển khai khối lượng công việc chính theo kế hoạch đề ra."),
                    AiRoadmapTaskStep(dayOffset = 20, scheduledTime = "08:30", phase = "Chặng 2: Tăng tốc & Triển khai chính", title = "Kiểm tra tiến độ & Khắc phục trở ngại", instruction = "Rà soát lại những việc đã làm được và các điểm cần tối ưu cải thiện."),
                    AiRoadmapTaskStep(dayOffset = 30, scheduledTime = "09:00", phase = "Chặng 3: Hoàn thiện & Đích đến", title = "Về đích & Tổng kết thành quả", instruction = "Hoàn tất các bước cuối cùng, ăn mừng thành công và đúc rút kinh nghiệm giá trị.")
                )
                val plan = AiRoadmapPlan(
                    title = "Lộ trình Kế hoạch: ${prompt.take(40)}",
                    category = "Đời sống",
                    icon = "✨",
                    totalDays = 30,
                    description = "Kế hoạch được tùy chỉnh từng mốc thời gian giúp bạn hoàn thành mục tiêu suôn sẻ.",
                    tasks = tasks,
                    planType = "MULTI_DAY"
                )
                Pair("Tôi đã phác thảo lộ trình thực tế cho mục tiêu của bạn:", plan)
            }
        }
    }

    /**
     * Sinh văn bản yêu cầu hoàn chỉnh bằng tiếng Việt tự nhiên để nhờ AI ngoài
     * lập Lộ trình & Kế hoạch Đa tháng / Sự kiện chuẩn xác.
     */
    fun generateExternalRoadmapPrompt(
        topic: String,
        startDate: String = "2026-10-29",
        durationDays: Int? = null,
        category: String = "Nông nghiệp",
        planType: RoadmapPlanType = RoadmapPlanType.AUTO
    ): String {
        val cleanTopic = topic.trim().ifBlank { "Lộ trình kế hoạch theo nhu cầu" }
        val validDays = durationDays?.takeIf { it > 0 }
        val analysis = analyzeRoadmapIntent(cleanTopic, validDays, planType)
        val lower = cleanTopic.lowercase()

        val categoryEmoji = when {
            category.contains("Nông nghiệp") || lower.contains("ngô") || lower.contains("lúa") || lower.contains("cà chua") -> "🌱"
            category.contains("Du lịch") || lower.contains("phượt") || lower.contains("bay") || lower.contains("chuyến bay") || lower.contains("đi chơi") -> "✈️"
            category.contains("Học tập") || lower.contains("học") || lower.contains("thi") || lower.contains("tiếng") -> "📚"
            category.contains("Sức khỏe") || lower.contains("khám") || lower.contains("chạy") || lower.contains("gym") -> "🏥"
            else -> "🎯"
        }

        val typeDescription = when (analysis.detectedType) {
            RoadmapPlanType.SHORT_EVENT -> "Sự kiện ngắn có thời điểm cố định (vài tiếng đến 1-2 ngày, ví dụ chuyến bay, khám bệnh, thi cử, phỏng vấn)"
            RoadmapPlanType.TIME_BOUND -> "Công việc có thời hạn (vài ngày đến 2 tuần, ví dụ chuyển nhà, hoàn tất dự án)"
            RoadmapPlanType.HYBRID -> "Lịch trình hỗn hợp (Thời gian chuẩn bị trước + Sự kiện chính + Thời gian theo dõi sau sự kiện)"
            RoadmapPlanType.MULTI_DAY -> "Kế hoạch nhiều ngày (tự căn cứ theo thời gian người dùng nêu trong yêu cầu)"
            RoadmapPlanType.AUTO -> "Tự động phân loại và xác định số ngày thực tế theo nội dung yêu cầu"
        }

        val eventDetailsBuilder = StringBuilder()
        if (analysis.detectedEventDate != null) eventDetailsBuilder.append("- Ngày diễn ra sự kiện: ${analysis.detectedEventDate}\n")
        if (analysis.detectedEventTime != null) eventDetailsBuilder.append("- Giờ sự kiện: ${analysis.detectedEventTime}\n")
        if (analysis.detectedDurationHours != null) eventDetailsBuilder.append("- Thời lượng sự kiện: ${analysis.detectedDurationHours.toInt()} tiếng\n")
        if (analysis.detectedOrigin != null) eventDetailsBuilder.append("- Nơi xuất phát: ${analysis.detectedOrigin}\n")
        if (analysis.detectedDestination != null) eventDetailsBuilder.append("- Điểm đến: ${analysis.detectedDestination}\n")
        if (analysis.detectedTimezone != null) eventDetailsBuilder.append("- Múi giờ: ${analysis.detectedTimezone}\n")
        if (analysis.detectedPrepDays != null) eventDetailsBuilder.append("- Thời gian chuẩn bị trước sự kiện: ${analysis.detectedPrepDays} ngày\n")
        if (analysis.detectedFollowUpDays != null) eventDetailsBuilder.append("- Thời gian theo dõi sau sự kiện: ${analysis.detectedFollowUpDays} ngày\n")

        val eventDetailsStr = eventDetailsBuilder.toString().trim()
        val durationInputLine = if (validDays != null) "- Số ngày mong muốn: $validDays ngày\n" else ""
        val totalDaysRule = if (validDays != null) {
            "1. Trước khi lập lịch, hãy xác định đây là sự kiện ngắn, công việc có thời hạn hay kế hoạch dài ngày. KHÔNG mặc định kéo dài thành $validDays ngày nếu thực tế chỉ là sự kiện ngắn (ví dụ chuyến bay 4 tiếng chỉ lập các mốc quanh chuyến bay trong 1-2 ngày)."
        } else {
            "1. Tự xác định tổng số ngày thực tế dựa hoàn toàn vào nội dung yêu cầu của tôi (ví dụ: nếu tôi ghi \"1 tuần\" thì lập 7 ngày, nếu là sự kiện vài tiếng hoặc 1-2 ngày thì chỉ lập đúng từng đó ngày, KHÔNG tự kéo dài thành 30 hay 90 ngày)."
        }
        val totalDaysTemplateLine = if (validDays != null) {
            val effectiveTotalDays = if (analysis.isShortEvent) analysis.suggestedDurationDays else validDays
            "Tổng số ngày: $effectiveTotalDays ngày"
        } else {
            "Tổng số ngày: [Tự ghi đúng tổng số ngày thực tế phù hợp với yêu cầu, ví dụ: 7 ngày]"
        }
        val timezoneSample = if (analysis.detectedTimezone != null) " | Múi giờ: ${analysis.detectedTimezone}" else ""

        return """
Hãy đóng vai trò là chuyên gia thiết kế Lộ trình & Kế hoạch chuyên nghiệp. Hãy giúp tôi tạo một lộ trình chuẩn xác cho yêu cầu sau:

NỘI DUNG YÊU CẦU:
"$cleanTopic"

THÔNG TIN ĐẦU VÀO:
- Ngày bắt đầu kế hoạch: $startDate
$durationInputLine- Phân loại lộ trình mong muốn: ${analysis.detectedType.displayName} ($typeDescription)
- Lĩnh vực: $category $categoryEmoji
${if (eventDetailsStr.isNotBlank()) "THÔNG TIN SỰ KIỆN ĐÃ NHẬN DIỆN ĐƯỢC:\n$eventDetailsStr\n" else ""}
QUY TẮC BẮT BUỘC KHI LẬP LỊCH TRÌNH:
$totalDaysRule
2. Với SỰ KIỆN NGẮN (chuyến bay, đi khám, thi cử, phỏng vấn...): Tạo 5 đến 12 mốc thực tế quanh sự kiện và ghi đúng Tổng số ngày thực tế (1 đến 2 ngày). KHÔNG tạo việc lặp lại vô nghĩa.
3. Với LỊCH TRÌNH HỖN HỢP: Tách rõ 3 phần: chuẩn bị trước sự kiện, lúc diễn ra sự kiện, và theo dõi/ổn định sau sự kiện.
4. XỬ LÝ SỰ KIỆN QUA ĐÊM & MÚI GIỜ:
   - Nếu sự kiện bắt đầu đêm (ví dụ 23:00 Ngày 1) và kéo dài qua nửa đêm sang sáng hôm sau (02:00 - 04:00): các mốc sau 00:00 PHẢI chuyển sang Ngày tiếp theo (ví dụ Ngày 2).
   - Nếu có chênh lệch múi giờ (ví dụ Hàn Quốc KST UTC+9 sang Việt Nam ICT UTC+7), ghi rõ múi giờ ở từng mốc.
   - Không tự bịa số hiệu chuyến bay, nhà ga khi chưa cung cấp (ghi chú "cần đối chiếu vé thật").

CÁCH TRÌNH BÀY CÂU TRẢ LỜI (BẮT BUỘC):
Hãy viết câu trả lời hoàn toàn bằng TIẾNG VIỆT BÌNH THƯỜNG, sạch sẽ, dễ đọc theo đúng mẫu dưới đây để tôi sao chép dán thẳng vào ứng dụng:

=== LỘ TRÌNH KẾ HOẠCH ===
Tên lộ trình: $cleanTopic
Lĩnh vực: $category
Biểu tượng: $categoryEmoji
$totalDaysTemplateLine
Loại kế hoạch: ${analysis.detectedType.displayName}
${if (analysis.detectedEventDate != null) "Ngày sự kiện: ${analysis.detectedEventDate}" else ""}
${if (analysis.detectedEventTime != null) "Giờ sự kiện: ${analysis.detectedEventTime}" else ""}
${if (analysis.detectedTimezone != null) "Múi giờ: ${analysis.detectedTimezone}" else ""}
Mô tả ngắn: [Tóm tắt ngắn gọn mục tiêu và các chặng chính của lộ trình]

Danh sách các mốc công việc:
- Ngày 1 | 08:00 | Tên công việc cụ thể | Hướng dẫn chi tiết, giấy tờ hoặc lưu ý an toàn | Ưu tiên: Cao | Chuông: To$timezoneSample
- Ngày 2 | 09:00 | Tên công việc tiếp theo | Hướng dẫn chi tiết cần làm | Ưu tiên: Bình thường | Chuông: Thường$timezoneSample

Quy tắc định dạng từng dòng mốc:
1. CHỈ trả lời đúng phần mẫu từ "=== LỘ TRÌNH KẾ HOẠCH ===" đến dòng mốc công việc cuối cùng để tôi sao chép ngay. TUYỆT ĐỐI KHÔNG viết lời chào mở đầu, KHÔNG thêm mục "Lưu ý:", "Ghi chú:", "Mẹo:", "Bản đồ", nguồn tham khảo hay bất kỳ giải thích nào ở cuối câu trả lời.
2. Trình bày toàn bộ bằng tiếng Việt bình thường, KHÔNG dùng mã lập trình hay ký hiệu ngoặc nhọn.
3. Mỗi mốc viết trên 1 dòng bắt đầu bằng dấu "-", các phần ngăn cách bằng dấu "|".
4. Cột ngày ghi dạng "Ngày 1", "Ngày 2", "Ngày 3"... tính từ ngày bắt đầu.
5. Cột giờ dùng định dạng 24 giờ (ví dụ 07:30, 19:00, 23:15).
6. Mức ưu tiên chỉ ghi: Cao, Bình thường hoặc Thấp.
7. Mục Chuông chỉ ghi "To" (báo thức lớn cho việc quan trọng dễ quên/lỡ giờ) hoặc "Thường" (thông báo êm).
        """.trimIndent()
    }

    private fun isTrailingAiNoteLine(lowerLine: String): Boolean {
        val trimmed = lowerLine.trimStart('#', '*', '-', '•', ' ').trim()
        return trimmed.startsWith("=== hết") ||
            trimmed.startsWith("lưu ý:") ||
            trimmed == "lưu ý" ||
            trimmed.startsWith("ghi chú:") ||
            trimmed == "ghi chú" ||
            trimmed.startsWith("chú ý:") ||
            trimmed.startsWith("bản đồ") ||
            trimmed.startsWith("nguồn:") ||
            trimmed == "nguồn" ||
            trimmed.startsWith("mẹo:") ||
            trimmed.startsWith("có thể bạn cũng quan tâm")
    }

    /**
     * Phân tích văn bản tiếng Việt (hoặc chuỗi JSON cũ) do AI ngoài sinh ra
     * để tạo thành một đối tượng AiRoadmapPlan hoàn chỉnh.
     */
    fun parseExternalRoadmap(rawInput: String): Pair<AiRoadmapPlan?, String?> {
        val rawText = rawInput.trim()
        if (rawText.isBlank()) {
            return Pair(null, "Nội dung dán vào đang trống. Vui lòng dán câu trả lời lộ trình từ AI khác.")
        }

        // 1. Vẫn hỗ trợ tương thích ngược nếu người dùng dán khối JSON cũ
        try {
            var jsonString: String? = null
            val jsonBlockRegex = "```(?:json)?\\s*([\\s\\S]*?)\\s*```".toRegex()
            val match = jsonBlockRegex.find(rawText)
            if (match != null) {
                jsonString = match.groupValues[1].trim()
            } else if (rawText.contains("{") && rawText.contains("}") &&
                (rawText.contains("\"tasks\"") || rawText.contains("\"steps\"") || rawText.contains("\"roadmap\""))
            ) {
                val start = rawText.indexOf("{")
                val end = rawText.lastIndexOf("}")
                if (start in 0 until end) {
                    jsonString = rawText.substring(start, end + 1).trim()
                }
            }

            if (!jsonString.isNullOrBlank() && jsonString.contains("{")) {
                val planJson = JSONObject(jsonString)
                val title = planJson.optString("title").ifBlank {
                    planJson.optString("roadmapTitle", "Lộ trình AI").ifBlank { "Lộ trình Kế hoạch" }
                }
                val category = planJson.optString("category", "Đời sống")
                val icon = planJson.optString("icon", "🌱")
                var totalDays = planJson.optInt("totalDays", 0)
                val description = planJson.optString("description", "")
                val planType = planJson.optString("planType", "MULTI_DAY")
                val eventDate = if (planJson.has("eventDate")) planJson.optString("eventDate") else null
                val eventTime = if (planJson.has("eventTime")) planJson.optString("eventTime") else null
                val durationMin = if (planJson.has("eventDurationMinutes")) planJson.optInt("eventDurationMinutes") else null
                val timezone = if (planJson.has("timezone")) planJson.optString("timezone") else null
                val prepDays = if (planJson.has("preparationDays")) planJson.optInt("preparationDays") else null
                val followUpDays = if (planJson.has("followUpDays")) planJson.optInt("followUpDays") else null

                val tasksArray = planJson.optJSONArray("tasks")
                    ?: planJson.optJSONArray("steps")
                    ?: planJson.optJSONArray("roadmap")

                if (tasksArray != null && tasksArray.length() > 0) {
                    val tasksList = mutableListOf<AiRoadmapTaskStep>()
                    var maxOffset = 0
                    var prevTimeMinutes = -1
                    var overnightDayAdded = 0

                    for (i in 0 until tasksArray.length()) {
                        val tObj = tasksArray.optJSONObject(i) ?: continue
                        var dayOffset = when {
                            tObj.has("dayOffset") -> tObj.optInt("dayOffset", 0)
                            tObj.has("day") -> maxOf(0, tObj.optInt("day", 1) - 1)
                            tObj.has("dayNumber") -> maxOf(0, tObj.optInt("dayNumber", 1) - 1)
                            else -> i * 5
                        }

                        val rawTime = tObj.optString("scheduledTime", "08:00").ifBlank {
                            tObj.optString("time", "08:00")
                        }
                        val normalizedTime = normalizeTime(rawTime)
                        val phase = tObj.optString("phase").ifBlank { "Giai đoạn ${i + 1}" }
                        val taskTitle = tObj.optString("title").ifBlank { "Công việc mốc ngày ${dayOffset + 1}" }
                        val instr = tObj.optString("instruction", "")
                        val priority = tObj.optString("priority", "Bình thường")
                        val hasLoudAlarm = tObj.optBoolean("hasLoudAlarm", false)
                        val tTimezone = if (tObj.has("timezone")) tObj.optString("timezone") else timezone

                        val parts = normalizedTime.split(":")
                        val curMinutes = (parts.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (parts.getOrNull(1)?.toIntOrNull() ?: 0)
                        if (prevTimeMinutes >= 20 * 60 && curMinutes <= 6 * 60 && dayOffset == 0 && overnightDayAdded == 0) {
                            overnightDayAdded = 1
                        }
                        if (overnightDayAdded > 0 && dayOffset == 0) {
                            dayOffset += overnightDayAdded
                        }
                        prevTimeMinutes = curMinutes

                        if (dayOffset > maxOffset) maxOffset = dayOffset

                        tasksList.add(
                            AiRoadmapTaskStep(
                                dayOffset = dayOffset,
                                scheduledTime = normalizedTime,
                                phase = phase,
                                title = taskTitle,
                                instruction = instr,
                                priority = priority,
                                hasLoudAlarm = hasLoudAlarm,
                                timezone = tTimezone
                            )
                        )
                    }

                    if (tasksList.isNotEmpty()) {
                        tasksList.sortBy { it.dayOffset }
                        val isShortOrEvent = planType == "SHORT_EVENT" || (maxOffset <= 1 && totalDays >= 30)
                        if (isShortOrEvent || totalDays <= 0) {
                            totalDays = maxOffset + 1
                        }
                        return Pair(
                            AiRoadmapPlan(
                                title = title,
                                category = category,
                                icon = icon.ifBlank { "🌱" },
                                totalDays = totalDays,
                                description = description,
                                tasks = tasksList,
                                planType = planType,
                                eventDate = eventDate,
                                eventTime = eventTime,
                                eventDurationMinutes = durationMin,
                                timezone = timezone,
                                preparationDays = prepDays,
                                followUpDays = followUpDays
                            ),
                            null
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.d("AiScheduleService", "Not legacy roadmap JSON, trying Vietnamese text parser: ${e.message}")
        }

        // 2. Phân tích văn bản tiếng Việt dễ đọc
        val vnRoadmap = parseVietnameseRoadmapText(rawText)
        if (vnRoadmap != null && vnRoadmap.tasks.isNotEmpty()) {
            return Pair(vnRoadmap, null)
        }

        return Pair(
            null,
            "Chưa nhận diện được danh sách các mốc công việc trong nội dung vừa dán. Hãy đảm bảo mỗi mốc có ghi ngày (ví dụ: - Ngày 1 | 08:00 | Giai đoạn | Tên việc | Chi tiết) hoặc dùng nút 'Tạo yêu cầu ngay' để lấy mẫu chuẩn cho AI."
        )
    }

    private fun parseVietnameseRoadmapText(rawText: String): AiRoadmapPlan? {
        var title = ""
        var category = "Đời sống"
        var icon = "🌱"
        var totalDays = 0
        var planType = "MULTI_DAY"
        var eventDate: String? = null
        var eventTime: String? = null
        var timezone: String? = null
        var description = ""
        var currentPhaseHeading = "Giai đoạn 1"

        val tasksList = mutableListOf<AiRoadmapTaskStep>()
        var maxOffset = 0
        var prevTimeMinutes = -1
        var overnightDayAdded = 0

        val dayNumRegex = """(?:ngày\s*(?:thứ\s*)?|day\s*)(\d+)""".toRegex(RegexOption.IGNORE_CASE)
        val timeRegex = """([0-2]?\d[:h][0-5]\d|[0-2]?\d\s*giờ(?:\s*[0-5]?\d)?)""".toRegex(RegexOption.IGNORE_CASE)

        for (rawLine in rawText.lines()) {
            val cleanLine = stripMarkdownDecoration(rawLine).trim()
            if (cleanLine.isBlank()) continue
            val lower = cleanLine.lowercase(Locale.getDefault())

            // Dừng đọc nếu gặp phần lưu ý / bản đồ / nguồn tham khảo thừa ở cuối sau khi đã có danh sách mốc
            if (tasksList.isNotEmpty() && isTrailingAiNoteLine(lower)) {
                break
            }

            // Bỏ qua dòng phân cách/quy tắc
            if (lower.startsWith("===") || lower.startsWith("danh sách các mốc") ||
                lower.startsWith("cách trình bày") || lower.startsWith("quy tắc định dạng")
            ) {
                continue
            }

            // Đọc các dòng thông tin chung
            when {
                lower.startsWith("tên lộ trình:") || lower.startsWith("tiêu đề:") -> {
                    val v = cleanLine.substringAfter(":").trim()
                    if (v.isNotBlank() && !v.startsWith("[")) title = v
                    continue
                }
                lower.startsWith("lĩnh vực:") || lower.startsWith("danh mục:") -> {
                    val v = cleanLine.substringAfter(":").trim()
                    if (v.isNotBlank() && !v.startsWith("[")) category = v
                    continue
                }
                lower.startsWith("biểu tượng:") || lower.startsWith("icon:") -> {
                    val v = cleanLine.substringAfter(":").trim()
                    icon = normalizeIconCandidate(v, icon)
                    continue
                }
                lower.startsWith("tổng số ngày:") || lower.startsWith("thời lượng:") -> {
                    val digits = """\d+""".toRegex().find(cleanLine.substringAfter(":"))?.value?.toIntOrNull()
                    if (digits != null && digits > 0) totalDays = digits
                    continue
                }
                lower.startsWith("loại kế hoạch:") -> {
                    val pVal = cleanLine.substringAfter(":").lowercase(Locale.getDefault())
                    planType = when {
                        pVal.contains("ngắn") || pVal.contains("short") -> "SHORT_EVENT"
                        pVal.contains("thời hạn") || pVal.contains("time_bound") -> "TIME_BOUND"
                        pVal.contains("hỗn hợp") || pVal.contains("hybrid") -> "HYBRID"
                        else -> "MULTI_DAY"
                    }
                    continue
                }
                lower.startsWith("ngày sự kiện:") -> {
                    eventDate = cleanLine.substringAfter(":").trim().takeIf { it.isNotBlank() }
                    continue
                }
                lower.startsWith("giờ sự kiện:") -> {
                    eventTime = cleanLine.substringAfter(":").trim().takeIf { it.isNotBlank() }
                    continue
                }
                lower.startsWith("múi giờ:") -> {
                    timezone = cleanLine.substringAfter(":").trim().takeIf { it.isNotBlank() }
                    continue
                }
                lower.startsWith("mô tả ngắn:") || lower.startsWith("mô tả:") || lower.startsWith("tóm tắt:") -> {
                    val v = cleanLine.substringAfter(":").trim()
                    if (v.isNotBlank() && !v.startsWith("[")) description = v
                    continue
                }
            }

            // Nhận diện dòng tiêu đề Giai đoạn / Chặng (VD: "### Giai đoạn 1: Chuẩn bị" hoặc "Chặng 2: Tăng tốc")
            if (!cleanLine.contains("|") &&
                (lower.startsWith("#") || lower.startsWith("giai đoạn") || lower.startsWith("chặng") ||
                    lower.startsWith("tháng ") || lower.startsWith("tuần ")) &&
                dayNumRegex.find(cleanLine) == null
            ) {
                currentPhaseHeading = cleanLine.trimStart('#', ' ', '-', '•', '*').trim()
                continue
            }

            // 1. Trường hợp chuẩn ngăn cách bằng dấu "|"
            if (cleanLine.contains("|")) {
                val segments = cleanLine.split("|").map { it.trimStart('-', '•', '*', ' ').trim() }.filter { it.isNotBlank() }
                if (segments.size >= 2) {
                    var dayOffset = -1
                    var timeStr = "08:00"
                    var phase = ""
                    var taskTitle = ""
                    val instrParts = mutableListOf<String>()
                    var priority = "Bình thường"
                    var hasLoudAlarm = false
                    var taskTimezone: String? = timezone

                    val consumedIndices = mutableSetOf<Int>()

                    // Quét trước các cặp từ khóa rõ ràng
                    segments.forEachIndexed { idx, seg ->
                        val sLower = seg.lowercase(Locale.getDefault())
                        when {
                            sLower.startsWith("ưu tiên:") || sLower.startsWith("mức ưu tiên:") -> {
                                val pVal = seg.substringAfter(":").trim().lowercase(Locale.getDefault())
                                priority = when {
                                    pVal.contains("cao") -> "Cao"
                                    pVal.contains("thấp") -> "Thấp"
                                    else -> "Bình thường"
                                }
                                consumedIndices.add(idx)
                            }
                            sLower.startsWith("chuông:") || sLower.startsWith("báo thức:") || sLower.startsWith("loại chuông:") -> {
                                val bVal = seg.substringAfter(":").trim().lowercase(Locale.getDefault())
                                hasLoudAlarm = !(bVal.contains("thường") || bVal.contains("êm") || bVal.contains("nhẹ") || bVal.contains("tắt") || bVal.contains("không")) &&
                                    (bVal.contains("to") || bVal.contains("lớn") || bVal.contains("mạnh") || bVal.contains("bật") || bVal.contains("có"))
                                consumedIndices.add(idx)
                            }
                            sLower.startsWith("múi giờ:") -> {
                                taskTimezone = seg.substringAfter(":").trim().takeIf { it.isNotBlank() }
                                consumedIndices.add(idx)
                            }
                        }
                    }

                    // Phân tích ngày, giờ và các cột còn lại theo thứ tự
                    val remainingPositional = mutableListOf<String>()
                    segments.forEachIndexed { idx, seg ->
                        if (idx in consumedIndices) return@forEachIndexed
                        val dMatch = if (dayOffset < 0) dayNumRegex.find(seg) else null
                        val tMatch = timeRegex.find(seg)

                        if (idx == 0 && dMatch != null) {
                            dayOffset = maxOf(0, (dMatch.groupValues[1].toIntOrNull() ?: 1) - 1)
                            // Có thể cột 0 gộp cả giờ: "Ngày 1 (08:00)"
                            if (tMatch != null) {
                                timeStr = normalizeVietnameseTimeMatch(tMatch.groupValues[1])
                            }
                            return@forEachIndexed
                        }
                        if (idx <= 1 && tMatch != null && seg.length <= 20) {
                            timeStr = normalizeVietnameseTimeMatch(tMatch.groupValues[1])
                            return@forEachIndexed
                        }
                        remainingPositional.add(seg)
                    }

                    if (dayOffset >= 0 || remainingPositional.isNotEmpty()) {
                        if (dayOffset < 0) dayOffset = maxOffset

                        if (remainingPositional.size >= 3) {
                            phase = remainingPositional[0]
                            taskTitle = remainingPositional[1]
                            instrParts.addAll(remainingPositional.drop(2))
                        } else if (remainingPositional.size == 2) {
                            val firstLower = remainingPositional[0].lowercase(Locale.getDefault())
                            if (firstLower.startsWith("giai đoạn") || firstLower.startsWith("chặng") || firstLower.startsWith("tháng")) {
                                phase = remainingPositional[0]
                                taskTitle = remainingPositional[1]
                            } else {
                                phase = currentPhaseHeading
                                taskTitle = remainingPositional[0]
                                instrParts.add(remainingPositional[1])
                            }
                        } else if (remainingPositional.size == 1) {
                            phase = currentPhaseHeading
                            taskTitle = remainingPositional[0]
                        }

                        if (taskTitle.isNotBlank()) {
                            val normalizedTime = normalizeTime(timeStr)
                            val timeParts = normalizedTime.split(":")
                            val curMin = (timeParts.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (timeParts.getOrNull(1)?.toIntOrNull() ?: 0)
                            if (prevTimeMinutes >= 20 * 60 && curMin <= 6 * 60 && dayOffset == 0 && overnightDayAdded == 0) {
                                overnightDayAdded = 1
                            }
                            if (overnightDayAdded > 0 && dayOffset == 0) {
                                dayOffset += overnightDayAdded
                            }
                            prevTimeMinutes = curMin

                            if (dayOffset > maxOffset) maxOffset = dayOffset
                            if (phase.isNotBlank()) currentPhaseHeading = phase

                            tasksList.add(
                                AiRoadmapTaskStep(
                                    dayOffset = dayOffset,
                                    scheduledTime = normalizedTime,
                                    phase = phase.ifBlank { currentPhaseHeading },
                                    title = taskTitle,
                                    instruction = instrParts.joinToString(". "),
                                    priority = priority,
                                    hasLoudAlarm = hasLoudAlarm,
                                    timezone = taskTimezone
                                )
                            )
                            continue
                        }
                    }
                }
            }

            // 2. Trường hợp AI ngoài viết dạng câu văn tự nhiên (không có dấu "|"):
            // VD: "- Ngày 1 (07:30): Làm đất và gieo hạt - Cày bừa tơi xốp"
            val dMatch = dayNumRegex.find(cleanLine)
            val tMatch = timeRegex.find(cleanLine)
            if (dMatch != null || (tMatch != null && (cleanLine.startsWith("-") || cleanLine.startsWith("•") || cleanLine.startsWith("*") || """^\d+\.""".toRegex().containsMatchIn(cleanLine)))) {
                var dayOffset = if (dMatch != null) {
                    maxOf(0, (dMatch.groupValues[1].toIntOrNull() ?: 1) - 1)
                } else {
                    maxOffset
                }
                val normalizedTime = if (tMatch != null) normalizeTime(normalizeVietnameseTimeMatch(tMatch.groupValues[1])) else "08:00"

                var body = cleanLine
                    .trimStart('-', '•', '*', ' ')
                    .replace("""^\d+\.""".toRegex(), "")
                if (dMatch != null) body = body.replace(dMatch.value, "")
                if (tMatch != null) body = body.replace(tMatch.value, "")
                body = body.trim(' ', '-', ':', '(', ')', '[', ']', ',', ';')

                if (body.isNotBlank()) {
                    val parts = body.split(" - ", " : ", ": ").map { it.trim() }.filter { it.isNotBlank() }
                    val taskTitle = parts.firstOrNull() ?: body
                    val instr = if (parts.size > 1) parts.drop(1).joinToString(" - ") else ""
                    val hasLoudAlarm = lower.contains("chuông to") || lower.contains("báo thức to") || lower.contains("báo thức lớn")
                    val priority = if (lower.contains("ưu tiên cao") || lower.contains("quan trọng")) "Cao" else "Bình thường"

                    val timeParts = normalizedTime.split(":")
                    val curMin = (timeParts.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (timeParts.getOrNull(1)?.toIntOrNull() ?: 0)
                    if (prevTimeMinutes >= 20 * 60 && curMin <= 6 * 60 && dayOffset == 0 && overnightDayAdded == 0) {
                        overnightDayAdded = 1
                    }
                    if (overnightDayAdded > 0 && dayOffset == 0) {
                        dayOffset += overnightDayAdded
                    }
                    prevTimeMinutes = curMin
                    if (dayOffset > maxOffset) maxOffset = dayOffset

                    tasksList.add(
                        AiRoadmapTaskStep(
                            dayOffset = dayOffset,
                            scheduledTime = normalizedTime,
                            phase = currentPhaseHeading,
                            title = taskTitle,
                            instruction = instr,
                            priority = priority,
                            hasLoudAlarm = hasLoudAlarm,
                            timezone = timezone
                        )
                    )
                }
            }
        }

        if (tasksList.isEmpty()) return null

        tasksList.sortBy { it.dayOffset }
        val isShortOrEvent = planType == "SHORT_EVENT" || (maxOffset <= 1 && totalDays >= 30)
        if (isShortOrEvent || totalDays <= 0) {
            totalDays = maxOffset + 1
        }

        val finalTitle = title.ifBlank { "Lộ trình từ AI ngoài" }
        return AiRoadmapPlan(
            title = finalTitle,
            category = category,
            icon = icon.ifBlank { "🌱" },
            totalDays = totalDays,
            description = description.ifBlank { "Lộ trình được nhập từ câu trả lời tiếng Việt" },
            tasks = tasksList,
            planType = planType,
            eventDate = eventDate,
            eventTime = eventTime,
            timezone = timezone
        )
    }
}

