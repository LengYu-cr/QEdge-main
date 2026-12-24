package me.lengyu.qedge.ui.pages.home

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.lengyu.qedge.R
import me.lengyu.qedge.ui.components.atoms.QEdgeCard
import me.lengyu.qedge.ui.core.theme.QEdgeTheme

private const val GITHUB_URL = "https://github.com/"

private data class HomeRepo(
    val name: String,
    val description: String?,
    val path: String? = null,
    val url: String? = path?.let { GITHUB_URL + it },
    val avatarRes: Int? = null
)

private val authorRepos = listOf(
    HomeRepo("QEdge", "QEdge 模块开源仓库", "LengYu-cr/QEdge-main"),
    HomeRepo("RustBeanShell", "rbsh 脚本引擎，Rust 实现的高性能 BeanShell 兼容解释器", "LengYu-cr/RustBeanShell")
)

private val referenceRepos = listOf(
    HomeRepo("QFun", "Xposed 模块，QEdge 的借鉴项目", "oneQAQone/QFun")
)

private val helperUsers = listOf(
    HomeRepo("dartcv", "优化 UI，提供模块编写思路", "dartcv", avatarRes = R.drawable.avatar_dartcv),
    HomeRepo(
        "oneQAQone",
        "QFun 作者，提供技术和代码支持，QEdge 直接上游项目",
        "oneQAQone",
        avatarRes = R.drawable.avatar_oneqaqone
    ),
    HomeRepo(
        "linzhelan",
        "QStory 作者，提供 QStory 源代码供 QEdge 借鉴开发",
        "linzhelan",
        avatarRes = R.drawable.avatar_linzhelan
    )
)

private val sponsors = listOf(
    HomeRepo("顶端云", "赞助一台 16-16 服务器，为期一年", url = "https://cloud.dinduan.com/aff/MNAXRDDW"),
    HomeRepo("语鹿云盾", "赞助提供高防 CDN", url = "https://user.lucdn.cn/?aff=S491J7"),
    HomeRepo("是你的云", "提供免费的 DeepSeek、GLM 等海量模型 token，供 QEdge 开发", url = null)
)

private val techRepos = listOf(
    HomeRepo("DexKit", "运行时字节码检索，用于定位 Hook 点", "LuckyPray/DexKit"),
    HomeRepo("libxposed api", "现代 Xposed 模块接口定义", "libxposed/api"),
    HomeRepo("Rhino", "JavaScript 脚本引擎", "mozilla/rhino"),
    HomeRepo("Kotlin", "主要开发语言", "JetBrains/kotlin"),
    HomeRepo("Jetpack Compose", "声明式 UI 框架", "androidx/androidx"),
    HomeRepo("kotlinx.coroutines", "协程与异步任务", "Kotlin/kotlinx.coroutines"),
    HomeRepo("DexMaker", "运行时生成 Dex", "linkedin/dexmaker"),
    HomeRepo("Protobuf", "结构化数据序列化", "protocolbuffers/protobuf")
)

@Composable
internal fun HomeProjectsPage(
    onBackClick: () -> Unit,
    onMenuClick: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = QEdgeTheme.colors

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.cardBackground)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProjectsTopButton(
                iconRes = R.drawable.ic_chevron_right,
                iconModifier = Modifier
                    .size(22.dp)
                    .graphicsLayer { scaleX = -1f },
                description = "返回",
                onClick = onBackClick
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = "开源项目",
                color = colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.weight(1f))
            // 与首页左上角的菜单按钮保持一致的样式
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onMenuClick),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "☰",
                    color = colors.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Light
                )
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            ProjectsContent(onOpenUrl = onOpenUrl)
        }
    }
}

/**
 * QQ 模块首页「赞助」按钮打开的全屏页：
 * 内容与独立 App 的开源项目页一致，背景换成模块首页的自定义背景图（未设置时用主题背景色）。
 */
