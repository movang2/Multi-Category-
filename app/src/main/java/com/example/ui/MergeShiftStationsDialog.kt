package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.ShiftStation
import com.example.data.ShiftTask

private val MergeDarkCard = Color(0xFF232529)
private val MergeDarkSubCard = Color(0xFF2B2E33)
private val MergeDarkBorder = Color(0xFF3A3E45)
private val MergeShiftBlue = Color(0xFF075D8C)
private val MergeShiftLightBlue = Color(0xFF38BDF8)
private val MergeTextPrimary = Color(0xFFF3F4F6)
private val MergeTextSecondary = Color(0xFFAEB4BD)

@Composable
fun MergeShiftStationsDialog(
    stations: List<ShiftStation>,
    allShiftTasks: List<ShiftTask>,
    initialSourceStationId: String? = null,
    onDismiss: () -> Unit,
    onConfirmMerge: (sourceStationId: String, targetStationId: String) -> Unit
) {
    val taskCountMap = remember(stations, allShiftTasks) {
        stations.associate { st -> st.id to allShiftTasks.count { it.stationId == st.id } }
    }

    var sourceId by remember(stations, initialSourceStationId) {
        mutableStateOf(
            initialSourceStationId?.takeIf { id -> stations.any { it.id == id } }
                ?: stations.firstOrNull()?.id
        )
    }
    var targetId by remember(stations, sourceId) {
        mutableStateOf(
            stations.firstOrNull { it.id != sourceId }?.id
        )
    }

    val sourceStation = stations.find { it.id == sourceId }
    val targetStation = stations.find { it.id == targetId }
    val availableTargets = stations.filter { it.id != sourceId }

    val mergePlan = remember(sourceStation, targetStation, taskCountMap) {
        if (sourceStation != null && targetStation != null && sourceStation.id != targetStation.id) {
            NotesViewModel.resolveShiftMergePlan(
                sourceStation = sourceStation,
                sourceTaskCount = taskCountMap[sourceStation.id] ?: 0,
                targetStation = targetStation,
                targetTaskCount = taskCountMap[targetStation.id] ?: 0
            )
        } else {
            null
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MergeDarkCard),
            border = BorderStroke(1.dp, MergeDarkBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MergeShiftBlue.copy(alpha = 0.28f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.AutoMirrored.Filled.MergeType,
                                contentDescription = null,
                                tint = MergeShiftLightBlue,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Gom ca làm việc",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = MergeTextPrimary
                        )
                        Text(
                            text = "Chuyển toàn bộ công việc vào chung 1 ca và xóa ca có ít việc hơn",
                            fontSize = 12.sp,
                            color = MergeTextSecondary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "1. Chọn Ca thứ nhất:",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MergeShiftLightBlue
                )
                Spacer(modifier = Modifier.height(6.dp))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    stations.forEach { st ->
                        val count = taskCountMap[st.id] ?: 0
                        val isSelected = st.id == sourceId
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) MergeShiftBlue.copy(alpha = 0.28f) else MergeDarkSubCard,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MergeShiftLightBlue else MergeDarkBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val oldSource = sourceId
                                    sourceId = st.id
                                    if (targetId == st.id) {
                                        targetId = oldSource?.takeIf { it != st.id }
                                            ?: stations.firstOrNull { it.id != st.id }?.id
                                    }
                                }
                                .testTag("merge_source_${st.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = null,
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = MergeShiftLightBlue,
                                            unselectedColor = MergeTextSecondary
                                        )
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "${st.icon} ${st.name}",
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = MergeTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MergeDarkCard,
                                    border = BorderStroke(1.dp, MergeDarkBorder)
                                ) {
                                    Text(
                                        text = "$count việc",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MergeTextSecondary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "2. Chọn Ca thứ hai để gom chung:",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MergeShiftLightBlue
                )
                Spacer(modifier = Modifier.height(6.dp))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    availableTargets.forEach { st ->
                        val count = taskCountMap[st.id] ?: 0
                        val isSelected = st.id == targetId
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) Color(0xFF065F46).copy(alpha = 0.35f) else MergeDarkSubCard,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) Color(0xFF34D399) else MergeDarkBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { targetId = st.id }
                                .testTag("merge_target_${st.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = null,
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = Color(0xFF34D399),
                                            unselectedColor = MergeTextSecondary
                                        )
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "${st.icon} ${st.name}",
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = MergeTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MergeDarkCard,
                                    border = BorderStroke(1.dp, MergeDarkBorder)
                                ) {
                                    Text(
                                        text = "$count việc",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MergeTextSecondary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (mergePlan != null) {
                    Spacer(modifier = Modifier.height(14.dp))
                    val totalAfter = mergePlan.keptOriginalCount + mergePlan.deletedOriginalCount
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF172536),
                        border = BorderStroke(1.dp, MergeShiftLightBlue.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Kết quả sau khi gom:",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MergeShiftLightBlue
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF34D399),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Giữ lại: ${mergePlan.keptStation.icon} ${mergePlan.keptStation.name} (tổng $totalAfter việc)",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MergeTextPrimary
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    tint = Color(0xFFFCA5A5),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Sẽ xóa: ${mergePlan.deletedStation.icon} ${mergePlan.deletedStation.name} (${mergePlan.deletedOriginalCount} việc được chuyển sang)",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color(0xFFFCA5A5)
                                )
                            }
                            Text(
                                text = if (mergePlan.isEqualCount) {
                                    "Hai ca đang có cùng ${mergePlan.keptOriginalCount} việc, hệ thống giữ lại Ca 2 và xóa Ca 1."
                                } else {
                                    "Ca \"${mergePlan.deletedStation.name}\" có ít việc hơn (${mergePlan.deletedOriginalCount} < ${mergePlan.keptOriginalCount}) nên sẽ tự động bị xóa sau khi chuyển."
                                },
                                fontSize = 11.sp,
                                color = MergeTextSecondary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("cancel_merge_shifts_button")
                    ) {
                        Text("Hủy", color = MergeTextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (sourceStation != null && targetStation != null) {
                                onConfirmMerge(sourceStation.id, targetStation.id)
                            }
                        },
                        enabled = mergePlan != null,
                        colors = ButtonDefaults.buttonColors(containerColor = MergeShiftBlue),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("confirm_merge_shifts_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.MergeType, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Gom ca & Xóa ca ít việc", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
