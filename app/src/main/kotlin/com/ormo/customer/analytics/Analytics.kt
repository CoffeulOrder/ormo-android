package com.ormo.customer.analytics

import com.ormo.domain.payment.PaymentPhase
import com.ormo.domain.payment.PaymentState
import com.ormo.domain.payment.PrepareError
import com.ormo.domain.rules.CartLine
import com.ormo.domain.rules.OptionRules
import java.security.MessageDigest

/**
 * 분석 이벤트(GA4 P0). SDK 는 **디버그 빌드에만** 있다(`src/debug` 의 AnalyticsSdks).
 * 릴리스는 [NONE] 이라 아무것도 하지 않는다. 정책 승인 뒤 릴리스에 SDK 를 넣는다.
 *
 * TODO(02 이벤트 트래킹 명세): 화면 이름·파라미터·보내는 시점은 명세를 받기 전의 가정이다.
 *
 * 이름·이메일·닉네임·픽업 번호·토큰·주문 ID 는 어떤 이벤트에도 넣지 않는다.
 * purchase 의 transaction_id 는 앱이 결제마다 만드는 무작위 키의 해시다 (주문 ID 가 아니다).
 */
fun interface Analytics {
    fun log(event: AnalyticsEvent)

    companion object {
        val NONE = Analytics {}
    }
}

data class AnalyticsEvent(val name: String, val params: Map<String, Any> = emptyMap())

object Events {
    private const val CURRENCY = "KRW"

    /** 화면이 아닌 경유지·개발용 화면 */
    private val NOT_SCREENS = setOf("entry", "catalog")

    /** 내비게이션 라우트 패턴("order/{orderId}") → 화면 이름("order"). 인자 값(주문·매장 번호)은 들어가지 않는다 */
    fun screenView(route: String): AnalyticsEvent? {
        val name = route.substringBefore('/')
        return if (name in NOT_SCREENS) null else AnalyticsEvent("screen_view", mapOf("screen_name" to name))
    }

    fun storeSelect(storeId: String) = AnalyticsEvent("store_select", mapOf("store_id" to storeId))

    fun viewItem(storeId: String, line: CartLine) = commerce("view_item", storeId, listOf(line))

    fun addToCart(storeId: String, lines: List<CartLine>) = commerce("add_to_cart", storeId, lines)

    fun viewCart(storeId: String?, lines: List<CartLine>) = commerce("view_cart", storeId, lines)

    fun beginCheckout(storeId: String?, lines: List<CartLine>) = commerce("begin_checkout", storeId, lines)

    fun addPaymentInfo(storeId: String?, lines: List<CartLine>, paymentType: String) =
        commerce("add_payment_info", storeId, lines).let { it.copy(params = it.params + ("payment_type" to paymentType)) }

    /**
     * 결제 상태가 [before] 에서 [after] 로 바뀔 때 보낼 이벤트. 화면이 아니라 상태를 보므로
     * 앱을 다시 켠 뒤 이어서 확인한 결제도 잡힌다 (그때는 장바구니가 비어 있어 [lines] 없이 금액만 보낸다).
     */
    fun payment(before: PaymentState, after: PaymentState, storeId: String?, lines: List<CartLine>): AnalyticsEvent? {
        val error = after.prepareError
        if (error != null && error != before.prepareError) return blocked(storeId, error.reason())

        val phase = after.phase
        if (phase::class == before.phase::class) return null
        return when (phase) {
            PaymentPhase.Succeeded -> {
                val value = after.order?.amount ?: return null
                val id = after.key?.let { mapOf("transaction_id" to hash(it)) }.orEmpty()
                commerce("purchase", storeId, lines).let { it.copy(params = it.params + ("value" to value) + id) }
            }
            is PaymentPhase.Failed -> failed(storeId, phase.code ?: "unknown")
            PaymentPhase.Exhausted -> failed(storeId, "retry_exhausted")
            PaymentPhase.Expired -> failed(storeId, "expired")
            is PaymentPhase.Blocked -> blocked(storeId, "store_" + phase.status::class.simpleName.orEmpty().lowercase())
            else -> null
        }
    }

    /** 같은 결제면 앱을 다시 켜도 같은 값이 되어 GA4 가 중복을 걸러낼 수 있다 */
    private fun hash(key: String): String =
        MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private fun PrepareError.reason() = name.lowercase()

    private fun blocked(storeId: String?, reason: String) = AnalyticsEvent("checkout_blocked", store(storeId) + ("reason" to reason))

    private fun failed(storeId: String?, reason: String) = AnalyticsEvent("payment_fail", store(storeId) + ("reason" to reason))

    private fun store(storeId: String?): Map<String, Any> = if (storeId == null) emptyMap() else mapOf("store_id" to storeId)

    /** GA4 전자상거래 형식. 줄이 없으면 items·value 를 빼고 보낸다 */
    private fun commerce(name: String, storeId: String?, lines: List<CartLine>): AnalyticsEvent {
        val params = store(storeId).toMutableMap()
        params["currency"] = CURRENCY
        if (lines.isNotEmpty()) {
            params["value"] = lines.sumOf { it.qty * OptionRules.unitPrice(it.item, it.choiceIds) }
            params["items"] = lines.map {
                mapOf(
                    "item_id" to it.item.id,
                    "item_name" to it.item.name,
                    "item_category" to it.item.category,
                    "price" to OptionRules.unitPrice(it.item, it.choiceIds),
                    "quantity" to it.qty,
                )
            }
        }
        return AnalyticsEvent(name, params)
    }
}
