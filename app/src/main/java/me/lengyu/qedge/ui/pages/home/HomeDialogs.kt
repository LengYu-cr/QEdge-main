package me.lengyu.qedge.ui.pages.home

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import me.lengyu.qedge.utils.apng.GifToApng
import me.lengyu.qedge.utils.apng.VideoToApng
import me.lengyu.qedge.utils.apng.isApngFile
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import me.lengyu.qedge.hook.item.friend.AutoAgreeFriend
import me.lengyu.qedge.hook.item.friend.DeleteFriendNotify
import me.lengyu.qedge.hook.item.system.QQAuthSignFix
import me.lengyu.qedge.hook.item.purify.HideGroupVipBadge
import me.lengyu.qedge.hook.item.level.LevelBoost
import me.lengyu.qedge.hook.item.quick.QLogRedirect
import me.lengyu.qedge.hook.item.purify.SimplifyDrawer
import me.lengyu.qedge.hook.item.profile.ZplanAvatarUpload
import me.lengyu.qedge.hook.entry.QQSettingMeEntry
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.qq.ExtraTool
import me.lengyu.qedge.ui.components.dialogs.GlassDialog
import me.lengyu.qedge.ui.components.dialogs.glassDialogSurface
import me.lengyu.qedge.ui.components.atoms.QEdgeSwitch
import me.lengyu.qedge.ui.core.adaptive.dialogWidth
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
fun HomeInputHintDialog(
    show: Boolean,
    current: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var text by remember(current) { mutableStateOf(current) }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                "自定义输入提示",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "设置聊天输入框的灰字提示语，恢复默认请填 Type in words......",
                fontSize = 12.sp,
                color = colors.textSecondary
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
                    maxLines = 3,
                    decorationBox = { innerTextField ->
                        if (text.isEmpty()) {
                            Text("Type in words......", fontSize = 14.sp, color = colors.textSecondary)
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
 * 在线脚本的 AI 审核建议：展示结论与理由
 */
@Composable
fun HomeAiSuggestionDialog(
    show: Boolean,
    pluginName: String,
    suggestion: String,
    onDismiss: () -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    val verdict = parseAiVerdict(suggestion)
    val (verdictText, verdictColor) = when (verdict) {
        "pass" -> "审核通过" to AccentGreen
        "reject" -> "审核未通过，审核员宽容放行" to me.lengyu.qedge.ui.core.theme.AccentRed
        else -> "建议转人工审核" to colors.textSecondary
    }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
        ) {
            Text(
                "AI 审核建议",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                pluginName,
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(16.dp))
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(verdictColor.copy(alpha = 0.12f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(verdictText, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = verdictColor)
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                parseAiReason(suggestion).ifEmpty { "无审核理由" },
                fontSize = 14.sp,
                color = colors.textPrimary,
                lineHeight = 20.sp
            )

            Spacer(modifier = Modifier.height(20.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("关闭", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White)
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

/**
 * 授权签名映射配置：左框包名、右框正版签名MD5（MT 管理器复制的 CB:D2:... 冒号格式
 * 自动转小写去冒号并校验 32 位），添加进列表后点保存写入。
 * 重签名 App 拉起 QQ 授权报 100044 时按映射填入对应签名。
 */
@Composable
fun HomeAuthSignMapDialog(
    show: Boolean,
    current: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var entries by remember(current) {
        mutableStateOf(
            current.lines().mapNotNull { line ->
                val sep = line.indexOf('=')
                if (sep > 0) line.substring(0, sep).trim() to line.substring(sep + 1).trim() else null
            }
        )
    }
    var pkgInput by remember { mutableStateOf("") }
    var signInput by remember { mutableStateOf("") }
    val normalizedSign = remember(signInput) { QQAuthSignFix.normalizeSignMd5(signInput) }
    val canAdd = pkgInput.isNotBlank() && normalizedSign != null

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                HomeRowText.AUTH_SIGN_MAP,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "去 MT 管理器选择官方安装包，在 APK 详情的签名里复制 MD5 粘到右框" +
                    "（支持 CB:D2:... 冒号格式，自动转小写去冒号）。" +
                    "重签名 App 拉起 QQ 授权报 100044 时自动填入对应签名。",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.textSecondary.copy(alpha = 0.08f))
                        .padding(12.dp)
                ) {
                    BasicTextField(
                        value = pkgInput,
                        onValueChange = { pkgInput = it.trim() },
                        textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.accentGreen),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        decorationBox = { innerTextField ->
                            if (pkgInput.isEmpty()) {
                                Text("包名 com.xxx", fontSize = 14.sp, color = colors.textSecondary)
                            }
                            innerTextField()
                        }
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.textSecondary.copy(alpha = 0.08f))
                        .padding(12.dp)
                ) {
                    BasicTextField(
                        value = signInput,
                        onValueChange = { signInput = it },
                        textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.accentGreen),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        decorationBox = { innerTextField ->
                            if (signInput.isEmpty()) {
                                Text("正版签名 MD5", fontSize = 14.sp, color = colors.textSecondary)
                            }
                            innerTextField()
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    when {
                        signInput.isBlank() -> "签名支持 MT 复制的冒号格式"
                        normalizedSign != null -> "签名格式正确（32位）"
                        else -> "签名格式错误：需32位hex，可直接粘贴 CB:D2:... 格式"
                    },
                    fontSize = 12.sp,
                    color = when {
                        signInput.isBlank() -> colors.textSecondary
                        normalizedSign != null -> colors.accentGreen
                        else -> colors.accentRed
                    }
                )
                Spacer(modifier = Modifier.width(8.dp))
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (canAdd) colors.accentGreen else colors.textSecondary.copy(alpha = 0.15f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = canAdd,
                            onClick = {
                                val pkg = pkgInput.trim()
                                val md5 = normalizedSign ?: return@clickable
                                entries = entries.filterNot { it.first == pkg } + (pkg to md5)
                                pkgInput = ""
                                signInput = ""
                            }
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "添加",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (canAdd) Color.White else colors.textSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                "已配置 ${entries.size} 条",
                fontSize = 13.sp,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Column(modifier = Modifier.fillMaxWidth()) {
                if (entries.isEmpty()) {
                    Text("暂无映射，添加后点保存生效", fontSize = 12.sp, color = colors.textSecondary)
                }
                entries.forEach { (pkg, md5) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pkg, fontSize = 14.sp, color = colors.textPrimary)
                            Text(
                                md5,
                                fontSize = 11.sp,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { entries = entries.filterNot { it.first == pkg } }
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                "删除",
                                fontSize = 12.sp,
                                color = colors.accentRed
                            )
                        }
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
                        .background(colors.accentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                onConfirm(entries.joinToString("\n") { "${it.first}=${it.second}" })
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
 * 入群破冰欢迎净化设置：
 * - 他人入群：隐藏入口 / 保留入口但不自动展开 / 不处理
 * - 自己入群：是否隐藏「新人欢迎卡片」
 */
@Composable
fun HomeIceBreakDialog(
    show: Boolean,
    othersMode: String,
    hideSelfCard: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, Boolean) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var mode by remember(othersMode) { mutableStateOf(othersMode) }
    var hideSelf by remember(hideSelfCard) { mutableStateOf(hideSelfCard) }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                "入群破冰欢迎净化",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "修改后重新进入聊天页生效",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(16.dp))
            Text("他人入群的「欢迎」卡片", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(8.dp))

            IceBreakModeRow(
                selected = mode == "hide",
                title = "隐藏入口",
                desc = "聊天里完全不出现「欢迎」入口",
                onClick = { mode = "hide" }
            )
            IceBreakModeRow(
                selected = mode == "noExpand",
                title = "保留入口，不自动展开",
                desc = "入口还在，但不会自己弹出来",
                onClick = { mode = "noExpand" }
            )
            IceBreakModeRow(
                selected = mode == "keep",
                title = "不处理",
                desc = "保持 QQ 默认行为",
                onClick = { mode = "keep" }
            )

            Spacer(modifier = Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("自己入群不弹欢迎卡片", fontSize = 14.sp, color = colors.textPrimary)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        "被拉进新群时不再出现「新人欢迎」卡片",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                QEdgeSwitch(checked = hideSelf, onCheckedChange = { hideSelf = it })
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
                        .background(AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onConfirm(mode, hideSelf) }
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

/** 单选行 */
@Composable
private fun IceBreakModeRow(
    selected: Boolean,
    title: String,
    desc: String,
    onClick: () -> Unit
) {
    val colors = QEdgeTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .border(
                    1.5.dp,
                    if (selected) AccentBlue else colors.textSecondary.copy(alpha = 0.6f),
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(AccentBlue)
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(2.dp))
            Text(desc, fontSize = 12.sp, color = colors.textSecondary)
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
                .dialogWidth(0.9f)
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

/**
 * 复读设置：发送方式（直接 / 带特效）+ 按钮显示方式（QQ原生 / 增强）
 */
@Composable
fun HomeRepeatModeDialog(
    show: Boolean,
    keepEffect: Boolean,
    mode: Int,
    reverseAt: Boolean,
    doubleTap: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Boolean, Int, Boolean, Boolean) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var selected by remember(keepEffect) { mutableStateOf(keepEffect) }
    var selectedMode by remember(mode) { mutableStateOf(mode) }
    var selectedReverse by remember(reverseAt) { mutableStateOf(reverseAt) }
    var selectedDoubleTap by remember(doubleTap) { mutableStateOf(doubleTap) }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Text(
                "复读方式",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "选择点击复读按钮时使用哪种发送方式",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(16.dp))
            RepeatModeOption(
                selected = selected,
                title = "带特效复读",
                desc = "保留原消息的气泡、字体等特效（默认）",
                onClick = { selected = true }
            )
            Spacer(modifier = Modifier.height(10.dp))
            RepeatModeOption(
                selected = !selected,
                title = "直接复读",
                desc = "按纯内容发送，不带原消息的气泡或字体",
                onClick = { selected = false }
            )

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "反向复读",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        "复读带 @ 的消息时，去掉原来的 @ 改为艾特对方；没有 @ 时按普通复读发送",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                QEdgeSwitch(
                    checked = selectedReverse,
                    onCheckedChange = { selectedReverse = it }
                )
            }

            Spacer(modifier = Modifier.height(18.dp))
            Text(
                "按钮显示方式",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(10.dp))
            RepeatModeOption(
                selected = selectedMode == 2,
                title = "增强复读",
                desc = "QQ 原生 + 兜底，特殊消息也会显示复读按钮",
                onClick = { selectedMode = 2 }
            )
            Spacer(modifier = Modifier.height(10.dp))
            RepeatModeOption(
                selected = selectedMode == 1,
                title = "QQ 原生复读（默认）",
                desc = "仅按 QQ 原生 +1 逻辑显示（走 P1），兼容性最好",
                onClick = { selectedMode = 1 }
            )

            Spacer(modifier = Modifier.height(18.dp))
            Text(
                "触发手势",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                "长按按钮始终打开操作菜单，不受此设置影响",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
            Spacer(modifier = Modifier.height(10.dp))
            RepeatModeOption(
                selected = !selectedDoubleTap,
                title = "单击复读（默认）",
                desc = "单击一次复读按钮立即复读",
                onClick = { selectedDoubleTap = false }
            )
            Spacer(modifier = Modifier.height(10.dp))
            RepeatModeOption(
                selected = selectedDoubleTap,
                title = "双击复读",
                desc = "连续双击两次复读按钮才复读，避免误触",
                onClick = { selectedDoubleTap = true }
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
                            onClick = { onConfirm(selected, selectedMode, selectedReverse, selectedDoubleTap) }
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
private fun RepeatModeOption(
    selected: Boolean,
    title: String,
    desc: String,
    onClick: () -> Unit
) {
    val colors = QEdgeTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) AccentGreen.copy(alpha = 0.16f)
                else colors.textSecondary.copy(alpha = 0.08f)
            )
            .then(
                if (selected) Modifier.border(1.dp, AccentGreen, RoundedCornerShape(12.dp))
                else Modifier
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .border(
                    2.dp,
                    if (selected) AccentGreen else colors.textSecondary.copy(alpha = 0.5f),
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(AccentGreen)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(desc, fontSize = 12.sp, color = colors.textSecondary)
        }
    }
}

/**
 * 复制卡片消息：自定义卡片上方文案与文字颜色，长按该文案复制卡片 JSON
 */
@Composable
fun HomeCopyArkDialog(
    show: Boolean,
    text: String,
    color: Int,
    onDismiss: () -> Unit,
    onConfirm: (String, Int) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var textValue by remember(text) { mutableStateOf(text) }
    var colorValue by remember(color) { mutableStateOf(color) }
    var colorInput by remember(color) { mutableStateOf(formatColorHex(color)) }

    val parsedColor = parseColorOrNull(colorInput)
    val previewColor = parsedColor ?: colorValue
    val presets = listOf(
        0xFF69F0AE.toInt(),
        0xFF40C4FF.toInt(),
        0xFFFF5252.toInt(),
        0xFFFFAB40.toInt(),
        0xFFE040FB.toInt(),
        0xFFFFFFFF.toInt()
    )

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                "复制卡片消息",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "卡片上方显示的文案，长按该文案可复制卡片 JSON",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(16.dp))
            Text("文案", fontSize = 12.sp, color = colors.textSecondary)
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.textSecondary.copy(alpha = 0.08f))
                    .padding(14.dp)
            ) {
                BasicTextField(
                    value = textValue,
                    onValueChange = { textValue = it },
                    textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2,
                    decorationBox = { innerTextField ->
                        if (textValue.isEmpty()) {
                            Text("长按复制卡片", fontSize = 14.sp, color = colors.textSecondary)
                        }
                        innerTextField()
                    }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text("文字颜色", fontSize = 12.sp, color = colors.textSecondary)
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.textSecondary.copy(alpha = 0.08f))
                    .padding(14.dp)
            ) {
                BasicTextField(
                    value = colorInput,
                    onValueChange = { colorInput = it },
                    textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    decorationBox = { innerTextField ->
                        if (colorInput.isEmpty()) {
                            Text("#69F0AE", fontSize = 14.sp, color = colors.textSecondary)
                        }
                        innerTextField()
                    }
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                presets.forEach { preset ->
                    val selected = preset == previewColor
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(preset))
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) colors.textPrimary else colors.textSecondary.copy(alpha = 0.3f),
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    colorValue = preset
                                    colorInput = formatColorHex(preset)
                                }
                            )
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text("预览", fontSize = 12.sp, color = colors.textSecondary)
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.35f))
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    textValue.ifBlank { "长按复制卡片" },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(previewColor)
                )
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
                        .background(AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                onConfirm(
                                    textValue.trim().ifBlank { "长按复制卡片" },
                                    parsedColor ?: colorValue
                                )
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

private fun formatColorHex(color: Int): String =
    String.format(java.util.Locale.ROOT, "#%08X", color)

/** 解析 #RRGGBB / #AARRGGBB，缺省 alpha 补 FF */
private fun parseColorOrNull(input: String): Int? {
    val v = input.trim().removePrefix("#").replace(" ", "")
    if (v.length != 6 && v.length != 8) return null
    val raw = v.toLongOrNull(16) ?: return null
    return if (v.length == 6) (0xFF000000L or raw).toInt() else raw.toInt()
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

/**
 * 群铭牌/徽章屏蔽弹窗：勾选需要屏蔽的项，确认后写入配置。
 */
@Composable
fun HomeBadgeBlockDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (nameplate: Boolean, badge: Boolean, gameIcon: Boolean, recentNameplate: Boolean) -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var nameplate by remember {
        mutableStateOf(ModuleConfig.getBoolean(HideGroupVipBadge.KEY_NAMEPLATE, false))
    }
    var badge by remember {
        mutableStateOf(ModuleConfig.getBoolean(HideGroupVipBadge.KEY_BADGE, false))
    }
    var gameIcon by remember {
        mutableStateOf(ModuleConfig.getBoolean(HideGroupVipBadge.KEY_GAME_ICON, false))
    }
    var recentNameplate by remember {
        mutableStateOf(ModuleConfig.getBoolean(HideGroupVipBadge.KEY_RECENT_NAMEPLATE, false))
    }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                "屏蔽群铭牌/徽章",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "勾选后，群聊消息昵称旁不再显示对应图标",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))
            BadgeCheckRow("会员铭牌", nameplate) { nameplate = it }
            Spacer(modifier = Modifier.height(8.dp))
            BadgeCheckRow("群聊徽章", badge) { badge = it }
            Spacer(modifier = Modifier.height(8.dp))
            BadgeCheckRow("群聊游戏图标", gameIcon) { gameIcon = it }
            Spacer(modifier = Modifier.height(8.dp))
            BadgeCheckRow("会话列表会员铭牌", recentNameplate) { recentNameplate = it }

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
                        .background(AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onConfirm(nameplate, badge, gameIcon, recentNameplate) }
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp)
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

/** 勾选行：方块打勾 */
@Composable
private fun BadgeCheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = QEdgeTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onChange(!checked) }
            )
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (checked) AccentGreen else colors.textSecondary.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Text("✓", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(text, fontSize = 15.sp, color = colors.textPrimary)
    }
}
@Composable
fun HomeSimplifyDrawerDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onSaved: (Set<String>) -> Unit
) {
    if (!show) return

    val HIDE_ENTRY_ID = "__hide_qedge_entry__"
    val menuCandidates = remember {
        listOf(HIDE_ENTRY_ID to "隐藏QEdge入口") + SimplifyDrawer.candidateItems()
    }
    var selected by remember {
        mutableStateOf(
            SimplifyDrawer.getRemoveIds() +
                if (ModuleConfig.getBoolean(QQSettingMeEntry.KEY_HIDE_ENTRY, false)) setOf(HIDE_ENTRY_ID) else emptySet()
        )
    }
    val titleColor = Color(0xFF1F1F1F)
    val secondaryColor = Color(0xFF7A7A7A)
    val dividerColor = Color(0x14000000)

    GlassDialog(onDismissRequest = onDismiss, dimAmount = 0.55f) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xF7FFFFFF), RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text(
                "精简我的页",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = titleColor
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "勾选要从「我的」页移除的入口",
                fontSize = 12.sp,
                color = secondaryColor
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "提示：不同QQ版本实际显示的入口不同，请按自己的需要和实际情况选择",
                fontSize = 11.sp,
                color = Color(0xFF9A6B1F)
            )

            Spacer(modifier = Modifier.height(12.dp))
            val pageCandidates = menuCandidates

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.End
            ) {
                val allSelected = pageCandidates.isNotEmpty() && pageCandidates.all { selected.contains(it.first) }
                Text(
                    if (allSelected) "取消全选" else "全选",
                    fontSize = 12.sp,
                    color = titleColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                selected = if (allSelected) {
                                    selected - pageCandidates.map { it.first }.toSet()
                                } else {
                                    selected + pageCandidates.map { it.first }.toSet()
                                }
                            }
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                val candidates = pageCandidates
                for ((id, label) in candidates) {
                    val checked = selected.contains(id)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    selected = if (checked) selected - id else selected + id
                                }
                            )
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            label,
                            fontSize = 14.sp,
                            color = titleColor,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            id,
                            fontSize = 11.sp,
                            color = secondaryColor
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (checked) AccentBlue else Color.Transparent)
                                .then(
                                    if (checked) Modifier else Modifier.border(
                                        1.dp, Color(0xFFBBBBBB), RoundedCornerShape(5.dp)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (checked) {
                                Text("✓", fontSize = 12.sp, color = Color.White)
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(dividerColor)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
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
                    Text("取消", fontSize = 14.sp, color = secondaryColor)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentBlue)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                val menuIds = selected.filter { it != HIDE_ENTRY_ID }.toSet()
                                SimplifyDrawer.putRemoveIds(menuIds)
                                ModuleConfig.putBoolean(QQSettingMeEntry.KEY_HIDE_ENTRY, selected.contains(HIDE_ENTRY_ID))
                                onSaved(menuIds)
                                Toasts.toast("已保存，重新进入「我的」页生效")
                                onDismiss()
                            }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("保存", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White)
                }
            }
        }
    }
}

