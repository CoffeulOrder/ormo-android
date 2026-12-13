package com.ormo.customer.monitoring

import android.content.Context
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid

/**
 * 오류 모니터링 시작. DSN·환경·끄는 설정은 AndroidManifest.xml 에서 읽고, 여기서는 개인정보 필터만 붙인다.
 * 필터가 빠진 채로 켜지지 않도록 매니페스트의 자동 시작(auto-init)은 꺼 둔다.
 */
object SentryMonitoring {
    fun start(context: Context) {
        SentryAndroid.init(context) { options ->
            // 필터에서 예외가 나면 SDK 는 그 이벤트를 보내지 않는다
            options.beforeSend = SentryOptions.BeforeSendCallback { event, _ -> SentryScrubber.event(event) }
            // 네이티브 크래시는 beforeSend 를 거치지 않으므로 브레드크럼은 쌓일 때도 가린다
            options.beforeBreadcrumb = SentryOptions.BeforeBreadcrumbCallback { crumb, _ -> SentryScrubber.breadcrumb(crumb) }
        }
    }
}
