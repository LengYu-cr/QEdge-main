package me.lengyu.qedge.ui.pages.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import me.lengyu.qedge.R

enum class HomeUpdateStatus {
    IDLE,
    CHECKING,
    LATEST,
    AVAILABLE,
    ERROR
}

private enum class HomePage {
    MAIN,
    PROJECTS
}

@Composable
fun MainScreen(
    versionName: String,
    updateStatus: HomeUpdateStatus,
    onTGClick: () -> Unit,
    onUserBackendClick: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onUpdateLogClick: () -> Unit,
    onCheckUpdateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showSupportDialog by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf(HomePage.MAIN) }
    val currentTime = rememberHomeTime()

    BackHandler(enabled = page == HomePage.PROJECTS) {
        page = HomePage.MAIN
    }

    val railActions = listOf(
        HomeRailAction(
            iconRes = R.drawable.ic_logo_telegram,
            label = "Telegram",
            onClick = onTGClick
        ),
        HomeRailAction(
            iconRes = R.drawable.ic_logo_github,
            label = "开源项目",
            onClick = { page = HomePage.PROJECTS }
        ),
        HomeRailAction(
            iconRes = R.drawable.ic_user,
            label = "用户后台",
            onClick = onUserBackendClick
        ),
        HomeRailAction(
            iconRes = R.drawable.book,
            label = "更新日志",
            showDividerBefore = true,
            onClick = onUpdateLogClick
        ),
        HomeRailAction(
            iconRes = R.drawable.category,
            label = "适配列表",
            onClick = { showSupportDialog = true }
        )
    )

    Box(modifier = modifier.fillMaxSize()) {
        HomeScaffold(
            actions = railActions
        ) { toggleDrawer ->
            AnimatedContent(
                targetState = page,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val forward = targetState > initialState
                    val direction = if (forward) 1 else -1
                    (slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it / 5 * direction } +
                        fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { -it / 6 * direction } +
                            fadeOut(tween(160)))
                },
                label = "homePage"
            ) { current ->
                when (current) {
                    HomePage.MAIN -> HomeContentPanel(
                        versionName = versionName,
                        updateStatus = updateStatus,
                        currentTime = currentTime,
                        onMenuClick = toggleDrawer,
                        onCheckUpdateClick = onCheckUpdateClick
                    )

                    HomePage.PROJECTS -> HomeProjectsPage(
                        onBackClick = { page = HomePage.MAIN },
                        onMenuClick = toggleDrawer,
                        onOpenUrl = onOpenUrl
                    )
                }
            }
        }

        if (showSupportDialog) {
            HomeSupportDialog(onDismiss = { showSupportDialog = false })
        }
    }
}