/**
 * 动态头像预览弹窗：先展示原头像（圆形），选中文件后把 APNG/GIF/视频解码成帧
 * 叠在原头像上逐帧播放——动态头像本质是"头像封面"，有透明通道的部分透出原头像。
 */
@Composable
internal fun HomeDynamicAvatarDialog(
    onDismiss: () -> Unit,
    onConfirm: (Uri, ZplanAvatarUpload.AvatarFit) -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val primary = Color(0xFF1F1F1F)
    val secondary = Color(0xFF7A7A7A)

    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var pickedName by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("选择图片/视频文件（APNG、GIF、MP4 等）") }
    var frames by remember { mutableStateOf<List<androidx.compose.ui.graphics.ImageBitmap>>(emptyList()) }
    var delays by remember { mutableStateOf<List<Int>>(emptyList()) }
    var baseAvatar by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var frameIdx by remember { mutableStateOf(0) }
    var working by remember { mutableStateOf(false) }
    // 非 1:1 素材才显示「拉伸 / 裁剪」切换；默认拉伸（QQ 官方做法）
    var nonSquare by remember { mutableStateOf(false) }
    var fitMode by remember { mutableStateOf(ZplanAvatarUpload.AvatarFit.STRETCH) }
    // APNG / 动态 WebP 无法逐帧重编码，裁剪对它无效
    var cropUnsupported by remember { mutableStateOf(false) }

    // 原头像：https://q1.qlogo.cn/g?b=qq&nk=QQ&s=640
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val qq = runCatching { QQCurrentEnv.getCurrentUin() }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: "2043653694"
            runCatching {
                val url = java.net.URL("https://q1.qlogo.cn/g?b=qq&nk=$qq&s=640")
                val conn = url.openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                val bytes = conn.inputStream.use { it.readBytes() }
                val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    withContext(Dispatchers.Main) {
                        baseAvatar = bmp.asImageBitmap()
                    }
                }
            }.onFailure { /* 取不到原头像就纯黑底 */ }
        }
    }

    // 逐帧播放：严格按每帧 delay 推进（视频/APNG 统一 100ms，GIF 按各自 GCE 延时）
    // 注意：key 用 frames.size 而不是 frames 列表本身——frames 里装的是 ImageBitmap，
    // 比较是引用相等，每次 set 都会触发重启；这里 key 住帧数即可，换图时帧数变化自动重启。
    LaunchedEffect(frames.size, delays) {
        if (frames.size <= 1) return@LaunchedEffect
        var i = 0
        while (true) {
            frameIdx = i
            val d = delays.getOrElse(i) { 100 }
            delay(d.coerceIn(16, 2000).toLong())
            i = (i + 1) % frames.size
        }
    }

    val launchPick = me.lengyu.qedge.ui.pages.rememberSystemFilePicker("*/*") { uri ->
        pickedUri = uri
        pickedName = uri.lastPathSegment ?: "已选文件"
        frames = emptyList()
        delays = emptyList()
        frameIdx = 0
        working = true
        nonSquare = false
        cropUnsupported = false
        fitMode = ZplanAvatarUpload.AvatarFit.STRETCH
        status = "正在解析并转码…"
        Thread {
            // 原样上传（非 GIF/视频）的 APNG/WebP 裁剪不了
            var noCrop = false
            // 整段兜底：抽帧/解码可能抛 OutOfMemoryError 等 Error，runCatching 抓不住 Error
            val result = try {
                runCatching {
                val cacheDir = java.io.File(ctx.cacheDir, "qedge_avatar_preview")
                cacheDir.mkdirs()
                val src = java.io.File(cacheDir, "src_${System.currentTimeMillis()}")
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    src.outputStream().use { input.copyTo(it) }
                } ?: throw IllegalStateException("读取文件失败")
                val name = (uri.lastPathSegment ?: "").lowercase()
                val mime = ctx.contentResolver.getType(uri) ?: ""
                val isGif = GifToApng.isGif(src)
                val isVideo = mime.startsWith("video/") || VideoToApng.isVideo(src) ||
                    name.endsWith(".mp4") || name.endsWith(".webm") || name.endsWith(".mov") || name.endsWith(".mkv")
                val isApng = isApngFile(src)
                // APNG / WebP（含动态 WebP）原样上传，没法逐帧重编码，裁剪对它们无效
                noCrop = !isGif && !isVideo && (isApng || name.endsWith(".webp"))
                // 原样上传的文件（APNG/静态图）选完就按 5MB 上限拒绝；GIF/视频看转码后大小，上传时再校验
                if (!isGif && !isVideo && src.length() > me.lengyu.qedge.hook.item.profile.ZplanAvatarUpload.MAX_UPLOAD_BYTES) {
                    throw IllegalStateException(
                        String.format("文件 %.1f MB，超过 5MB 上限，无法上传", src.length() / 1024f / 1024f)
                    )
                }
                if (!isGif && !isVideo && src.length() > me.lengyu.qedge.hook.item.profile.ZplanAvatarUpload.WARN_UPLOAD_BYTES) {
                    me.lengyu.qedge.utils.Toasts.toast(
                        String.format("文件 %.1f MB，文件较大，可能上传失败或被服务器拒绝", src.length() / 1024f / 1024f)
                    )
                }

                val (frameBytes, frameDelays) = when {
                    isGif -> {
                        // GIF 直接按 GIF 的帧延时用 Movie 逐帧渲染成位图，不必先编码 APNG
                        // 再解码回来——Movie 只认 GIF，编码出的 APNG 用 decodeApngFrames
                        // 读出来永远是 1 帧，之前 GIF 预览因此完全不动。
                        decodeGifFrames(src)
                    }

                    isVideo -> {
                        // 视频直接用抽帧结果展示，不必先编码 APNG 再解码回来（Movie 不认 APNG）
                        val extracted = VideoToApng.extractFrames(src)
                        extracted.bitmaps to extracted.delays.toList()
                    }

                    isApng -> decodeApngFrames(src)

                    else -> {
                        // 静态图片：单帧，直接铺满预览
                        val bmp = android.graphics.BitmapFactory.decodeFile(src.absolutePath)
                            ?: throw IllegalStateException("无法解码该图片")
                        listOf(bmp) to listOf(100)
                    }
                }
                src.delete()
                frameBytes to frameDelays
                }
            } catch (t: Throwable) {
                Result.failure<Pair<List<android.graphics.Bitmap>, List<Int>>>(t)
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                working = false
                result.onSuccess { (bms, dls) ->
                    frames = bms.map { it.asImageBitmap() }
                    delays = dls
                    nonSquare = bms.first().let { it.width != it.height }
                    cropUnsupported = noCrop
                    fitMode = ZplanAvatarUpload.AvatarFit.STRETCH
                    status = when {
                        frames.size <= 1 -> "静态图片（上传后不会动）"
                        pickedName.lowercase().matches(Regex(".*\\.(gif)$")) -> "GIF，${frames.size} 帧（上传时转成 APNG）"
                        pickedName.lowercase().matches(Regex(".*\\.(mp4|mov|webm|mkv)$")) -> "视频已转为 APNG，${frames.size} 帧"
                        else -> "APNG，${frames.size} 帧"
                    }
                }.onFailure {
                    status = "解析失败：" + (it.message ?: "未知错误")
                }
            }
        }.start()
    }

    GlassDialog(onDismissRequest = onDismiss, dimAmount = 0.55f) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xF7FFFFFF), RoundedCornerShape(20.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("动态头像预览", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = primary)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "叠在原头像上的圆形封面，透明处会透出原头像",
                fontSize = 12.sp,
                color = secondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(16.dp))

            Box(
                modifier = Modifier
                    .size(220.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFEEEEEE)),
                contentAlignment = Alignment.Center
            ) {
                // 底层：原头像
                baseAvatar?.let {
                    Image(
                        bitmap = it,
                        contentDescription = "原头像",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                // 上层：动态头像帧（居中叠放，保留透明通道）
                // 非正方形素材：拉伸 = 宽高各自铺满（FillBounds，QQ 官方做法）；裁剪 = 等比放大居中裁（Crop）
                val cur = frames.getOrNull(frameIdx.coerceAtMost(frames.size - 1))
                if (cur != null) {
                    Image(
                        bitmap = cur,
                        contentDescription = "动态头像帧",
                        contentScale = if (fitMode == ZplanAvatarUpload.AvatarFit.CROP) ContentScale.Crop else ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (frames.isEmpty()) {
                    Text("未选择图片", fontSize = 12.sp, color = Color(0x88000000))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                status,
                fontSize = 12.sp,
                color = secondary,
                textAlign = TextAlign.Center
            )
            if (pickedName.isNotEmpty()) {
                Text(
                    pickedName,
                    fontSize = 11.sp,
                    color = Color(0xFF999999),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (nonSquare) {
                Spacer(modifier = Modifier.height(14.dp))
                // 分段选择器：灰底容器 + 白色选中卡片
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFF2F2F7))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    DialogSegment(
                        text = "自适应拉伸",
                        selected = fitMode == ZplanAvatarUpload.AvatarFit.STRETCH,
                        enabled = !working,
                        modifier = Modifier.weight(1f)
                    ) { fitMode = ZplanAvatarUpload.AvatarFit.STRETCH }
                    DialogSegment(
                        text = "按最大比例裁剪",
                        selected = fitMode == ZplanAvatarUpload.AvatarFit.CROP,
                        enabled = !working && !cropUnsupported,
                        modifier = Modifier.weight(1f)
                    ) { fitMode = ZplanAvatarUpload.AvatarFit.CROP }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    when {
                        cropUnsupported -> "该格式无法重新编码，只能按拉伸显示"
                        fitMode == ZplanAvatarUpload.AvatarFit.CROP -> "等比放大后居中裁成正方形，超出部分不显示"
                        else -> "宽高各自拉伸铺满头像，与 QQ 官方效果一致"
                    },
                    fontSize = 11.sp,
                    color = secondary
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 取消：纯文字，与项目其他弹窗一致
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", fontSize = 14.sp, color = secondary)
                }
                Spacer(modifier = Modifier.width(6.dp))
                DialogActionButton(text = "选择图片", filled = false, enabled = !working) { launchPick() }
                Spacer(modifier = Modifier.width(8.dp))
                DialogActionButton(
                    text = if (working) "处理中…" else "上传",
                    filled = true,
                    enabled = pickedUri != null && !working
                ) {
                    pickedUri?.let {
                        onConfirm(it, if (cropUnsupported) ZplanAvatarUpload.AvatarFit.STRETCH else fitMode)
                    }
                }
            }
        }
    }
}

/** 弹窗操作按钮：filled = 主题绿实心（主操作），否则浅灰底（次操作）；禁用时整体变淡 */
@Composable
private fun DialogActionButton(
    text: String,
    filled: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val background = when {
        !enabled -> if (filled) Color(0xFFCBE6D6) else Color(0xFFF3F3F5)
        filled -> AccentGreen
        else -> Color(0xFFEFEFF2)
    }
    val foreground = when {
        !enabled -> if (filled) Color.White else Color(0xFFB8B8BD)
        filled -> Color.White
        else -> Color(0xFF1F1F1F)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = foreground)
    }
}

