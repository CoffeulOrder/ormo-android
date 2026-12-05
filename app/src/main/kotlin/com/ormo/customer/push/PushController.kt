package com.ormo.customer.push

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.ormo.customer.BuildConfig
import com.ormo.core.Outcome
import com.ormo.data.auth.AuthStatus
import com.ormo.data.orders.OrderRepository
import com.ormo.data.push.PushTokenApi
import com.ormo.domain.orders.PushRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * 푸시 알림의 앱 쪽 흐름 (4.5.2) — **FCM 등록 토큰을 서버에 등록하고, 서버가 그 토큰으로 직접 보낸다** (BE 와 합의, 2026-12-04).
 *
 *  - 로그인 상태가 되면 FCM 토큰을 서버에 등록한다 ([PushTokenApi]). 토큰이 새로 나오면([onNewToken]) 다시 등록한다.
 *  - 로그아웃하면 토큰을 지운다 — 이전 계정의 알림이 이 폰에 계속 오지 않게. 지운 토큰으로 보내면 FCM 이 거절하므로 서버가 정리한다.
 *  - 푸시(data 메시지)가 오면 문구를 만들어 알림으로 띄운다 ([onMessage]).
 *
 * **Firebase 설정(`app/google-services.json`)이 없으면 아무것도 하지 않는다** — 설정 전에도 앱은 지금처럼 동작한다.
 */
class PushController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val status: StateFlow<AuthStatus>,
    private val api: PushTokenApi?,
    private val orders: OrderRepository,
    /** 화면 없이 푸시로 깨어났을 때 로그인 상태를 복구한다 (이미 복구됐으면 아무것도 하지 않는다) */
    private val restoreSession: suspend () -> Unit,
    /** 마이페이지의 "주문 알림" 설정 (기기에 저장된 값) */
    private val orderPushEnabled: () -> Boolean,
    private val log: ((String) -> Unit)? = null,
) {
    val configured: Boolean = BuildConfig.FCM_APP_ID.isNotBlank()
    private val prefs = context.getSharedPreferences("ormo_push", Context.MODE_PRIVATE)

    /** 앱 시작 때 한 번: Firebase 를 켜고, 로그인 상태가 될 때마다 토큰을 등록한다 */
    fun start() {
        if (!configured) return
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApplicationId(BuildConfig.FCM_APP_ID)
                    .setApiKey(BuildConfig.FCM_API_KEY)
                    .setProjectId(BuildConfig.FCM_PROJECT_ID)
                    .setGcmSenderId(BuildConfig.FCM_SENDER_ID)
                    .build(),
            )
        }
        PushNotifier.ensureChannel(context)
        scope.launch {
            status.collect {
                when (it) {
                    AuthStatus.SIGNED_IN -> registerCurrentToken()
                    AuthStatus.SIGNED_OUT -> forgetToken()
                    else -> Unit
                }
            }
        }
    }

    /** FCM 이 토큰을 새로 줬다 (앱 재설치·데이터 삭제·주기 갱신) */
    fun onNewToken(token: String) {
        if (!configured || status.value != AuthStatus.SIGNED_IN) return
        scope.launch { register(token) }
    }

    /**
     * 푸시가 왔다. 모르는 종류나 필수 값 없는 것은 무시한다 (구버전 앱 보호).
     * **띄우기 전에 지금 로그인한 계정의 주문인지 서버에 확인한다** — 계정을 바꾼 직후 이전 계정의 알림이 늦게 도착할 수 있다 (BE 요청).
     * 앱이 꺼져 있다가 푸시로 깨어난 경우에는 먼저 로그인 상태를 복구한다. 확인하지 못하면(다른 계정·로그아웃·오프라인) 띄우지 않는다.
     */
    suspend fun onMessage(data: Map<String, String>) {
        val message = PushRules.parse(data) ?: return
        // 실시간 현황(진행 중 알림)은 아직 앱에 없다 → liveEnabled=false: 음료 준비 푸시를 항상 띄운다 (끄면 알릴 길이 없어진다)
        if (!PushRules.shouldDisplay(message.type, orderPushEnabled(), liveEnabled = false)) return
        restoreSession()
        if (status.value != AuthStatus.SIGNED_IN) {
            log?.invoke("푸시 무시: 로그인 상태가 아님")
            return
        }
        when (orders.load(message.link.orderId)) {
            is Outcome.Ok -> {
                val shown = PushNotifier.show(context, message)
                log?.invoke("푸시 type=${message.type} order=${message.link.orderId} 표시=$shown")
            }
            is Outcome.Fail -> log?.invoke("푸시 무시: 현재 계정의 주문임을 확인하지 못함 (order=${message.link.orderId})")
        }
    }

    private suspend fun registerCurrentToken() {
        val token = try {
            currentToken()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log?.invoke("FCM 토큰을 받지 못함: $e")
            null
        } ?: return
        register(token)
    }

    private suspend fun register(token: String) {
        val target = api ?: return
        try {
            target.register(token)
            prefs.edit().putBoolean(KEY_REGISTERED, true).apply()
            log?.invoke("푸시 토큰 등록 완료")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 앱 동작에는 영향 없이, 다음 로그인 상태(앱 실행)나 토큰 갱신 때 다시 보낸다
            log?.invoke("푸시 토큰 등록 실패: $e")
        }
    }

    /** 로그아웃: 서버에 등록해 둔 적이 있을 때만 토큰을 지운다 (등록한 적 없으면 할 일이 없다) */
    private fun forgetToken() {
        if (!prefs.getBoolean(KEY_REGISTERED, false)) return
        prefs.edit().clear().apply()
        FirebaseMessaging.getInstance().deleteToken().addOnCompleteListener { task ->
            log?.invoke(if (task.isSuccessful) "푸시 토큰을 지움" else "푸시 토큰 삭제 실패: ${task.exception}")
        }
    }

    private suspend fun currentToken(): String? = suspendCancellableCoroutine { cont ->
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (cont.isActive) cont.resume(if (task.isSuccessful) task.result else null)
        }
    }

    private companion object {
        const val KEY_REGISTERED = "registered"
    }
}
