package com.example.utils

import android.content.Intent

data class NotificationLaunchRequest(
    val targetType: String,
    val itemId: String,
    val parentId: String? = null,
    val nonce: Long = System.nanoTime()
)

object NotificationLaunchRouter {
    const val EXTRA_TARGET_TYPE = "LAUNCH_TARGET_TYPE"
    const val EXTRA_ITEM_ID = "LAUNCH_NOTE_ID"
    const val EXTRA_LEGACY_QUICK_ID = "QUICK_NOTE_ID"
    const val EXTRA_IS_QUICK_NOTE = "IS_QUICK_NOTE"
    const val EXTRA_IS_SHIFT_TASK = "IS_SHIFT_TASK"
    const val EXTRA_IS_ROADMAP_TASK = "IS_ROADMAP_TASK"
    const val EXTRA_STATION_ID = "STATION_ID"
    const val EXTRA_ROADMAP_ID = "ROADMAP_ID"

    const val TYPE_SHIFT_TASK = "SHIFT_TASK"
    const val TYPE_ROADMAP_TASK = "ROADMAP_TASK"
    const val TYPE_QUICK_NOTE = "QUICK_NOTE"
    const val TYPE_NOTE = "NOTE"
    const val TYPE_SHIFT_MANAGER = "SHIFT_MANAGER"

    fun resolveFromValues(
        explicitTargetType: String?,
        itemId: String?,
        isShiftTask: Boolean = false,
        isRoadmapTask: Boolean = false,
        isQuickNote: Boolean = false,
        stationId: String? = null,
        roadmapId: String? = null,
        nonce: Long = System.nanoTime()
    ): NotificationLaunchRequest? {
        val cleanType = explicitTargetType?.trim().orEmpty()
        val cleanId = itemId?.trim().orEmpty()

        if (cleanType == TYPE_SHIFT_MANAGER) {
            return NotificationLaunchRequest(
                targetType = TYPE_SHIFT_MANAGER,
                itemId = cleanId,
                parentId = stationId?.takeIf { it.isNotBlank() },
                nonce = nonce
            )
        }

        if (cleanId.isBlank()) return null

        return when {
            cleanType == TYPE_SHIFT_TASK || isShiftTask -> NotificationLaunchRequest(
                targetType = TYPE_SHIFT_TASK,
                itemId = cleanId,
                parentId = stationId?.takeIf { it.isNotBlank() },
                nonce = nonce
            )
            cleanType == TYPE_ROADMAP_TASK || isRoadmapTask -> NotificationLaunchRequest(
                targetType = TYPE_ROADMAP_TASK,
                itemId = cleanId,
                parentId = roadmapId?.takeIf { it.isNotBlank() },
                nonce = nonce
            )
            cleanType == TYPE_QUICK_NOTE || isQuickNote -> NotificationLaunchRequest(
                targetType = TYPE_QUICK_NOTE,
                itemId = cleanId,
                parentId = null,
                nonce = nonce
            )
            else -> NotificationLaunchRequest(
                targetType = TYPE_NOTE,
                itemId = cleanId,
                parentId = null,
                nonce = nonce
            )
        }
    }

    fun resolveFromIntent(intent: Intent?): NotificationLaunchRequest? {
        if (intent == null) return null
        val itemId = intent.getStringExtra(EXTRA_ITEM_ID) ?: intent.getStringExtra(EXTRA_LEGACY_QUICK_ID)
        return resolveFromValues(
            explicitTargetType = intent.getStringExtra(EXTRA_TARGET_TYPE),
            itemId = itemId,
            isShiftTask = intent.getBooleanExtra(EXTRA_IS_SHIFT_TASK, false),
            isRoadmapTask = intent.getBooleanExtra(EXTRA_IS_ROADMAP_TASK, false),
            isQuickNote = intent.getBooleanExtra(EXTRA_IS_QUICK_NOTE, false),
            stationId = intent.getStringExtra(EXTRA_STATION_ID),
            roadmapId = intent.getStringExtra(EXTRA_ROADMAP_ID)
        )
    }

    fun refineTargetType(
        request: NotificationLaunchRequest,
        hasQuickNote: Boolean,
        hasShiftTask: Boolean,
        hasRoadmapTask: Boolean
    ): String {
        if (request.targetType != TYPE_NOTE) return request.targetType
        return when {
            hasQuickNote -> TYPE_QUICK_NOTE
            hasShiftTask -> TYPE_SHIFT_TASK
            hasRoadmapTask -> TYPE_ROADMAP_TASK
            else -> TYPE_NOTE
        }
    }
}