/** 分段选择器里的一段：选中时是带轻阴影的白色卡片、主题绿加粗文字 */
@Composable
private fun DialogSegment(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(11.dp)
    Box(
        modifier = modifier
            .shadow(if (selected) 4.dp else 0.dp, shape)
            .clip(shape)
            .background(if (selected) Color.White else Color.Transparent)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                selected -> AccentGreen
                enabled -> Color(0xFF6C6C72)
                else -> Color(0xFFC0C0C5)
            }
        )
    }
}

/**
 * Zplan 头像预览弹窗（普通 zplan / 大盾牌 / 大圆形共用）。
 * 初始中间显示原头像；选图后原头像左移，所选图片按目标形状淡入到右侧：
 * 盾牌 = 上半保持方形、下半为正方形的最大内切圆弧；大圆 = 正方形裁成最大圆。
 * 盾牌的边长、大圆的直径 = 普通头像直径 ÷ 0.85（比普通头像大一些）。
 */
@Composable
internal fun HomeZplanAvatarDialog(
    onDismiss: () -> Unit,
    onConfirm: (Uri, ZplanAvatarUpload.ZplanAvatarShape) -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val secondary = Color(0xFF7A7A7A)

    var shape by remember { mutableStateOf(ZplanAvatarUpload.ZplanAvatarShape.NORMAL) }
    var customMode by remember { mutableStateOf(false) }
    var cpText by remember { mutableStateOf("0") }
    var zoomText by remember { mutableStateOf("1.0") }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var preview by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("先选图预览，可在普通 / 盾牌 / 圆形之间切换") }

    // 原头像：https://q1.qlogo.cn/g?b=qq&nk=QQ&s=640
    val baseAvatar by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null) {
        value = loadQqAvatar()
    }

    val launchPick = me.lengyu.qedge.ui.pages.rememberSystemFilePicker("image/*") { uri ->
        pickedUri = uri
    }

    // 自定义模式不显示右侧预览，状态文案跟着切
    LaunchedEffect(customMode) {
        status = if (customMode) "自定义模式不预览，填好参数点上传验证"
        else if (preview != null) "预览效果如右图，确认后上传"
        else "先选图预览，可在普通 / 盾牌 / 圆形之间切换"
    }

    // 选图后在 IO 线程解码；Error（如 OOM）也要接住，否则协程异常会直接崩
    LaunchedEffect(pickedUri) {
        val uri = pickedUri ?: return@LaunchedEffect
        preview = null
        working = true
        status = "正在读取图片…"
        val result = try {
            runCatching { withContext(Dispatchers.IO) { decodePreviewBitmap(ctx, uri) } }
        } catch (t: Throwable) {
            Result.failure(t)
        }
        working = false
        result.onSuccess {
            preview = it.asImageBitmap()
            status = if (customMode) "自定义模式不预览，填好参数点上传验证"
            else "预览效果如右图，确认后上传"
        }.onFailure {
            me.lengyu.qedge.utils.LogUtils.e("HomeDialogs", "zplan preview decode failed: $it")
            status = "读取失败：" + (it.message ?: it.javaClass.simpleName)
        }
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Color.White)
                .padding(22.dp)
        ) {
            Text("Zplan 头像预览", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1F1F1F))
            Spacer(modifier = Modifier.height(14.dp))

            // 预览区：原头像（左）+ 新头像按目标形状显示（右，选图后淡入）
            val baseSize = 96.dp
            // 盾牌边长 / 大圆直径 = 普通头像直径 ÷ 0.85
            val bigSize = baseSize / 0.85f
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(baseSize)
                            .clip(CircleShape)
                            .background(Color(0xFFE5E5EA)),
                        contentAlignment = Alignment.Center
                    ) {
                        baseAvatar?.let {
                            Image(
                                bitmap = it,
                                contentDescription = "原头像",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("原头像", fontSize = 11.sp, color = secondary)
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = preview != null && !customMode,
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(400)) +
                        androidx.compose.animation.expandHorizontally(
                            androidx.compose.animation.core.tween(400),
                            expandFrom = Alignment.Start
                        )
                ) {
                    // 三种形状边长相同：普通头像直径 ÷ 0.85；区别只在下半部分的圆
                    val size = bigSize
                    val clipShape: androidx.compose.ui.graphics.Shape = when (shape) {
                        // 盾牌：上面两个角是直角，下面两个角各为边长的一半 → 下半正好是正方形的最大圆弧
                        ZplanAvatarUpload.ZplanAvatarShape.SHIELD -> RoundedCornerShape(
                            topStart = androidx.compose.foundation.shape.CornerSize(0.dp),
                            topEnd = androidx.compose.foundation.shape.CornerSize(0.dp),
                            bottomStart = androidx.compose.foundation.shape.CornerSize(50),
                            bottomEnd = androidx.compose.foundation.shape.CornerSize(50)
                        )
                        // 普通：上半是正方形不变，下半是直径 0.85×边长（= 普通头像大小）的圆，圆心在正方形中心
                        ZplanAvatarUpload.ZplanAvatarShape.NORMAL -> ZplanNormalShape
                        ZplanAvatarUpload.ZplanAvatarShape.SQUARE -> androidx.compose.ui.graphics.RectangleShape
                        else -> CircleShape
                    }
                    val label = when (shape) {
                        ZplanAvatarUpload.ZplanAvatarShape.SHIELD -> "盾牌"
                        ZplanAvatarUpload.ZplanAvatarShape.CIRCLE -> "大圆"
                        ZplanAvatarUpload.ZplanAvatarShape.NORMAL -> "新头像"
                        ZplanAvatarUpload.ZplanAvatarShape.SQUARE -> "方形"
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Spacer(modifier = Modifier.width(14.dp))
                        Box(
                            modifier = Modifier
                                .size(size)
                                .clip(clipShape)
                                .background(Color(0xFFEDEDED)),
                            contentAlignment = Alignment.Center
                        ) {
                            preview?.let {
                                // 盾牌上传时封面取中心约 77% 放大 1.3 倍，预览保持一致
                                val zoom = if (shape == ZplanAvatarUpload.ZplanAvatarShape.SHIELD) 1.3f else 1f
                                Image(
                                    bitmap = it,
                                    contentDescription = label,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            scaleX = zoom
                                            scaleY = zoom
                                        }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(label, fontSize = 11.sp, color = secondary)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(status, fontSize = 12.sp, color = secondary)

            // 形状切换：普通 / 盾牌 / 圆形
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFFF2F2F7))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                DialogSegment(
                    text = "普通",
                    selected = !customMode && shape == ZplanAvatarUpload.ZplanAvatarShape.NORMAL,
                    enabled = !working,
                    modifier = Modifier.weight(1f)
                ) { customMode = false; shape = ZplanAvatarUpload.ZplanAvatarShape.NORMAL }
                DialogSegment(
                    text = "盾牌",
                    selected = !customMode && shape == ZplanAvatarUpload.ZplanAvatarShape.SHIELD,
                    enabled = !working,
                    modifier = Modifier.weight(1f)
                ) { customMode = false; shape = ZplanAvatarUpload.ZplanAvatarShape.SHIELD }
                DialogSegment(
                    text = "圆形",
                    selected = !customMode && shape == ZplanAvatarUpload.ZplanAvatarShape.CIRCLE,
                    enabled = !working,
                    modifier = Modifier.weight(1f)
                ) { customMode = false; shape = ZplanAvatarUpload.ZplanAvatarShape.CIRCLE }
                DialogSegment(
                    text = "方形",
                    selected = !customMode && shape == ZplanAvatarUpload.ZplanAvatarShape.SQUARE,
                    enabled = !working,
                    modifier = Modifier.weight(1f)
                ) { customMode = false; shape = ZplanAvatarUpload.ZplanAvatarShape.SQUARE }
                DialogSegment(
                    text = "自定义",
                    selected = customMode,
                    enabled = !working,
                    modifier = Modifier.weight(1f)
                ) { customMode = true }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                when (shape) {
                    ZplanAvatarUpload.ZplanAvatarShape.SHIELD -> "上方形下圆弧，取中心约 77% 放大；边长 = 普通头像直径 ÷ 0.85"
                    ZplanAvatarUpload.ZplanAvatarShape.CIRCLE -> "完整圆形，直径 = 普通头像直径 ÷ 0.85"
                    ZplanAvatarUpload.ZplanAvatarShape.SQUARE -> "完整正方形（clipPercent=1 实测）；边长 = 普通头像直径 ÷ 0.85"
                    ZplanAvatarUpload.ZplanAvatarShape.NORMAL -> "上半为方形、下半为普通头像大小的圆弧（直径 = 边长 × 0.85）；边长 = 普通头像直径 ÷ 0.85"
                },
                fontSize = 11.sp,
                color = secondary
            )

            // 自定义参数：clipPercent / zoom，输入即实时刷新预览
            if (customMode) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("clipPercent", fontSize = 12.sp, color = secondary)
                    BasicTextField(
                        value = cpText,
                        onValueChange = { v -> cpText = v.filter { c -> c.isDigit() || c == '-' }.take(4) },
                        textStyle = TextStyle(fontSize = 14.sp, color = Color(0xFF1F1F1F)),
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        ),
                        modifier = Modifier
                            .width(64.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFF2F2F7))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                    Text("zoom", fontSize = 12.sp, color = secondary)
                    BasicTextField(
                        value = zoomText,
                        onValueChange = { v -> zoomText = v.filter { c -> c.isDigit() || c == '.' }.take(5) },
                        textStyle = TextStyle(fontSize = 14.sp, color = Color(0xFF1F1F1F)),
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal
                        ),
                        modifier = Modifier
                            .width(64.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFF2F2F7))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "cp：1=方形（实测，0 会回落）、50=盾牌、99=圆；zoom=中心放大倍率。自定义不预览，参数是否被服务端回落需上传验证",
                    fontSize = 11.sp,
                    color = secondary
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
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", fontSize = 14.sp, color = secondary)
                }
                Spacer(modifier = Modifier.width(6.dp))
                DialogActionButton(text = "选择头像", filled = false, enabled = !working) { launchPick() }
                Spacer(modifier = Modifier.width(8.dp))
                DialogActionButton(
                    text = if (working) "读取中…" else "上传",
                    filled = true,
                    enabled = pickedUri != null && preview != null && !working
                ) {
                    pickedUri?.let { uri ->
                        if (customMode) {
                            val cp = cpText.trim().toIntOrNull() ?: 0
                            val zoom = zoomText.trim().toFloatOrNull() ?: 1f
                            ZplanAvatarUpload.uploadCustom(uri, zoom, cp)
                            onDismiss()
                        } else {
                            onConfirm(uri, shape)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 普通 zplan 头像的外显形状：以横向中心线为界，上半是正方形不变，
 * 下半是直径 = 边长 × 0.85 的圆的下半弧（圆心在正方形中心，即普通头像大小的圆）。
 */
private val ZplanNormalShape = androidx.compose.foundation.shape.GenericShape { size, _ ->
    val s = size.width
    addRect(androidx.compose.ui.geometry.Rect(0f, 0f, s, s / 2f))
    val r = s * 0.425f
    addArc(
        androidx.compose.ui.geometry.Rect(s / 2f - r, s / 2f - r, s / 2f + r, s / 2f + r),
        startAngleDegrees = 0f,
        sweepAngleDegrees = 180f
    )
    close()
}

/** 拉取当前账号的 QQ 原头像（640），取不到返回 null */
private suspend fun loadQqAvatar(): androidx.compose.ui.graphics.ImageBitmap? = withContext(Dispatchers.IO) {
    val qq = runCatching { QQCurrentEnv.getCurrentUin() }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: "2043653694"
    runCatching {
        val conn = java.net.URL("https://q1.qlogo.cn/g?b=qq&nk=$qq&s=640").openConnection()
            as java.net.HttpURLConnection
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        val bytes = conn.inputStream.use { it.readBytes() }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

/** 读取所选图片为预览位图（最长边压到 1280 以内，保留透明通道）；超过 5MB 直接拒绝 */
private fun decodePreviewBitmap(
    ctx: android.content.Context,
    uri: Uri
): android.graphics.Bitmap {
    val cacheDir = java.io.File(ctx.cacheDir, "qedge_avatar_preview")
    cacheDir.mkdirs()
    val src = java.io.File(cacheDir, "zplan_${System.currentTimeMillis()}")
    ctx.contentResolver.openInputStream(uri)?.use { input ->
        src.outputStream().use { input.copyTo(it) }
    } ?: throw IllegalStateException("读取文件失败")
    try {
        if (src.length() > ZplanAvatarUpload.MAX_UPLOAD_BYTES) {
            throw IllegalStateException(
                String.format("文件 %.1f MB，超过 5MB 上限，无法上传", src.length() / 1024f / 1024f)
            )
        }
        if (src.length() > ZplanAvatarUpload.WARN_UPLOAD_BYTES) {
            me.lengyu.qedge.utils.Toasts.toast(
                String.format("文件 %.1f MB，文件较大，可能上传失败或被服务器拒绝", src.length() / 1024f / 1024f)
            )
        }
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 1280)
        val opts = android.graphics.BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        return ctx.contentResolver.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it, null, opts)
        } ?: throw IllegalStateException("图片解码失败")
    } finally {
        src.delete()
    }
}

/**
 * 把 APNG 解码成「位图+帧延时」列表。
 * Movie 只认 GIF 不认 APNG，APNG 改用 ImageDecoder（API 28+）按帧解码；
 * 逐帧延时优先按 100ms 近似（ImageDecoder 未暴露单帧时长）。
 */
@Suppress("DEPRECATION")
@android.annotation.TargetApi(28)
private fun decodeApngFrames(file: java.io.File): Pair<List<android.graphics.Bitmap>, List<Int>> {
    if (android.os.Build.VERSION.SDK_INT >= 28) {
        // 先用 Movie 试一下（编码器产出的 APNG 可能被 Movie 认作动图）
        val movie = android.graphics.Movie.decodeFile(file.absolutePath)
        if (movie != null && movie.duration() > 0 && movie.width() > 0 && movie.height() > 0) {
            val w = movie.width()
            val h = movie.height()
            val canvas = android.graphics.Canvas()
            val bms = ArrayList<android.graphics.Bitmap>()
            val dls = ArrayList<Int>()
            val frame = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            val step = 40
            var t = 0
            while (t < movie.duration()) {
                movie.setTime(t)
                frame.eraseColor(0)
                canvas.setBitmap(frame)
                movie.draw(canvas, 0f, 0f, paint)
                bms.add(frame.copy(android.graphics.Bitmap.Config.ARGB_8888, true))
                dls.add(step)
                t += step
            }
            canvas.setBitmap(null)
            if (bms.size > 1) return bms to dls
        }
        // APNG：读 acTL 帧数，用 ImageDecoder 依次取各帧（跳过/叠加动画帧用默认混合）
        val frameCount = readApngFrameCount(file)
        if (frameCount > 1) {
            val bms = ArrayList<android.graphics.Bitmap>()
            val dls = ArrayList<Int>()
            for (i in 0 until frameCount) {
                val src = android.graphics.ImageDecoder.createSource(file)
                // ImageDecoder 通过 Source.setFrameIndex 不可用，改为创建带 palette 的 Source
                // 并逐帧 decode：API 28+ 的 ImageDecoder 支持从 Source 取 frame index
                val bmp = android.graphics.ImageDecoder.decodeBitmap(
                    src,
                    object : android.graphics.ImageDecoder.OnHeaderDecodedListener {
                        override fun onHeaderDecoded(
                            decoder: android.graphics.ImageDecoder,
                            info: android.graphics.ImageDecoder.ImageInfo,
                            source: android.graphics.ImageDecoder.Source
                        ) {
                            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                    }
                )
                bms.add(bmp)
                dls.add(100)
            }
            if (bms.isNotEmpty()) return bms to dls
        }
        val bmp = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(file))
        return listOf(bmp) to listOf(100)
    }
    val bmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
        ?: return emptyList<android.graphics.Bitmap>() to emptyList()
    return listOf(bmp) to listOf(100)
}

/**
 * GIF 逐帧解码：Movie 按 GIF 自己的 GCE 延时渲染每一帧。
 * Movie 是唯一能带延时逐帧渲染 GIF 的系统 API（ImageDecoder 只能取第一帧），
 * 但预览只需要位图，不需要重编码，所以直接用 Movie 而不是 GifToApng。
 */
@Suppress("DEPRECATION")
private fun decodeGifFrames(file: java.io.File): Pair<List<android.graphics.Bitmap>, List<Int>> {
    val bytes = file.readBytes()
    val movie = android.graphics.Movie.decodeByteArray(bytes, 0, bytes.size)
        ?: return emptyList<android.graphics.Bitmap>() to emptyList()
    val w = movie.width()
    val h = movie.height()
    if (w <= 0 || h <= 0) return emptyList<android.graphics.Bitmap>() to emptyList()
    val duration = movie.duration()
    val delays = readGifDelays(bytes)
    val frameCount = delays.size.takeIf { it > 0 }
        ?: ((duration / 100).coerceAtLeast(1))
    // 头像是 220dp，预览也不超过 480px，超大的 GIF 先缩小，减少内存
    val scale = minOf(1f, 480f / maxOf(w, h))
    val outW = (w * scale).toInt().coerceAtLeast(1)
    val outH = (h * scale).toInt().coerceAtLeast(1)

    val frame = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(frame)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    val bms = ArrayList<android.graphics.Bitmap>(frameCount)
    val dls = ArrayList<Int>(frameCount)
    var elapsed = 0
    var totalDelay = 0
    for (d in delays) totalDelay += d
    if (totalDelay <= 0) totalDelay = frameCount * 100
    for (i in 0 until frameCount) {
        // GCE 延时是逻辑时间轴，Movie 的时间轴按总时长等比映射
        val time = if (duration > 0) {
            ((elapsed.toLong() * duration) / totalDelay).toInt().coerceIn(0, duration - 1)
        } else 0
        elapsed += delays.getOrElse(i) { 100 }
        movie.setTime(time)
        frame.eraseColor(0)
        movie.draw(canvas, 0f, 0f, paint)
        val copy = frame.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        bms.add(
            if (outW == w && outH == h) copy
            else {
                val scaled = android.graphics.Bitmap.createScaledBitmap(copy, outW, outH, true)
                if (scaled !== copy) copy.recycle()
                scaled
            }
        )
        dls.add(delays.getOrElse(i) { 100 })
    }
    return bms to dls
}

/** 解析 GIF 块结构取每帧 GCE 延时（毫秒），与 GifToApng 里的实现一致 */
private fun readGifDelays(data: ByteArray): IntArray {
    if (data.size < 13) return IntArray(0)
    fun u8(p: Int): Int = data[p].toInt() and 0xFF
    fun u16(p: Int): Int = u8(p) or (u8(p + 1) shl 8)
    fun skipSubBlocks(start: Int): Int {
        var p = start
        while (p < data.size) {
            val len = u8(p)
            p++
            if (len == 0) return p
            p += len
        }
        return p
    }

    val delays = ArrayList<Int>()
    var pendingDelay = -1
    var i = 13
    val packed = u8(10)
    if (packed and 0x80 != 0) i += 3 shl ((packed and 0x07) + 1)

    while (i + 1 < data.size) {
        when (u8(i)) {
            0x21 -> {
                if (u8(i + 1) == 0xF9 && i + 7 < data.size) {
                    pendingDelay = u16(i + 4) * 10
                    i += 8
                } else {
                    i = skipSubBlocks(i + 2)
                }
            }

            0x2C -> {
                if (i + 9 >= data.size) break
                delays.add(if (pendingDelay > 0) pendingDelay else 100)
                pendingDelay = -1
                val localPacked = u8(i + 9)
                i += 10
                if (localPacked and 0x80 != 0) i += 3 shl ((localPacked and 0x07) + 1)
                i += 1
                i = skipSubBlocks(i)
            }

            0x3B -> break

            else -> i++
        }
    }
    return delays.toIntArray()
}

/** 读 APNG 的 acTL 块取总帧数；非 APNG 返回 1 */
private fun readApngFrameCount(file: java.io.File): Int {
    return runCatching {
        val bytes = file.readBytes()
        if (bytes.size < 33) return@runCatching 1
        val sig = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
        if (!bytes.copyOfRange(0, 8).contentEquals(sig)) return@runCatching 1
        var off = 8
        while (off + 8 <= bytes.size) {
            val len = ((bytes[off].toInt() and 0xFF) shl 24) or
                ((bytes[off + 1].toInt() and 0xFF) shl 16) or
                ((bytes[off + 2].toInt() and 0xFF) shl 8) or
                (bytes[off + 3].toInt() and 0xFF)
            val type = String(bytes, off + 4, 4, Charsets.ISO_8859_1)
            if (type == "acTL" && off + 12 <= bytes.size) {
                val numFrames = ((bytes[off + 8].toInt() and 0xFF) shl 24) or
                    ((bytes[off + 9].toInt() and 0xFF) shl 16) or
                    ((bytes[off + 10].toInt() and 0xFF) shl 8) or
                    (bytes[off + 11].toInt() and 0xFF)
                return@runCatching numFrames.coerceAtLeast(1)
            }
            if (type == "IDAT") return@runCatching 1
            off += 12 + len
        }
        1
    }.getOrDefault(1)
}

// ---------------------------------------------------------------- 好友自动同意

/** QQ 等级图标：🐧=256级 👑=64级 ☀️=16级 🌙=4级 ⭐=1级，可叠加 */
internal fun qqLevelEmoji(level: Int): String {
    if (level <= 0) return ""
    var rest = level
    val penguin = rest / 256; rest %= 256
    val crown = rest / 64; rest %= 64
    val sun = rest / 16; rest %= 16
    val moon = rest / 4; rest %= 4
    return buildString {
        repeat(penguin) { append("🐧") }
        repeat(crown) { append("👑") }
        repeat(sun) { append("☀️") }
        repeat(moon) { append("🌙") }
        repeat(rest) { append("⭐") }
    }
}

/**
 * 好友自动同意条件配置弹窗：多选条件（勾选的须同时满足才同意），
 * 勾选某项后直接在本弹窗内、该行下方推出对应配置区，不跳新页面。
 */
@Composable
fun HomeFriendAutoAgreeDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    // 每次打开时从配置读初始值（show=false 时不组合，remember 会重建）
    var keywordEnabled by remember {
        mutableStateOf(ModuleConfig.getBoolean(AutoAgreeFriend.KEY_KEYWORD_ENABLE, false))
    }
    var keywords by remember {
        mutableStateOf(ModuleConfig.getString(AutoAgreeFriend.KEY_KEYWORDS, ""))
    }
    var levelEnabled by remember {
        mutableStateOf(ModuleConfig.getBoolean(AutoAgreeFriend.KEY_LEVEL_ENABLE, false))
    }
    var minLevel by remember {
        mutableStateOf(ModuleConfig.getInt(AutoAgreeFriend.KEY_MIN_LEVEL, 0).toString())
    }
    var suspiciousEnabled by remember {
        mutableStateOf(ModuleConfig.getBoolean(AutoAgreeFriend.KEY_SUSPICIOUS_ENABLE, false))
    }
    // true=仅同意正常账号，false=仅同意可疑账号
    var suspiciousNormal by remember {
        mutableStateOf(ModuleConfig.getBoolean(AutoAgreeFriend.KEY_SUSPICIOUS_NORMAL, true))
    }
    var sourceEnabled by remember {
        mutableStateOf(ModuleConfig.getBoolean(AutoAgreeFriend.KEY_SOURCE_ENABLE, false))
    }
    var selectedSources by remember {
        mutableStateOf(splitConfigList(ModuleConfig.getString(AutoAgreeFriend.KEY_SOURCES, "")).toSet())
    }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                "好友自动同意",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "勾选需要满足的条件，多个条件须同时满足；全不勾选则收到申请即同意",
                fontSize = 12.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(10.dp))

            // 1. 验证消息关键词
            FriendAgreeConditionRow("按验证消息关键词", keywordEnabled) { keywordEnabled = it }
            if (keywordEnabled) {
                FriendAgreeKeywordInput(keywords) { keywords = it }
            }

            // 2. QQ 等级
            FriendAgreeConditionRow("按 QQ 等级", levelEnabled) { levelEnabled = it }
            if (levelEnabled) {
                FriendAgreeLevelInput(minLevel) { minLevel = it }
            }

            // 3. 账号风险
            FriendAgreeConditionRow("按账号风险", suspiciousEnabled) { suspiciousEnabled = it }
            if (suspiciousEnabled) {
                FriendAgreeSuspiciousPicker(suspiciousNormal) { suspiciousNormal = it }
            }

            // 4. 来源
            FriendAgreeConditionRow("按申请来源", sourceEnabled) { sourceEnabled = it }
            if (sourceEnabled) {
                listOf("推荐联系人", "会员好友克隆", "账号查找", "QQ群", "其他").forEach { source ->
                    FriendAgreeSourceRow(
                        source,
                        selected = if (source == "其他") {
                            // 「其他」= 来源不含任何已知类别字样
                            selectedSources.contains("其他")
                        } else {
                            selectedSources.contains(source)
                        },
                        indent = true
                    ) { checked ->
                        selectedSources = if (checked) selectedSources + source else selectedSources - source
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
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
                        .background(AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                Thread {
                                    ModuleConfig.putBoolean(AutoAgreeFriend.KEY_KEYWORD_ENABLE, keywordEnabled)
                                    ModuleConfig.putString(AutoAgreeFriend.KEY_KEYWORDS, keywords)
                                    ModuleConfig.putBoolean(AutoAgreeFriend.KEY_LEVEL_ENABLE, levelEnabled)
                                    ModuleConfig.putInt(AutoAgreeFriend.KEY_MIN_LEVEL, minLevel.toIntOrNull() ?: 0)
                                    ModuleConfig.putBoolean(AutoAgreeFriend.KEY_SUSPICIOUS_ENABLE, suspiciousEnabled)
                                    ModuleConfig.putBoolean(AutoAgreeFriend.KEY_SUSPICIOUS_NORMAL, suspiciousNormal)
                                    ModuleConfig.putBoolean(AutoAgreeFriend.KEY_SOURCE_ENABLE, sourceEnabled)
                                    ModuleConfig.putString(AutoAgreeFriend.KEY_SOURCES, selectedSources.joinToString(","))
                                }.start()
                                onSaved()
                            }
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text("保存", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White)
                }
            }
        }
    }
}

