package me.lengyu.qedge.ui.components.molecules

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.lengyu.qedge.ui.components.atoms.QEdgeCard
import me.lengyu.qedge.ui.core.theme.QEdgeTheme

/**
 * 顶栏图标用代码内置矢量图，不依赖模块 APK 的资源表。
 *
 * 模块页在寄生环境里用的是「框架 + 宿主 + 模块」三合一自建 Resources，
 * Android 16 + NPatch 上按 id 解析 XML 会拿到非 vector 的内容，
 * painterResource 因此抛 IllegalArgumentException: Only VectorDrawables and rasterized
 * asset types are supported，整个设置页闪退。改成内置 ImageVector 后不再走资源查找。
 */
private object TopBarIcons {
    val ChevronRight: ImageVector by lazy {
        vectorOf("TopBarChevronRight", "M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z")
    }
    val Search: ImageVector by lazy {
        vectorOf(
            "TopBarSearch",
            "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 " +
                "5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14" +
                "C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z"
        )
    }
    val Sun: ImageVector by lazy {
        vectorOf(
            "TopBarSun",
            "M12,7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5 5,-2.24 5,-5 -2.24,-5 -5,-5zM2,13h2v-2H2v2zM20,13h2" +
                "v-2h-2v2zM11,2v2h2V2h-2zM11,20v2h2v-2h-2zM5.99,4.58L4.58,5.99l1.41,1.41 1.41,-1.41 -1.41" +
                "-1.41zM18.01,19.42l1.41,-1.41 -1.41,-1.41 -1.41,1.41 1.41,1.41zM18.01,4.58l-1.41,1.41 1.41" +
                ",1.41 1.41,-1.41 -1.41,-1.41zM7.4,16.6l-1.41,1.41 1.41,1.41 1.41,-1.41 -1.41,-1.41z"
        )
    }
    val Moon: ImageVector by lazy {
        vectorOf(
            "TopBarMoon",
            "M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9 9,-4.03 9,-9c0,-0.46 -0.04,-0.92 -0.1,-1.36 -0.98," +
                "1.37 -2.58,2.26 -4.4,2.26 -2.98,0 -5.4,-2.42 -5.4,-5.4 0,-1.81 0.89,-3.42 2.26,-4.4 -0.44," +
                "-0.06 -0.9,-0.1 -1.36,-0.1z"
        )
    }
    /** GitHub 标志：与 res/drawable/ic_logo_github.xml 同一份路径数据，走内置矢量避免寄生环境的资源解析问题 */
    val GitHub: ImageVector by lazy {
        vectorOf(
            "TopBarGitHub",
            "M12,0.297c-6.63,0 -12,5.373 -12,12c0,5.303 3.438,9.8 8.205,11.385c0.6,0.113 0.82,-0.258 0.82," +
                "-0.577c0,-0.285 -0.01,-1.04 -0.015,-2.04c-3.338,0.724 -4.042,-1.61 -4.042,-1.61C4.422,18.07 " +
                "3.633,17.7 3.633,17.7c-1.087,-0.744 0.084,-0.729 0.084,-0.729c1.205,0.084 1.838,1.236 1.838," +
                "1.236c1.07,1.835 2.809,1.305 3.495,0.998c0.108,-0.776 0.417,-1.305 0.76,-1.605c-2.665,-0.3 " +
                "-5.466,-1.332 -5.466,-5.93c0,-1.31 0.465,-2.38 1.235,-3.22c-0.135,-0.303 -0.54,-1.523 0.105," +
                "-3.176c0,0 1.005,-0.322 3.3,1.23c0.96,-0.267 1.98,-0.399 3,-0.405c1.02,0.006 2.04,0.138 3," +
                "0.405c2.28,-1.552 3.285,-1.23 3.285,-1.23c0.645,1.653 0.24,2.873 0.12,3.176c0.765,0.84 1.23," +
                "1.91 1.23,3.22c0,4.61 -2.805,5.625 -5.475,5.92c0.42,0.36 0.81,1.096 0.81,2.22c0,1.606 " +
                "-0.015,2.896 -0.015,3.286c0,0.315 0.21,0.69 0.825,0.57C20.565,22.092 24,17.592 24,12.297c0," +
                "-6.627 -5.373,-12 -12,-12"
        )
    }

    private fun vectorOf(name: String, pathData: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = PathParser().parsePathString(pathData).toNodes(),
            fill = SolidColor(Color.Black)
        ).build()
}

