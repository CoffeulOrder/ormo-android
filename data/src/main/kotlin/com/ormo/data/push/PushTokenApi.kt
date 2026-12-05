package com.ormo.data.push

import com.ormo.data.remote.ApiClient
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 푸시 토큰 등록 (TW-1). BE 와 합의한 계약 (2026-12-04):
 *
 *   PUT /devices/push-token  { pushToken:"<FCM 등록 토큰>", tokenType:"FCM", platform:"ANDROID", appType:"CUSTOMER" }
 *
 * 로그인할 때와 토큰이 갱신될 때 같은 요청을 보낸다. 실패는 예외로 던진다 — 호출한 쪽이 삼키고 다음 기회에 다시 보낸다.
 */
interface PushTokenApi {
    suspend fun register(token: String)
}

class RemotePushTokenApi(private val client: ApiClient) : PushTokenApi {
    override suspend fun register(token: String) {
        client.put(
            "/devices/push-token",
            buildJsonObject {
                put("pushToken", token)
                put("tokenType", "FCM")
                put("platform", "ANDROID")
                put("appType", "CUSTOMER")
            },
        )
    }
}
