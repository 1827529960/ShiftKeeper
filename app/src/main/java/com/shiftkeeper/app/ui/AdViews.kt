package com.shiftkeeper.app.ui

import android.app.Activity
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.shiftkeeper.app.core.AdManager
import com.umeng.union.UMNativeAD
import com.umeng.union.widget.UMNativeLayout

/**
 * 开屏广告容器：覆盖全屏，广告加载完成后自动移除。
 * 加载失败或超时会自动放行，不阻塞应用启动。
 */
@Composable
fun SplashAdHost(
    activity: Activity,
    slotId: String,
    onFinished: () -> Unit
) {
    if (slotId.isBlank()) {
        LaunchedEffect(Unit) { onFinished() }
        return
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AndroidView(
            factory = { ctx ->
                android.widget.FrameLayout(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                // 每次进入时加载一次；onFinished 会移除整个容器
                AdManager.loadAndShowSplash(
                    activity = activity,
                    container = view,
                    slotId = slotId,
                    timeoutMs = 4000,
                    onDismiss = { onFinished() }
                )
            }
        )
    }
}

/**
 * 信息流广告卡片：原生广告就绪后才显示，否则整块不占位。
 */
@Composable
fun FeedAdCard(
    slotId: String,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var ad by remember(slotId, enabled) { mutableStateOf<UMNativeAD?>(null) }

    if (!enabled || slotId.isBlank()) return

    DisposableEffect(slotId, enabled) {
        // 延迟 3 秒再请求：给友盟 SDK 采集设备标识（zid）留时间，
        // 否则太早请求会拿不到 zid 而返回 1006。
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            kotlinx.coroutines.delay(3000)
            android.util.Log.i("AdManager", "信息流 准备请求 slot=$slotId enabled=$enabled")
            AdManager.loadNative(
                slotId = slotId,
                isFeed = true,
                onReady = { display -> ad = display },
                onFailed = { /* 失败不展示占位 */ }
            )
        }
        onDispose {
            job.cancel()
            ad = null
        }
    }

    val current = ad ?: return

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Box(Modifier.fillMaxWidth()) {
            AndroidView(
                factory = { ctx ->
                    UMNativeLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
                update = { view ->
                    if (view is UMNativeLayout) {
                        AdManager.bindNative(
                            context = context,
                            ad = current,
                            container = view,
                            clickViews = listOf(view)
                        )
                    }
                }
            )
        }
    }
}

/**
 * banner 广告位：预留的横幅容器，配置了 slotId 且启用时才显示。
 */
@Composable
fun BannerAdSlot(
    slotId: String,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var ad by remember(slotId, enabled) { mutableStateOf<UMNativeAD?>(null) }

    if (!enabled || slotId.isBlank()) return

    DisposableEffect(slotId, enabled) {
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            kotlinx.coroutines.delay(4000)
            android.util.Log.i("AdManager", "Banner 准备请求 slot=$slotId enabled=$enabled")
            AdManager.loadNative(
                slotId = slotId,
                isFeed = false,
                onReady = { display -> ad = display },
                onFailed = { }
            )
        }
        onDispose {
            job.cancel()
            ad = null
        }
    }

    val current = ad ?: return

    AndroidView(
        factory = { ctx ->
            UMNativeLayout(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp),
        update = { view ->
            if (view is UMNativeLayout) {
                AdManager.bindNative(
                    context = context,
                    ad = current,
                    container = view,
                    clickViews = listOf(view)
                )
            }
        }
    )
}