@Composable
fun QEdgeTopBar(
    title: String,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = false,
    onBackClick: () -> Unit = {},
    isDarkTheme: Boolean = false,
    showThemeButton: Boolean = true,
    onThemeToggle: () -> Unit = {},
    showCreateButton: Boolean = false,
    onCreateClick: () -> Unit = {},
    showDocButton: Boolean = false,
    onDocClick: () -> Unit = {},
    showUpdateLogButton: Boolean = false,
    onUpdateLogClick: () -> Unit = {},
    showAvatarButton: Boolean = false,
    avatarBitmap: android.graphics.Bitmap? = null,
    onAvatarClick: () -> Unit = {},
    showSponsorButton: Boolean = false,
    onSponsorClick: () -> Unit = {},
    /** 赞助按钮在根布局中的位置：首页用它作为页面过渡动画的起点 */
    onSponsorBounds: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    /** 标题右侧的搜索按钮：点击切换搜索框展开/收起 */
    showSearchButton: Boolean = false,
    searchActive: Boolean = false,
    onSearchClick: () -> Unit = {},
    actions: @Composable () -> Unit = {}
) {
    val colors = QEdgeTheme.colors
    val rotation by animateFloatAsState(
        targetValue = if (isDarkTheme) 180f else 0f,
        animationSpec = tween(durationMillis = 300),
        label = "themeRotation"
    )

    // 窄屏 / 大字号设备上，右侧 5 个图标会把标题挤到只剩一两个字宽，
    // 中文就会「一个字一行」竖着排（或两个一行）。这里统一处理：
    //   1. 标题强制单行 + 超出省略，永远不换行；
    //   2. 窄屏时图标缩小、间距收紧，把宽度让给标题；
    //   3. 标题字号按可用宽度档位收缩，尽量完整显示。
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val compact = maxWidth < 420.dp
        val iconSize = if (compact) 36.dp else 40.dp
        val iconGap = if (compact) 6.dp else 10.dp
        val backGap = if (compact) 8.dp else 12.dp
        val baseTitleFont = if (showBackButton) 20.sp else 28.sp
        // 窄屏再收一档字号，保证 4 个汉字（模块首页 / 拓展脚本 / 冷雨Java / 文件管理）能一行放下
        val titleFont = if (compact) (if (showBackButton) 18.sp else 24.sp) else baseTitleFont

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showBackButton) {
                QEdgeCard(
                    modifier = Modifier.size(iconSize),
                    glass = true,
                    animateContentSize = false,
                    onClick = onBackClick
                ) {
                    Box(modifier = Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                        Icon(
                            TopBarIcons.ChevronRight,
                            "返回",
                            Modifier.size(24.dp).rotate(180f),
                            colors.textPrimary
                        )
                    }
                }
                Spacer(modifier = Modifier.width(backGap))
            }

            Text(
                text = title,
                // 单行 + 不换行：彻底杜绝「竖排 / 一个字一行」
                fontSize = titleFont,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            actions()

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showSearchButton) {
                    QEdgeCard(
                        modifier = Modifier.size(iconSize),
                        glass = true,
                        animateContentSize = false,
                        onClick = onSearchClick
                    ) {
                        Box(modifier = Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                            if (searchActive) {
                                Text("✕", fontSize = 18.sp, color = colors.textPrimary)
                            } else {
                                Icon(
                                    TopBarIcons.Search,
                                    "搜索功能",
                                    Modifier.size(24.dp),
                                    colors.textPrimary
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(iconGap))
                }

                if (showCreateButton) {
                    QEdgeCard(
                        modifier = Modifier.size(iconSize),
                        glass = true,
                        animateContentSize = false,
                        onClick = onCreateClick
                    ) {
                        Box(modifier = Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                            Text("+", fontSize = 22.sp, color = colors.accentGreen)
                        }
                    }
                    Spacer(modifier = Modifier.width(iconGap))
                }

                if (showDocButton) {
                    QEdgeCard(
                        modifier = Modifier.size(iconSize),
                        glass = true,
                        animateContentSize = false,
                        onClick = onDocClick
                    ) {
                        Box(modifier = Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                            Text("📖", fontSize = 18.sp)
                        }
                    }
                    Spacer(modifier = Modifier.width(iconGap))
                }

                if (showAvatarButton) {
                    QEdgeCard(
                        modifier = Modifier.size(iconSize),
                        glass = true,
                        animateContentSize = false,
                        onClick = onAvatarClick
                    ) {
                        Box(modifier = Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                            if (avatarBitmap != null) {
                                androidx.compose.foundation.Image(
                                    bitmap = avatarBitmap.asImageBitmap(),
                                    contentDescription = "用户头像",
                                    modifier = Modifier
                                        .size(iconSize)
                                        .clip(RoundedCornerShape(20.dp))
                                )
                            } else {
                                Text("👤", fontSize = 18.sp)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(iconGap))
                }

                if (showUpdateLogButton) {
                    QEdgeCard(
                        modifier = Modifier.size(iconSize),
                        glass = true,
                        animateContentSize = false,
                        onClick = onUpdateLogClick
                    ) {
                        Box(modifier = Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                            Text("📝", fontSize = 18.sp)
                        }
                    }
                    Spacer(modifier = Modifier.width(iconGap))
                }

                if (showSponsorButton) {
                    QEdgeCard(
                        modifier = Modifier
                            .size(iconSize)
                            .then(
                                // 上报按钮位置（根坐标），首页据此把新页面的缩放原点放在按钮上
                                if (onSponsorBounds != null) {
                                    Modifier.onGloballyPositioned { coords ->
                                        onSponsorBounds(coords.boundsInRoot())
                                    }
                                } else {
                                    Modifier
                                }
                            ),
                        glass = true,
                        animateContentSize = false,
                        onClick = onSponsorClick
                    ) {
                        Box(modifier = Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                            Icon(
                                TopBarIcons.GitHub,
                                "开源项目与致谢",
                                Modifier.size(24.dp),
                                colors.textPrimary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(iconGap))
                }

                if (showThemeButton) {
                    QEdgeCard(
                        modifier = Modifier.size(iconSize),
                        glass = true,
                        animateContentSize = false,
                        onClick = onThemeToggle
                    ) {
                        Box(modifier = Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                            Icon(
                                if (isDarkTheme) TopBarIcons.Sun else TopBarIcons.Moon,
                                "Toggle theme",
                                Modifier
                                    .size(24.dp)
                                    .rotate(rotation),
                                colors.textPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TopBarIconButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit) {
    val colors = QEdgeTheme.colors
    QEdgeCard(
        modifier = Modifier.size(44.dp),
        glass = true,
        animateContentSize = false,
        onClick = onClick
    ) {
        Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription,
                Modifier.size(24.dp),
                colors.textPrimary
            )
        }
    }
}