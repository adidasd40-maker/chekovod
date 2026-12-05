package ru.bereza.chekovod.ads

import android.content.Context
import android.util.Log
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import ru.bereza.chekovod.ui.theme.ChekovodShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.yandex.mobile.ads.banner.BannerAdEventListener
import com.yandex.mobile.ads.banner.BannerAdSize
import com.yandex.mobile.ads.banner.BannerAdView
import com.yandex.mobile.ads.common.AdRequest
import com.yandex.mobile.ads.common.AdRequestError
import com.yandex.mobile.ads.common.ImpressionData
import com.yandex.mobile.ads.common.InitializationListener
import com.yandex.mobile.ads.common.YandexAds
import kotlin.math.roundToInt

/**
 * Встроенный баннер Яндексa в ленте.
 *
 * Баннер живёт только пока виден: при уходе из ленты его уничтожаем, иначе
 * SDK держит креатив в памяти. Ошибку загрузки не повторяем — так требует
 * документация SDK: повторные запросы после ошибки только жгут трафик.
 */
@Composable
fun YandexInlineBanner(modifier: Modifier = Modifier) {
    if (YandexAdsConfig.AD_UNIT_ID.isBlank()) return

    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    val banner = remember { mutableStateOf<BannerAdView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            banner.value?.destroy()
            banner.value = null
        }
    }

    if (failed) return

    // Баннер живёт в карточке того же вида, что карточка чека: такой же
    // радиус, тот же фон, та же ширина. Так реклама не выбивается из ленты.
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = ChekovodShapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { ctx ->
                    val container = FrameLayout(ctx)
                    // Ширину узнаём после раскладки: до этого она нулевая.
                    container.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                        val dp = (view.width / ctx.resources.displayMetrics.density).roundToInt()
                        if (banner.value == null && dp > 0) {
                            val adView = createBanner(ctx, dp, onError = { failed = true })
                            banner.value = adView
                            (view as FrameLayout).addView(adView)
                        }
                    }
                    container
                }
            )
        }
    }
}

private fun createBanner(
    context: Context,
    widthDp: Int,
    onError: () -> Unit
): BannerAdView {
    val screenHeightDp = context.resources.displayMetrics.run { heightPixels / density }.roundToInt()
    // Баннер в ленте не должен занимать полэкрана — ограничим четвертью.
    val maxHeight = (screenHeightDp / 4).coerceAtLeast(120)

    val adView = BannerAdView(context)
    adView.setAdSize(BannerAdSize.inline(context, widthDp, maxHeight))
    adView.setBannerAdEventListener(object : BannerAdEventListener {
        override fun onAdLoaded() {
            if (ru.bereza.chekovod.BuildConfig.DEBUG) Log.d(TAG, "baner loaded")
        }

        override fun onAdFailedToLoad(error: AdRequestError) {
            // Повторно не грузим: блок просто останется пустым до следующего входа.
            Log.w(TAG, "baner failed: ${error.code} ${error.description}")
            onError()
        }

        override fun onAdClicked() = Unit

        override fun onImpression(impressionData: ImpressionData?) = Unit
    })
    adView.loadAd(AdRequest.Builder(YandexAdsConfig.AD_UNIT_ID).build())
    return adView
}

/**
 * Инициализация SDK. По умолчанию SDK стартует сам, но явная инициализация
 * даёт понятный лог и позволяет показать пользователю согласие до запроса.
 */
object YandexAdsInitializer {
    private const val TAG = "ChekovodAds"

    fun init(context: Context) {
        if (YandexAdsConfig.AD_UNIT_ID.isBlank()) {
            Log.i(TAG, "Yandex ads off: ad unit is not configured")
            return
        }
        if (ru.bereza.chekovod.BuildConfig.DEBUG) YandexAds.enableLogging(true)
        YandexAds.initialize(
            context.applicationContext,
            InitializationListener {
                Log.i(TAG, "Yandex ads initialized")
            }
        )
    }
}

private const val TAG = "ChekovodAds"

/** Отступ снизу под баннер, если он когда-нибудь понадобится. */
@Suppress("unused")
private fun ViewGroup.bannerHeight(): Int = 0