@Composable
internal fun ProjectsFullScreenPage(
    backgroundBitmap: Bitmap?,
    onBackClick: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = QEdgeTheme.colors
    BackHandler(onBack = onBackClick)

    // 整页消费点击事件，避免点空白处穿透到下面的首页卡片
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
    ) {
        if (backgroundBitmap != null) {
            Image(
                bitmap = backgroundBitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // 背景图亮部会压掉文字对比度：先叠一层薄暗纱，再让玻璃卡片自带底衬兜住文字
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.3f))
            )
        }
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(56.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProjectsTopButton(
                    iconRes = R.drawable.ic_chevron_right,
                    iconModifier = Modifier
                        .size(22.dp)
                        .graphicsLayer { scaleX = -1f },
                    description = "返回",
                    onClick = onBackClick
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = "开源项目",
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            ProjectsContent(
                onOpenUrl = onOpenUrl,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** 项目与致谢列表本体：独立 App 的开源项目页、QQ 模块首页的全屏页共用同一份内容 */
@Composable
private fun ProjectsContent(
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .fillMaxHeight()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item { SectionTitle("作者的项目") }
        items(authorRepos, key = { it.name }) { repo ->
            RepoRow(repo = repo, onOpenUrl = onOpenUrl)
        }
        item { SectionTitle("借鉴项目", topPadding = 28.dp) }
        items(referenceRepos, key = { it.name }) { repo ->
            RepoRow(repo = repo, onOpenUrl = onOpenUrl)
        }
        item { SectionTitle("提供帮助的用户", topPadding = 28.dp) }
        items(helperUsers, key = { it.name }) { repo ->
            RepoRow(repo = repo, onOpenUrl = onOpenUrl)
        }
        item { SectionTitle("赞助商", topPadding = 28.dp) }
        items(sponsors, key = { it.name }) { repo ->
            RepoRow(repo = repo, onOpenUrl = onOpenUrl)
        }
        // 赞助支持二维码：卡片自带「赞助作者 / 感谢你的支持！」标题
        item { SponsorCard(modifier = Modifier.padding(bottom = 10.dp)) }
        item { SectionTitle("技术栈", topPadding = 28.dp) }
        items(techRepos, key = { it.name }) { repo ->
            RepoRow(repo = repo, onOpenUrl = onOpenUrl)
        }
    }
}

@Composable
private fun ProjectsTopButton(
    iconRes: Int,
    iconModifier: Modifier,
    description: String,
    onClick: () -> Unit
) {
    val colors = QEdgeTheme.colors

    // 用玻璃卡片做底：与模块首页顶栏按钮一致，背景图模式下也有暗色底衬，图标不会融进照片
    QEdgeCard(
        modifier = Modifier.size(40.dp),
        glass = true,
        animateContentSize = false,
        cornerRadius = 20.dp,
        onClick = onClick
    ) {
        Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = description,
                modifier = iconModifier,
                tint = colors.textPrimary
            )
        }
    }
}

@Composable
private fun SectionTitle(title: String, topPadding: Dp = 6.dp) {
    val colors = QEdgeTheme.colors

    Text(
        text = title,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topPadding, bottom = 10.dp),
        color = colors.textSecondary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium
    )
}

@Composable
private fun RepoRow(repo: HomeRepo, onOpenUrl: (String) -> Unit) {
    val colors = QEdgeTheme.colors
    val url = repo.url

    // 与模块首页一致改用玻璃卡片：卡片自带的暗色底衬能压住背景图亮部，文字不再糊在照片上
    QEdgeCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
        glass = true,
        cornerRadius = 16.dp,
        // 没有链接的条目（如「是你的云」）也保留点击态：按压缩放 + 波纹，只是不跳转
        onClick = { if (url != null) onOpenUrl(url) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repo.avatarRes?.let { avatarRes ->
                Image(
                    painter = painterResource(avatarRes),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .border(1.dp, colors.textPrimary.copy(alpha = 0.12f), CircleShape)
                )
                Spacer(modifier = Modifier.size(14.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = repo.name,
                    color = colors.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                repo.description?.let { description ->
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = description,
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
                repo.path?.let { path ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = path,
                        color = colors.textSecondary.copy(alpha = 0.8f),
                        fontSize = 11.sp
                    )
                }
            }
            if (url != null) {
                Spacer(modifier = Modifier.size(12.dp))
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = colors.textSecondary.copy(alpha = 0.6f)
                )
            }
        }
    }
}