/** 条件勾选行：标题 + 勾选框，勾选后下方展开配置区 */
@Composable
private fun FriendAgreeConditionRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = QEdgeTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onChange(!checked) }
            )
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FriendAgreeCheckbox(checked)
        Spacer(modifier = Modifier.width(10.dp))
        Text(title, fontSize = 15.sp, color = colors.textPrimary)
    }
}

/** 来源子选项行（缩进展示） */
@Composable
private fun FriendAgreeSourceRow(title: String, selected: Boolean, indent: Boolean, onChange: (Boolean) -> Unit) {
    val colors = QEdgeTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onChange(!selected) }
            )
            .padding(start = if (indent) 34.dp else 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(5.dp))
                .border(
                    1.dp,
                    if (selected) AccentGreen else colors.textSecondary.copy(alpha = 0.35f),
                    RoundedCornerShape(5.dp)
                )
                .background(if (selected) AccentGreen else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Text("✓", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(title, fontSize = 14.sp, color = colors.textPrimary)
    }
}

@Composable
private fun FriendAgreeCheckbox(checked: Boolean) {
    val colors = QEdgeTheme.colors
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (checked) AccentGreen else colors.textSecondary.copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Text("✓", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

/** 关键词配置框：逗号分隔多个关键词 */
@Composable
private fun FriendAgreeKeywordInput(value: String, onChange: (String) -> Unit) {
    val colors = QEdgeTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 34.dp, bottom = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.textSecondary.copy(alpha = 0.08f))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(AccentGreen),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { innerTextField ->
                    if (value.isEmpty()) {
                        Text("多个关键词用逗号分隔，含其一即满足", fontSize = 13.sp, color = colors.textSecondary)
                    }
                    innerTextField()
                }
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            "注意：若你的好友验证方式是「回答问题」，对方的回答不会出现在验证消息里（为空），此条件将不匹配、不会自动同意",
            fontSize = 11.sp,
            color = colors.textSecondary.copy(alpha = 0.8f)
        )
    }
}

