# 고객 Android 푸시 — FCM 등록 토큰 직접 발송 (BE와 합의, 12/4)

**결론:** 앱이 FCM 등록 토큰을 서버에 등록하고, 서버는 그 토큰으로 직접 발송합니다.

## 등록 (앱 → BE)
- `PUT /api/v1/devices/push-token`
  `{"pushToken":"<FCM 등록 토큰>","tokenType":"FCM","platform":"ANDROID","appType":"CUSTOMER"}`
- 로그인할 때와 토큰이 갱신될 때 같은 요청을 보냅니다.
- 로그아웃하면 앱이 토큰을 지웁니다. 이후 그 토큰으로 보내면 FCM이 `UNREGISTERED`를 돌려주니, 그때 비활성 처리를 부탁드립니다.

## 발송 (BE → FCM)
- **`data` 메시지만**(`notification` 필드 금지), 우선순위 high. 문구는 앱이 만듭니다. 값은 모두 문자열입니다.

| `type` | 보내는 때 | 키 |
|---|---|---|
| `READY` | 조리 완료 | `orderId`, `storeName`, `pickupNumber`, `deadline`(HH:mm) |
| `REJECTED` | 매장 거절 | `orderId`, `reason`(선택) |
| `CANCELED_BY_STORE` | 매장 취소 | `orderId`, `reason`(선택) |
| `REFUNDED` | 환불 완료 | `orderId`, `amount`(원) |

- `orderId`가 없으면 앱은 무시합니다. 알림을 누르면 해당 주문 상세가 열립니다.
- 알림 유효 시간(TTL) 제안: `READY` 30분, 나머지 하루. 기본값(4주)이면 폰이 꺼져 있다 켜질 때 오래된 알림이 옵니다.
- "주문 알림 끄기"는 앱이 걸러냅니다.
