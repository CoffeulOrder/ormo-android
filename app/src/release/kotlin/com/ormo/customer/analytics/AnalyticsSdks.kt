package com.ormo.customer.analytics

import android.app.Application
import android.content.Context

/** 릴리스: 정책 승인 전이라 분석 SDK 가 없다. 디버그 구현은 `src/debug` */
object AnalyticsSdks {
    fun create(@Suppress("UNUSED_PARAMETER") context: Context): Analytics = Analytics.NONE

    fun start(@Suppress("UNUSED_PARAMETER") app: Application) = Unit
}
