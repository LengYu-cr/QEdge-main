package me.lengyu.qedge.ui.pages.home

import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import me.lengyu.qedge.hook.item.LevelBoost
import me.lengyu.qedge.hook.item.QLogRedirect
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.qq.ExtraTool
import me.lengyu.qedge.ui.components.dialogs.GlassDialog
import me.lengyu.qedge.ui.components.dialogs.glassDialogSurface
import me.lengyu.qedge.ui.core.theme.AccentBlue
import me.lengyu.qedge.ui.core.theme.AccentGreen
import me.lengyu.qedge.ui.core.theme.QEdgeTheme
import java.io.File

@Composable
fun HomeCommentInputDialog(
    show: Boolean,
    commentText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var text by remember(commentText) { mutableStateOf(commentText) }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                "自定义评论内容",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(16.dp))
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.textSecondary.copy(alpha = 0.08f))
                    .padding(14.dp)
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                    decorationBox = { innerTextField ->
                        if (text.isEmpty()) {
                            Text("说点什么吧...", fontSize = 14.sp, color = colors.textSecondary)
                        }
                        innerTextField()
                    }
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", fontSize = 14.sp, color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onConfirm(text) }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("确定", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White)
                }
            }
        }
    }
}

@Composable
fun HomeMoodScheduleDialog(
    show: Boolean,
    initialTime: String,
    initialText: String,
    onDismiss: () -> Unit,
    onConfirm: (time: String, text: String) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var time by remember(initialTime) { mutableStateOf(initialTime) }
    var text by remember(initialText) { mutableStateOf(initialText) }
    val timeOk = LevelBoost.HH_MM_REGEX.matches(time.trim())
    val canConfirm = timeOk

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                "定时说说设置",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "仅需 HH:mm，无需日期，每天同一时间触发一次",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))
            Text("发送时间 (HH:mm)", fontSize = 13.sp, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.textSecondary.copy(alpha = 0.08f))
                    .padding(14.dp)
            ) {
                BasicTextField(
                    value = time,
                    onValueChange = { v ->
                        time = v.filter { it.isDigit() || it == ':' }.take(5)
                    },
                    textStyle = TextStyle(fontSize = 16.sp, color = colors.textPrimary),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    decorationBox = { innerTextField ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (time.isEmpty()) {
                                Text("08:30", fontSize = 16.sp, color = colors.textSecondary)
                            } else {
                                innerTextField()
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                if (timeOk) "格式正确" else "格式错误",
                                fontSize = 12.sp,
                                color = if (timeOk) AccentGreen else Color(AndroidColor.parseColor("#FF5252"))
                            )
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text("说说内容", fontSize = 13.sp, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.textSecondary.copy(alpha = 0.08f))
                    .padding(14.dp)
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 6,
                    decorationBox = { innerTextField ->
                        if (text.isEmpty()) {
                            Text("今天也要加油哦~", fontSize = 14.sp, color = colors.textSecondary)
                        } else {
                            innerTextField()
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", fontSize = 14.sp, color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (canConfirm) AccentGreen else colors.textSecondary.copy(alpha = 0.3f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                if (!canConfirm) return@clickable
                                onConfirm(time.trim(), text.trim())
                            }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "保存",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (canConfirm) Color.White else colors.textSecondary
                    )
                }
            }
        }
    }
}

/**
 * 图片外显设置弹窗：选择方式（随机文案 / HTTP接口），并编辑对应配置。
 * 接口方式下可选择返回格式（纯文本 / JSON），JSON 时填写解析字段路径。
 */
