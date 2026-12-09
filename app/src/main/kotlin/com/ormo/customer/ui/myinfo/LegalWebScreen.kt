package com.ormo.customer.ui.myinfo

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ormo.customer.ui.components.ButtonKind
import com.ormo.customer.ui.components.ButtonSize
import com.ormo.customer.ui.components.OrmoButton
import com.ormo.customer.ui.components.OrmoTopNav
import com.ormo.customer.ui.theme.Ormo
import com.ormo.customer.ui.theme.OrmoType
import com.ormo.customer.ui.theme.Space

/**
 * 앱 안에서 여는 약관 웹 페이지 (운영 중인 웹, 앱 전용 주소). [key] 는 화면 이동 때 쓰는 이름.
 * [listed] 가 false 면 '약관·정책' 목록에는 넣지 않는다.
 */
enum class LegalPage(val key: String, val title: String, val url: String, val listed: Boolean = true) {
    TERMS("terms", "서비스 이용약관", "https://ormo.orso.it.kr/terms-inapp"),
    PRIVACY("privacy", "개인정보 처리방침", "https://ormo.orso.it.kr/privacy-policy-inapp"),

    // 별도의 위치 약관 페이지가 없어 개인정보 처리방침 '제7조 (위치정보의 처리)' 위치로 바로 연다
    LOCATION("location", "위치정보 이용 안내", "https://ormo.orso.it.kr/privacy-policy-inapp#s7", listed = false),

    // 이용약관 '제14조 (고객센터와 분쟁의 해결)' 위치로 바로 연다
    CONTACT("contact", "고객센터", "https://ormo.orso.it.kr/terms-inapp#s19", listed = false),
    ;

    companion object {
        fun fromKey(key: String?): LegalPage? = entries.firstOrNull { it.key == key }
    }
}

private const val LEGAL_HOST = "ormo.orso.it.kr"

/**
 * 약관·개인정보 처리방침 (디자인 5.1.3 / 0.2.5): 앱 안에서 웹 페이지를 보여준다.
 * 같은 사이트 안의 이동은 이 화면에서, 다른 사이트 링크는 브라우저로 연다. 불러오지 못하면 [다시 시도] 를 보여준다.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LegalWebScreen(page: LegalPage, onBack: () -> Unit) {
    val c = Ormo.colors
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    // 웹 안에서 앞 페이지가 있으면 거기로, 없으면 화면을 닫는다
    BackHandler {
        val w = webView
        if (w != null && w.canGoBack()) w.goBack() else onBack()
    }

    Column(Modifier.fillMaxSize().background(c.bgDefault)) {
        OrmoTopNav(title = page.title, onBack = onBack)
        Box(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                loading = true
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                loading = false
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (request.isForMainFrame) failed = true
                            }

                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val uri = request.url
                                if (uri.scheme == "https" && uri.host == LEGAL_HOST) return false
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                return true
                            }
                        }
                        loadUrl(page.url)
                        webView = this
                    }
                },
                update = { w ->
                    // [다시 시도] 를 누르면 처음부터 다시 불러온다
                    if (w.tag != reloadTick) {
                        w.tag = reloadTick
                        if (reloadTick > 0) w.loadUrl(page.url)
                    }
                },
                onRelease = { w ->
                    w.stopLoading()
                    w.destroy()
                    webView = null
                },
            )
            if (loading && !failed) CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.textTertiary)
            if (failed) {
                Column(
                    Modifier.fillMaxSize().background(c.bgDefault).padding(Space.pageMargin),
                    verticalArrangement = Arrangement.spacedBy(Space.s16, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("페이지를 불러오지 못했어요\n인터넷 연결을 확인해주세요", style = OrmoType.bodyMdRegular, color = c.textSecondary, textAlign = TextAlign.Center)
                    OrmoButton("다시 시도", { failed = false; loading = true; reloadTick++ }, Modifier, size = ButtonSize.Result, kind = ButtonKind.WeakNeutral)
                }
            }
        }
    }
}
