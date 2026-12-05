package com.ormo.customer.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.ormo.customer.OrmoApp
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * FCM 수신. 서버는 **data 메시지만** 보낸다 (notification 필드가 있으면 앱이 꺼져 있을 때 시스템이 대신 띄워 문구·이동을 제어할 수 없다).
 *
 * 이 함수는 백그라운드 스레드에서 불리고, 끝나면 앱이 곧 다시 잠들 수 있다. 계정 확인(서버 조회)이 끝나기 전에 끊기지 않도록
 * 여기서 끝날 때까지 기다린다 (FCM 이 주는 시간 안에서만 — 넘기면 알림을 띄우지 않는다).
 */
class OrmoMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val push = (application as OrmoApp).container.push
        runBlocking { withTimeoutOrNull(WAIT_MS) { push.onMessage(message.data) } }
    }

    override fun onNewToken(token: String) {
        (application as OrmoApp).container.push.onNewToken(token)
    }

    private companion object {
        const val WAIT_MS = 15_000L
    }
}