@Composable
fun HomeImageSummaryDialog(
    show: Boolean,
    mode: String,
    tips: String,
    url: String,
    format: String,
    field: String,
    onDismiss: () -> Unit,
    onConfirm: (mode: String, tips: String, url: String, format: String, field: String) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var curMode by remember(mode) { mutableStateOf(mode) }
    var curTips by remember(tips) { mutableStateOf(tips) }
    var curUrl by remember(url) { mutableStateOf(url) }
    var curFormat by remember(format) { mutableStateOf(format.ifEmpty { "text" }) }
    var curField by remember(field) { mutableStateOf(field) }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                "图片外显设置",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "发送图片时，将图片下方外显文本替换为以下内容",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))
            Text("方式", fontSize = 13.sp, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                ImageSummaryModeOption(
                    label = "随机文案",
                    selected = curMode != "http",
                    onClick = { curMode = "text" },
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(10.dp))
                ImageSummaryModeOption(
                    label = "接口返回",
                    selected = curMode == "http",
                    onClick = { curMode = "http" },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            if (curMode == "http") {
                Text("接口地址", fontSize = 13.sp, color = colors.textPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                ImageSummaryField(
                    value = curUrl,
                    placeholder = "https://example.com/api/summary",
                    onValueChange = { curUrl = it }
                )

                Spacer(modifier = Modifier.height(14.dp))
                Text("返回格式", fontSize = 13.sp, color = colors.textPrimary)
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    ImageSummaryModeOption(
                        label = "纯文本",
                        selected = curFormat != "json",
                        onClick = { curFormat = "text" },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    ImageSummaryModeOption(
                        label = "JSON",
                        selected = curFormat == "json",
                        onClick = { curFormat = "json" },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                if (curFormat == "json") {
                    Text("解析字段", fontSize = 13.sp, color = colors.textPrimary)
                    Spacer(modifier = Modifier.height(6.dp))
                    ImageSummaryField(
                        value = curField,
                        placeholder = "例如 data.msg 或 msg",
                        onValueChange = { curField = it }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "按 . 逐级取值，支持数组下标，例如 data.list[0].msg",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                } else {
                    Text(
                        "每张图片发送前都会请求该接口，直接以返回内容作为外显",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
            } else {
                Text("文案列表", fontSize = 13.sp, color = colors.textPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                ImageSummaryField(
                    value = curTips,
                    placeholder = "多条用逗号分隔，例如：奋斗每一天，加油，冲!",
                    multiLine = true,
                    onValueChange = { curTips = it }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "多条文案每次随机取一条，用逗号(,)分隔",
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", fontSize = 14.sp, color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onConfirm(curMode, curTips.trim(), curUrl.trim(), curFormat, curField.trim()) }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "保存",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageSummaryModeOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = QEdgeTheme.colors
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) AccentGreen.copy(alpha = 0.15f)
                else colors.textSecondary.copy(alpha = 0.08f)
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) AccentGreen else colors.textSecondary
        )
    }
}

@Composable
private fun ImageSummaryField(
    value: String,
    placeholder: String,
    multiLine: Boolean = false,
    fixedHeight: Dp? = null,
    onValueChange: (String) -> Unit
) {
    val colors = QEdgeTheme.colors
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (fixedHeight != null) Modifier.height(fixedHeight) else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.textSecondary.copy(alpha = 0.08f))
            .padding(14.dp)
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
            modifier = if (fixedHeight != null) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
            singleLine = !multiLine,
            maxLines = if (multiLine) Int.MAX_VALUE else 1,
            decorationBox = { innerTextField ->
                if (value.isEmpty()) {
                    Text(placeholder, fontSize = 14.sp, color = colors.textSecondary)
                }
                innerTextField()
            }
        )
    }
}
/**
 * 篡改发送图片比例设置弹窗：输入宽度、高度（整数）。
 */
@Composable
fun HomeImageRatioDialog(
    show: Boolean,
    width: String,
    height: String,
    onDismiss: () -> Unit,
    onConfirm: (width: Int, height: Int) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var curWidth by remember(width) { mutableStateOf(width) }
    var curHeight by remember(height) { mutableStateOf(height) }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                "发送图片比例",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "对所有发送的图片强制设置像素宽高（整数）",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))
            ImageRatioNumberField(
                label = "宽度 (px)",
                value = curWidth,
                placeholder = "例如 1080",
                onValueChange = { curWidth = it }
            )
            Spacer(modifier = Modifier.height(12.dp))
            ImageRatioNumberField(
                label = "高度 (px)",
                value = curHeight,
                placeholder = "例如 1440",
                onValueChange = { curHeight = it }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "宽高必须为正整数，填 0 或留空则不生效",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", fontSize = 14.sp, color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                val w = curWidth.trim().toIntOrNull() ?: 0
                                val h = curHeight.trim().toIntOrNull() ?: 0
                                onConfirm(w, h)
                            }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "保存",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                }
            }
        }
    }
}

