package com.ormo.customer.session

import android.content.Context
import com.ormo.data.profile.NotificationSettingsApi
import com.ormo.domain.profile.NotificationSettings

/**
 * 알림 설정(5.5.1)을 **기기에 저장**한다. 서버에 설정 API 가 없어서(BE 와 합의: 앱이 걸러낸다) 앱을 완전히 종료해도 유지되도록 계정별로 둔다.
 * 푸시가 앱이 꺼진 채로 도착해도 읽을 수 있게 동기로 읽는 [current] 를 따로 둔다.
 */
class PrefsNotificationSettings(context: Context, private val accountKey: () -> String) : NotificationSettingsApi {
    private val prefs = context.getSharedPreferences("ormo_notification_settings", Context.MODE_PRIVATE)

    override suspend fun fetch(): NotificationSettings = current()

    override suspend fun save(settings: NotificationSettings) {
        val key = accountKey()
        prefs.edit()
            .putBoolean("$key.orderPush", settings.orderPush)
            .putBoolean("$key.live", settings.live)
            .apply()
    }

    /** 저장된 값. 저장한 적이 없으면 기본값(둘 다 켜짐) */
    fun current(): NotificationSettings {
        val key = accountKey()
        val default = NotificationSettings()
        return NotificationSettings(
            orderPush = prefs.getBoolean("$key.orderPush", default.orderPush),
            live = prefs.getBoolean("$key.live", default.live),
        )
    }

    /** 탈퇴 때: 그 계정의 설정을 지운다 */
    fun clear(key: String) {
        prefs.edit().remove("$key.orderPush").remove("$key.live").apply()
    }
}
