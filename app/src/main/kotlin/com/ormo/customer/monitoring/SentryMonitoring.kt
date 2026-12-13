package com.ormo.customer.monitoring

import android.content.Context
import com.ormo.customer.BuildConfig
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid

/**
 * 오류·성능 모니터링 시작. DSN·환경·끄는 설정은 AndroidManifest.xml 에서 읽고, 여기서는 개인정보 필터와 성능 추적 비율을 정한다.
 * 필터가 빠진 채로 켜지지 않도록 매니페스트의 자동 시작(auto-init)은 꺼 둔다.
 */
object SentryMonitoring {
    /** 릴리스에서 성능을 기록하는 비율(20%). 문서에 정해진 값이 없어 둔 시작값이며 사용량을 보고 조정한다 */
    private const val RELEASE_TRACES_SAMPLE_RATE = 0.2

    fun start(context: Context) {
        SentryAndroid.init(context) { options ->
            // 필터에서 예외가 나면 SDK 는 그 이벤트를 보내지 않는다
            options.beforeSend = SentryOptions.BeforeSendCallback { event, _ -> SentryScrubber.event(event) }
            options.beforeSendTransaction = SentryOptions.BeforeSendTransactionCallback { tx, _ -> SentryScrubber.transaction(tx) }
            // 성능: 앱 시작·화면(Activity) 로딩·느린 프레임. API 호출 구간은 재지 않는다
            options.tracesSampleRate = if (BuildConfig.DEBUG) 1.0 else RELEASE_TRACES_SAMPLE_RATE
            // 네이티브 크래시는 beforeSend 를 거치지 않으므로 브레드크럼은 쌓일 때도 가린다
            options.beforeBreadcrumb = SentryOptions.BeforeBreadcrumbCallback { crumb, _ -> SentryScrubber.breadcrumb(crumb) }
        }
    }
}