/**
 * 液态玻璃底栏尺寸弹窗：调节高度与左右留白（dp），留白越小底栏越宽。
 */
@Composable
fun HomeGlassBarSizeDialog(
    show: Boolean,
    height: String,
    sideMargin: String,
    onDismiss: () -> Unit,
    onConfirm: (height: Int, sideMargin: Int) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var curHeight by remember(height) { mutableStateOf(height) }
    var curMargin by remember(sideMargin) { mutableStateOf(sideMargin) }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                "玻璃底栏尺寸",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "默认高度 58dp、左右留白 36dp（即当前比例），留白越小底栏越宽",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))
            ImageRatioNumberField(
                label = "高度 (dp)",
                value = curHeight,
                placeholder = "默认 58",
                onValueChange = { curHeight = it }
            )
            Spacer(modifier = Modifier.height(12.dp))
            ImageRatioNumberField(
                label = "左右留白 (dp)",
                value = curMargin,
                placeholder = "默认 36",
                onValueChange = { curMargin = it }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "高度范围 36-88dp，留白范围 0-120dp，留空按默认值保存",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", fontSize = 14.sp, color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                val h = curHeight.trim().toIntOrNull() ?: 58
                                val m = curMargin.trim().toIntOrNull() ?: 36
                                onConfirm(h.coerceIn(36, 88), m.coerceIn(0, 120))
                            }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "保存",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
fun HomeVoiceSpeedDialog(
    show: Boolean,
    current: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    val options = listOf("0.5", "1.0", "1.25", "1.5", "2.0")
    var selected by remember(current) { mutableStateOf(current) }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                "语音消息倍速",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "选择固定播放倍速，开启开关后语音/AMR 消息按此倍速播放",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                options.forEach { opt ->
                    val isSelected = if (selected.startsWith(opt)) true else selected == opt
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) AccentGreen else colors.cardBackground)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { selected = opt }
                            )
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "${opt}×",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isSelected) Color.White else colors.textPrimary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", fontSize = 14.sp, color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onConfirm(selected) }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "保存",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                }
            }
        }
    }
}

/**
 * 浏览器JS接口放行：配置允许使用JS调用QQ mqq和内部接口的域名集合（英文逗号分隔）
 */
@Composable
fun HomeWebJsAllowlistDialog(
    show: Boolean,
    current: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    title: String = "浏览器JS接口放行",
    subtitle: String = "填入允许使用JS调用QQ mqq和内部接口的域名，多个域名用英文逗号 \",\" 分隔",
    placeholder: String = "例如：example.com,test.com"
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var rules by remember(current) { mutableStateOf(current) }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                title,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                subtitle,
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))
            ImageSummaryField(
                value = rules,
                placeholder = placeholder,
                multiLine = true,
                fixedHeight = 240.dp,
                onValueChange = { rules = it }
            )

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", fontSize = 14.sp, color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onConfirm(rules) }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "保存",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageRatioNumberField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit
) {
    val colors = QEdgeTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, fontSize = 13.sp, color = colors.textPrimary)
        Spacer(modifier = Modifier.height(6.dp))
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.textSecondary.copy(alpha = 0.08f))
                .padding(14.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = { input ->
                    // 仅允许数字
                    onValueChange(input.filter { it.isDigit() })
                },
                textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                decorationBox = { innerTextField ->
                    if (value.isEmpty()) {
                        Text(placeholder, fontSize = 14.sp, color = colors.textSecondary)
                    }
                    innerTextField()
                }
            )
        }
    }
}

