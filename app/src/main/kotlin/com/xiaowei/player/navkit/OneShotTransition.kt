package com.xiaowei.player.navkit

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.itgsa.animation.sharedview.ViewAnimationConfig
import com.itgsa.animation.sharedview.ViewAnimationExtras
import com.itgsa.animation.sharedview.ViewAnimationListener
import com.itgsa.animation.sharedview.ViewAnimationManager
import com.xiaowei.player.DetailActivity
import java.util.Locale
import kotlin.math.roundToInt
import android.os.Bundle
import android.util.Log

class OneShotSource(
    val bitmap: Bitmap,
    val bounds: Rect,
    val radius: Float,
)

class OneShotCapture(
    private val window: Window?,
) {
    var bounds: Rect? = null
    var radiusPx: Float = 0f

    fun capture(onResult: (OneShotSource?) -> Unit) {
        captureAttempt(onResult, 2)
    }

    private fun captureAttempt(
        onResult: (OneShotSource?) -> Unit,
        attempts: Int,
    ) {
        val rect = bounds?.let { Rect(it) }
        val target = window
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            rect == null ||
            target == null ||
            rect.width() <= 0 ||
            rect.height() <= 0
        ) {
            Log.w("OneShot", "capture unavailable: window=${target != null} rect=$rect")
            onResult(null)
            return
        }
        val radius = radiusPx
        val bitmap = Bitmap.createBitmap(rect.width(), rect.height(), Bitmap.Config.ARGB_8888)
        val retry: () -> Unit = {
            bitmap.recycle()
            if (attempts > 1) {
                Handler(Looper.getMainLooper()).postDelayed({ captureAttempt(onResult, attempts - 1) }, 80)
            } else {
                onResult(null)
            }
        }
        try {
            PixelCopy.request(
                target,
                rect,
                bitmap,
                { result ->
                    if (result == PixelCopy.SUCCESS) {
                        onResult(OneShotSource(bitmap, rect, radius))
                    } else {
                        Log.w("OneShot", "capture failed: $result")
                        retry()
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        } catch (e: Throwable) {
            Log.w("OneShot", "capture error: $e")
            retry()
        }
    }
}

fun Modifier.oneShotCapture(
    capture: OneShotCapture?,
    radius: Dp,
): Modifier =
    composed {
        if (capture == null) return@composed Modifier
        val screenDensity = LocalDensity.current
        SideEffect {
            capture.radiusPx = with(screenDensity) { radius.toPx() }
        }
        this.onGloballyPositioned { coordinates ->
            val windowBounds = coordinates.boundsInWindow()
            capture.bounds =
                Rect(
                    windowBounds.left.roundToInt(),
                    windowBounds.top.roundToInt(),
                    windowBounds.right.roundToInt(),
                    windowBounds.bottom.roundToInt(),
                )
        }
    }

object OneShotTransition {
    const val EXTRA_ALBUM_ID = "oneShotAlbumId"
    const val EXTRA_ARTIST_NAME = "oneShotArtistName"
    const val EXTRA_RECOMMEND_TITLE = "oneShotRecommendTitle"
    const val EXTRA_ONE_SHOT = "oneShotEnabled"

    private val listener: ViewAnimationListener by lazy {
        object : ViewAnimationListener {
            override fun onAnimationStart(animMode: Int) {
            }

            override fun onAnimationEnd(animMode: Int) {
            }

            override fun onAnimationCancel(animMode: Int) {
            }
        }
    }

    val supported: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            runCatching { ViewAnimationManager.isViewAnimationSupported() }.getOrDefault(0) > 0
    }

    fun albumIntent(
        context: Context,
        albumId: Long,
    ): Intent = Intent(context, DetailActivity::class.java).putExtra(EXTRA_ALBUM_ID, albumId)

    fun artistIntent(
        context: Context,
        artistName: String,
    ): Intent = Intent(context, DetailActivity::class.java).putExtra(EXTRA_ARTIST_NAME, artistName)

    fun recommendIntent(
        context: Context,
        title: String,
    ): Intent = Intent(context, DetailActivity::class.java).putExtra(EXTRA_RECOMMEND_TITLE, title)

    fun boundsOnScreen(
        context: Context,
        windowBounds: Rect,
    ): Rect {
        if (usesWindowBounds()) return Rect(windowBounds)
        val decor = (context as? Activity)?.window?.decorView ?: return Rect(windowBounds)
        val location = IntArray(2)
        decor.getLocationOnScreen(location)
        return Rect(
            windowBounds.left + location[0],
            windowBounds.top + location[1],
            windowBounds.right + location[0],
            windowBounds.bottom + location[1],
        )
    }

    private fun usesWindowBounds(): Boolean {
        val extras =
            runCatching { ViewAnimationManager.getViewAnimationExtras() }.getOrNull()
                ?: return false
        val meta = extras[ViewAnimationExtras.EXTRA_BOUNDS] ?: return false
        val parts = meta.split("|")
        if (parts.size >= 2) {
            val token = parts[1].trim().uppercase(Locale.ROOT)
            if (token == "SCREEN" || token == "WINDOW") return token == "WINDOW"
        }
        return meta.uppercase(Locale.ROOT).contains("WINDOW")
    }

    private fun applyBackgroundExtras(bundle: Bundle) {
        val extras = runCatching { ViewAnimationManager.getViewAnimationExtras() }.getOrNull() ?: return
        if (extras.containsKey(ViewAnimationExtras.EXTRA_BLUR)) {
            bundle.putBoolean(ViewAnimationExtras.EXTRA_BLUR, true)
        }
        if (extras.containsKey(ViewAnimationExtras.EXTRA_EDGE_FILL_MODE)) {
            bundle.putInt(ViewAnimationExtras.EXTRA_EDGE_FILL_MODE, 1)
        }
    }

    fun open(
        activity: Activity,
        intent: Intent,
        source: OneShotSource?,
        backgroundColor: Int,
        onFallback: () -> Unit,
    ): Boolean {
        if (!supported || source == null) return false
        if (launch(activity, intent, source, backgroundColor)) return true
        Handler(Looper.getMainLooper()).postDelayed({
            if (!launch(activity, intent, source, backgroundColor)) onFallback()
        }, 120)
        return true
    }

    private fun launch(
        activity: Activity,
        intent: Intent,
        source: OneShotSource,
        backgroundColor: Int,
    ): Boolean =
        runCatching {
            val bounds = boundsOnScreen(activity, source.bounds)
            val bundle = ViewAnimationConfig().setColor(backgroundColor).setRadius(source.radius).toBundle()
            applyBackgroundExtras(bundle)
            val options =
                ViewAnimationManager.makeViewAnimationOptions(
                    source.bitmap,
                    bounds,
                    source.radius,
                    bundle,
                    listener,
                ) ?: return false
            intent.putExtra(EXTRA_ONE_SHOT, true)
            activity.startActivity(intent, options.toBundle())
            true
        }.onFailure { Log.w("OneShot", "launch error: $it") }.getOrDefault(false)

    fun overrideBack(
        activity: Activity,
        backAnimType: Int? = null,
        backgroundColor: Int,
    ) {
        if (!supported) return
        runCatching {
            val config = ViewAnimationConfig().setColor(backgroundColor)
            if (backAnimType != null) config.setBackAnimType(backAnimType)
            val bundle = config.toBundle()
            applyBackgroundExtras(bundle)
            ViewAnimationManager.overrideViewAnimationTransition(activity, bundle)
        }
    }
}