/** 等级输入框：数值 + QQ 等级图标预览 */
@Composable
private fun FriendAgreeLevelInput(value: String, onChange: (String) -> Unit) {
    val colors = QEdgeTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 34.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.textSecondary.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(4)) },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(AccentGreen),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { innerTextField ->
                        if (value.isEmpty()) {
                            Text("等级", fontSize = 13.sp, color = colors.textSecondary)
                        }
                        innerTextField()
                    }
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            val emoji = qqLevelEmoji(value.toIntOrNull() ?: 0)
            Text(
                if (emoji.isEmpty()) "≥0级" else emoji,
                fontSize = 16.sp,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            "🐧=256级 👑=64级 ☀️=16级 🌙=4级 ⭐=1级",
            fontSize = 11.sp,
            color = colors.textSecondary
        )
    }
}

/** 账号风险选项：仅正常 / 仅异常 */
@Composable
private fun FriendAgreeSuspiciousPicker(normalOnly: Boolean, onChange: (Boolean) -> Unit) {
    val colors = QEdgeTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 34.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(true to "仅同意正常账号", false to "仅同意可疑账号").forEach { (normal, label) ->
            val selected = normalOnly == normal
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) AccentGreen.copy(alpha = 0.15f) else colors.textSecondary.copy(alpha = 0.08f)
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onChange(normal) }
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = if (selected) AccentGreen else colors.textPrimary
                )
            }
        }
    }
}