/**
 * 新建插件弹窗：选择语言(JS / Java)，填写脚本名、描述、作者、版本号。
 * 确认后回调 onConfirm(type, name, desc, author, version)，主脚本建空文件由用户自行编写。
 */
@Composable
fun HomeCreatePluginDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (type: String, name: String, desc: String, author: String, version: String) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var isJs by remember { mutableStateOf(false) }
    // 输入内容用 State 持有、并且在各自的输入框内部才读取：
    // 若在函数体里直接读 value，每敲一个字都会重组整个弹窗（含阴影 + 玻璃底 + 边框），
    // 整块重绘一次就表现为「闪一下」
    val nameState = remember { mutableStateOf("") }
    val descState = remember { mutableStateOf("") }
    val authorState = remember { mutableStateOf("") }
    val versionState = remember { mutableStateOf("1.0") }
    // derivedStateOf：只有「能否创建」这个布尔翻转时才重组，逐字输入不会触发
    val canConfirm by remember { derivedStateOf { nameState.value.trim().isNotEmpty() } }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                "新建脚本",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )

            Spacer(modifier = Modifier.height(16.dp))
            Text("脚本语言", fontSize = 13.sp, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                CreatePluginTypeOption(
                    label = "Java",
                    selected = !isJs,
                    onClick = { isJs = false },
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(10.dp))
                CreatePluginTypeOption(
                    label = "JS",
                    selected = isJs,
                    onClick = { isJs = true },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            CreatePluginField(
                label = "脚本名",
                state = nameState,
                placeholder = "请输入脚本名",
                singleLine = true
            )

            Spacer(modifier = Modifier.height(14.dp))
            CreatePluginField(
                label = "描述",
                state = descState,
                placeholder = "简单介绍一下这个脚本",
                singleLine = false
            )

            Spacer(modifier = Modifier.height(14.dp))
            CreatePluginField(
                label = "作者",
                state = authorState,
                placeholder = "作者名",
                singleLine = true
            )

            Spacer(modifier = Modifier.height(14.dp))
            CreatePluginField(
                label = "版本号",
                state = versionState,
                placeholder = "1.0",
                singleLine = true
            )

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", fontSize = 14.sp, color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (canConfirm) AccentGreen else colors.textSecondary.copy(alpha = 0.3f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                if (!canConfirm) return@clickable
                                onConfirm(
                                    if (isJs) "js" else "java",
                                    nameState.value.trim(),
                                    descState.value.trim(),
                                    authorState.value.trim(),
                                    versionState.value.trim()
                                )
                            }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "创建",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (canConfirm) Color.White else colors.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun CreatePluginTypeOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = QEdgeTheme.colors
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) AccentGreen.copy(alpha = 0.15f)
                else colors.textSecondary.copy(alpha = 0.08f)
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) AccentGreen else colors.textSecondary
        )
    }
}

@Composable
private fun CreatePluginField(
    label: String,
    state: MutableState<String>,
    placeholder: String,
    singleLine: Boolean
) {
    val colors = QEdgeTheme.colors
    Text(label, fontSize = 13.sp, color = colors.textPrimary)
    Spacer(modifier = Modifier.height(6.dp))
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.textSecondary.copy(alpha = 0.08f))
            .padding(14.dp)
    ) {
        // 只在输入框内部读取 state.value，打字时的重组范围仅限这里
        BasicTextField(
            value = state.value,
            onValueChange = { state.value = it },
            textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
            modifier = Modifier.fillMaxWidth(),
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else 4,
            decorationBox = { innerTextField ->
                if (state.value.isEmpty()) {
                    Text(placeholder, fontSize = 14.sp, color = colors.textSecondary)
                }
                innerTextField()
            }
        )
    }
}

