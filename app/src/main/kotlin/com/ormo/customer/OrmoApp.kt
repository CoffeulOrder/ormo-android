package com.ormo.customer

import android.app.Application
import com.ormo.customer.analytics.AnalyticsSdks
import com.ormo.customer.monitoring.SentryMonitoring

class OrmoApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.SENTRY_ENABLED) SentryMonitoring.start(this) // 가장 먼저: 뒤에서 나는 오류도 잡는다
        AnalyticsSdks.start(this) // 디버그 빌드만 (Clarity)
        container = AppContainer(this)
        container.push.start()
    }
}