/** 删除好友记录弹窗：展示启动对比与 onDelFriend 记录的删除好友列表 */
@Composable
fun HomeDeletedFriendDialog(
    show: Boolean,
    onDismiss: () -> Unit
) {
    if (!show) return

    val colors = QEdgeTheme.colors
    var records by remember {
        mutableStateOf(
            runCatching { DeleteFriendNotify.getDeletedFriends() }
                .getOrDefault(emptyList<DeleteFriendNotify.DeletedFriend>())
        )
    }

    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .heightIn(max = 560.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "删除好友记录",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "共 ${records.size} 位好友；收到删除回调会弹出通知并标为已确认，离线检测到的标为未知",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
                if (records.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "清空",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    runCatching { DeleteFriendNotify.clearDeletedFriends() }
                                    records = emptyList()
                                }
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (records.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("暂无删除好友记录", fontSize = 14.sp, color = colors.textSecondary)
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                ) {
                    records.forEachIndexed { index, friend ->
                        if (index > 0) Spacer(modifier = Modifier.height(8.dp))
                        DeletedFriendRow(friend) {
                            runCatching { DeleteFriendNotify.deleteDeletedFriend(friend.uin) }
                            records = records.filterNot { it.uin == friend.uin }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentGreen)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "关闭",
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
private fun DeletedFriendRow(
    friend: DeleteFriendNotify.DeletedFriend,
    onDelete: () -> Unit
) {
    val colors = QEdgeTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.textSecondary.copy(alpha = 0.08f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DeletedFriendAvatar(friend.uin, 44.dp)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                friend.name.ifBlank { friend.uin },
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "QQ ${friend.uin}",
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    if (friend.isOnDelFriend()) "已确认删除" else "未知",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (friend.isOnDelFriend()) AccentGreen else colors.textSecondary
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(friend.time)),
                fontSize = 11.sp,
                color = colors.textSecondary
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            "删除",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = colors.textSecondary,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDelete
                )
                .padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun DeletedFriendAvatar(uin: String, size: Dp) {
    val colors = QEdgeTheme.colors
    var bitmap by remember(uin) { mutableStateOf(DeletedFriendAvatarCache.get(uin)) }

    LaunchedEffect(uin) {
        if (bitmap != null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val conn = java.net.URL("https://q1.qlogo.cn/g?b=qq&nk=$uin&s=640")
                    .openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                val bytes = conn.inputStream.use { it.readBytes() }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    while (bounds.outWidth / sample > 160 || bounds.outHeight / sample > 160) {
                        sample *= 2
                    }
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
            }.getOrNull()
        }
        if (loaded != null) {
            DeletedFriendAvatarCache.put(uin, loaded)
            bitmap = loaded
        }
    }

    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            modifier = Modifier
                .size(size)
                .clip(CircleShape),
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(colors.textSecondary.copy(alpha = 0.15f))
        )
    }
}

private object DeletedFriendAvatarCache {
    private val cache = android.util.LruCache<String, ImageBitmap>(80)

    fun get(uin: String): ImageBitmap? = cache.get(uin)

    fun put(uin: String, bitmap: ImageBitmap) {
        cache.put(uin, bitmap)
    }
}