/**
 * QLog 日志处理模式选择弹窗：关闭 / 拦截 / 重定向 三选一。
 */
@Composable
fun HomeQLogRedirectDialog(
    show: Boolean,
    current: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var selected by remember(current) { mutableStateOf(current.ifEmpty { QLogRedirect.MODE_OFF }) }

    data class ModeItem(val value: String, val title: String, val desc: String)

    val modes = listOf(
        ModeItem(QLogRedirect.MODE_OFF, "关闭", "QQ日志正常输出，不做任何拦截"),
        ModeItem(QLogRedirect.MODE_REDIRECT, "重定向", "拦截并写入 QEdge/log/QLog/，丢弃原日志"),
        ModeItem(QLogRedirect.MODE_MUTE, "纯拦截", "直接丢弃QQ日志，不写入任何本地文件")
    )

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                "QLog日志处理",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "选择QQ宿主日志的处理模式，点击选项即时生效",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(16.dp))
            modes.forEach { item ->
                val isSelected = selected == item.value
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) AccentGreen.copy(alpha = 0.12f) else colors.cardBackground.copy(alpha = 0.5f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                selected = item.value
                                onConfirm(item.value)
                                onDismiss()
                            }
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(if (isSelected) AccentGreen else colors.textSecondary.copy(alpha = 0.3f)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                androidx.compose.foundation.layout.Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(Color.White)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            item.title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.textPrimary
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        item.desc,
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(start = 30.dp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            Spacer(modifier = Modifier.height(8.dp))
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("取消", fontSize = 14.sp, color = colors.textSecondary)
            }
        }
    }
}

/**
 * 号码输入弹窗：输入群号 / QQ 号后确认执行跳转（打开群主页、打开用户主页共用）。
 */
@Composable
fun HomeUinInputDialog(
    show: Boolean,
    title: String,
    subtitle: String,
    label: String,
    placeholder: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var uin by remember { mutableStateOf("") }
    val canConfirm = uin.isNotEmpty()

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                title,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                subtitle,
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))
            Text(label, fontSize = 13.sp, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.textSecondary.copy(alpha = 0.08f))
                    .padding(14.dp)
            ) {
                BasicTextField(
                    value = uin,
                    onValueChange = { input -> uin = input.filter { it.isDigit() } },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    decorationBox = { innerTextField ->
                        if (uin.isEmpty()) {
                            Text(placeholder, fontSize = 14.sp, color = colors.textSecondary)
                        }
                        innerTextField()
                    }
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text("取消", fontSize = 14.sp, color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (canConfirm) AccentGreen
                            else colors.textSecondary.copy(alpha = 0.15f)
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                if (canConfirm) {
                                    onConfirm(uin)
                                    onDismiss()
                                }
                            }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Text(
                        "确认",
                        fontSize = 14.sp,
                        color = if (canConfirm) Color.White else colors.textSecondary
                    )
                }
            }
        }
    }
}

/**
 * 入口选择弹窗：纵向单选列表，点击选项即时生效并关闭（脚本菜单入口、综合面板入口共用）。
 */
@Composable
fun HomeEntrySelectDialog(
    show: Boolean,
    title: String,
    subtitle: String,
    options: Map<String, String>,
    current: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var selected by remember(current) { mutableStateOf(current) }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                title,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                subtitle,
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(16.dp))
            options.forEach { (key, label) ->
                val isSelected = selected == key
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isSelected) AccentBlue.copy(alpha = 0.15f)
                            else colors.textSecondary.copy(alpha = 0.08f)
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                selected = key
                                onConfirm(key)
                                onDismiss()
                            }
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(
                                    if (isSelected) AccentBlue
                                    else colors.textSecondary.copy(alpha = 0.3f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(Color.White)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            label,
                            fontSize = 15.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) colors.textPrimary else colors.textSecondary
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            Spacer(modifier = Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("取消", fontSize = 14.sp, color = colors.textSecondary)
            }
        }
    }
}

