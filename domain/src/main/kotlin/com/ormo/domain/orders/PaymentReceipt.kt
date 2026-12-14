package com.ormo.domain.orders

import java.time.Instant

/**
 * 승인된 결제 정보 (`GET /orders/{id}/receipt` 의 `payment`). 주문 상세(MS-18)에는 결제 정보가 없어 따로 받아 [Order.withPayment] 로 합친다.
 * 값이 없는 칸은 null — 간편결제는 보통 카드 번호·할부·승인 번호가 없다.
 */
data class PaymentReceipt(
    val method: String? = null,
    val cardMasked: String? = null,
    /** 0 은 일시불, null 은 기록 없음 */
    val installmentMonths: Int? = null,
    val approvalNumber: String? = null,
    val approvedAt: Instant? = null,
)

/** 결제 수단 이름. 주문서의 선택지와 주문 상세·영수증이 **같은 이름**을 쓰도록 여기서만 정한다. */
object PaymentLabels {
    const val CARD = "신용·체크카드"
    const val NAVER_PAY = "네이버페이"
    const val KAKAO_PAY = "카카오페이"
    const val SAMSUNG_PAY = "삼성페이"
    const val TOSS_PAY = "토스페이"
    const val EASY_PAY = "간편결제"

    /** 결제 정보 칸에 값이 없을 때 */
    const val NONE = "-"

    /**
     * 서버에 저장된 PG 코드로 이름을 정한다. 간편결제사 코드가 있으면 카드 코드보다 우선
     * (간편결제 안에서 카드로 냈어도 고객이 고른 것은 간편결제다). 모르는 코드면 서버가 준 이름([serverName]) 그대로.
     */
    fun method(methodCode: String?, easyPayProvider: String?, serverName: String?): String? = when {
        easyPayProvider != null -> when (easyPayProvider) {
            "KAKAOPAY" -> KAKAO_PAY
            "NAVERPAY" -> NAVER_PAY
            "SAMSUNGPAY" -> SAMSUNG_PAY
            "TOSSPAY" -> TOSS_PAY
            else -> EASY_PAY
        }
        methodCode == "PaymentMethodEasyPay" || methodCode == "EASY_PAY" -> EASY_PAY
        methodCode == "PaymentMethodCard" || methodCode == "CARD" -> CARD
        else -> serverName
    }

    fun installment(months: Int?): String = when {
        months == null -> NONE
        months == 0 -> "일시불"
        else -> "${months}개월"
    }
}
