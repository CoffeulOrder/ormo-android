package com.ormo.customer.analytics

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.util.Log
import com.google.firebase.analytics.FirebaseAnalytics
import com.microsoft.clarity.Clarity
import com.microsoft.clarity.ClarityConfig
import com.microsoft.clarity.models.LogLevel
import com.ormo.customer.BuildConfig
import com.ormo.customer.MainActivity

/**
 * **디버그 빌드 전용** 분석 SDK(GA4·Clarity). 정책 승인 전이라 릴리스에는 SDK 를 넣지 않는다
 * (`src/release` 에 같은 이름의 아무것도 하지 않는 구현이 있다).
 */
object AnalyticsSdks {

    /** 이벤트를 logcat(태그 ORMO_EVENT)에 남기고, Firebase 설정이 있으면 GA4 로 보낸다 */
    fun create(context: Context): Analytics {
        val firebase = if (BuildConfig.FCM_APP_ID.isBlank()) null else FirebaseAnalytics.getInstance(context)
        return Analytics { event ->
            Log.d("ORMO_EVENT", "${event.name} ${event.params}")
            firebase?.logEvent(event.name, bundle(event.params))
            if (event.name == "screen_view") Clarity.setCurrentScreenName(event.params["screen_name"] as? String)
        }
    }

    /**
     * Clarity(화면 녹화)를 켠다. 개인정보가 화면에 많아 **기본을 가림**으로 둔다:
     * 메인 화면은 통째로 가리고, 결제창처럼 앱의 다른 화면이 뜨면 녹화를 멈춘다.
     * 대시보드의 Masking 도 Strict 로 둔다(대화상자·시트는 별도 창이라 여기서 가려지지 않는다).
     */
    fun start(app: Application) {
        val projectId = BuildConfig.CLARITY_PROJECT_ID
        if (projectId.isBlank()) return
        Clarity.initialize(app, ClarityConfig(projectId).apply { logLevel = LogLevel.Info })
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (activity !is MainActivity) Clarity.pause()
            }

            override fun onActivityResumed(activity: Activity) {
                if (activity is MainActivity) {
                    Clarity.maskView(activity.window.decorView)
                    Clarity.resume()
                } else {
                    Clarity.pause()
                }
            }

            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** GA4 형식: 숫자는 long/double, `items` 는 Bundle 배열, 글자는 100자까지 */
    private fun bundle(params: Map<*, *>): Bundle = Bundle().apply {
        params.forEach { (rawKey, value) ->
            val key = rawKey as String
            when (value) {
                is Int -> putLong(key, value.toLong())
                is Long -> putLong(key, value)
                is Double -> putDouble(key, value)
                is List<*> -> putParcelableArray(key, value.map { bundle(it as Map<*, *>) }.toTypedArray())
                else -> putString(key, value.toString().take(100))
            }
        }
    }
}