/**
 * 空间签到配图设置弹窗。
 *
 * 支持三种方式：选择图片文件、输入本地图片路径（两者都会先上传到腾讯图床换取直链）、
 * 直接粘贴直链。无论哪种方式，保存到配置里的只有最终直链；留空保存即恢复默认图片。
 */
@Composable
fun HomeCheckinImageDialog(
    show: Boolean,
    currentUrl: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var link by remember(currentUrl) { mutableStateOf(currentUrl) }
    var localPath by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    // 上传放后台线程并回主线程更新状态：uploadImage 内部最多阻塞 10 秒等回调
    fun upload(path: String) {
        val p = path.trim()
        if (p.isEmpty() || busy) return
        if (!File(p).isFile) {
            status = "找不到该文件，请检查路径"
            return
        }
        busy = true
        status = "正在上传图片…"
        Thread {
            val url = runCatching { ExtraTool.uploadImage(p) }.getOrDefault("")
            mainHandler.post {
                busy = false
                if (url.isBlank()) {
                    status = "上传失败，请检查图片或稍后重试"
                } else {
                    link = url
                    status = "已获取直链"
                }
            }
        }.start()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val copied = copyPickedImage(context, uri)
        if (copied == null) {
            status = "读取所选图片失败"
            return@rememberLauncherForActivityResult
        }
        localPath = copied
        upload(copied)
    }

    val statusColor = when {
        status.startsWith("已获取") -> AccentGreen
        status.startsWith("上传失败") || status.startsWith("找不到") || status.startsWith("读取") ->
            Color(AndroidColor.parseColor("#FF5252"))
        else -> colors.textSecondary
    }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                "空间签到图片",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "作为每日空间签到说说的配图，保存时只记录上传后的直链；留空保存则使用默认图片",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AccentGreen.copy(alpha = 0.15f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { if (!busy) picker.launch("image/*") }
                    )
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "选择图片文件",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = AccentGreen
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text("或输入本地图片路径", fontSize = 13.sp, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            ImageSummaryField(
                value = localPath,
                placeholder = "/storage/emulated/0/DCIM/Camera/xxx.jpg",
                onValueChange = { localPath = it }
            )

            Spacer(modifier = Modifier.height(10.dp))
            val canUpload = localPath.trim().isNotEmpty() && !busy
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (canUpload) AccentBlue.copy(alpha = 0.15f)
                        else colors.textSecondary.copy(alpha = 0.08f)
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { if (canUpload) upload(localPath) }
                    )
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (busy) "上传中…" else "上传并获取直链",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (canUpload) AccentBlue else colors.textSecondary
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text("图片直链", fontSize = 13.sp, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            ImageSummaryField(
                value = link,
                placeholder = "https://example.com/image.jpg",
                onValueChange = { link = it }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "也可以直接粘贴图片直链；清空后保存即恢复默认图片",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            if (status.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(status, fontSize = 12.sp, color = statusColor)
            }

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", fontSize = 14.sp, color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (busy) colors.textSecondary.copy(alpha = 0.3f) else AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { if (!busy) onConfirm(link.trim()) }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "保存",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (busy) colors.textSecondary else Color.White
                    )
                }
            }
        }
    }
}

/** 把系统选择器返回的 content:// 复制到模块目录，上传接口只接受本地文件路径 */
private fun copyPickedImage(context: Context, uri: Uri): String? {
    return try {
        val dir = File(HostInfo.getModuleDataPath(), "data").apply { mkdirs() }
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val ext = when {
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("gif") -> "gif"
            else -> "jpg"
        }
        val out = File(dir, "checkin_image_src.$ext")
        context.contentResolver.openInputStream(uri)?.use { input ->
            out.outputStream().use { input.copyTo(it) }
        } ?: return null
        out.absolutePath
    } catch (t: Throwable) {
        null
    }
}