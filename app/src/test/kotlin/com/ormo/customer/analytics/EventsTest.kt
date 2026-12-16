package com.ormo.customer.analytics

import com.ormo.customer.CartHolder
import com.ormo.domain.model.MenuItem
import com.ormo.domain.payment.PaymentPhase
import com.ormo.domain.payment.PaymentState
import com.ormo.domain.payment.PlacedOrder
import com.ormo.domain.payment.PrepareError
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EventsTest {

    private val latte = MenuItem(id = "m1", name = "라테", desc = "", price = 3000, category = "coffee")
    private val order = PlacedOrder(orderId = "48213", amount = 6000, fingerprint = "f")
    private fun state(phase: PaymentPhase) = PaymentState(phase = phase, order = order, key = "k")

    @Test
    fun `화면 이름에는 라우트 인자가 들어가지 않고 경유 화면은 뺀다`() {
        assertEquals("order", Events.screenView("order/{orderId}")?.params?.get("screen_name"))
        assertNull(Events.screenView("entry"))
        assertNull(Events.screenView("catalog"))
    }

    @Test
    fun `담기에 성공한 만큼만 add_to_cart 를 보낸다`() {
        val logged = mutableListOf<AnalyticsEvent>()
        val cart = CartHolder { logged += it }

        cart.add("s1", latte, emptyList(), 2)
        cart.add("s1", latte, emptyList(), 100) // 한도 초과: 담기지 않는다

        val event = logged.single()
        assertEquals("add_to_cart", event.name)
        assertEquals(6000, event.params["value"])
        assertEquals(2, (event.params["items"] as List<*>).filterIsInstance<Map<*, *>>().single()["quantity"])
    }

    @Test
    fun `결제 성공은 한 번만 purchase 이고 주문 ID 가 없다`() {
        val event = Events.payment(state(PaymentPhase.Confirming()), state(PaymentPhase.Succeeded), "s1", emptyList())!!

        assertEquals("purchase", event.name)
        assertEquals(6000, event.params["value"])
        assertEquals(false, event.toString().contains("48213"))
        // 같은 결제 키면 같은 transaction_id, 키 원문은 나가지 않는다
        val id = event.params["transaction_id"] as String
        assertEquals(32, id.length)
        val again = Events.payment(state(PaymentPhase.Confirming()), state(PaymentPhase.Succeeded), null, emptyList())!!
        assertEquals(id, again.params["transaction_id"])
        assertNull(Events.payment(state(PaymentPhase.Succeeded), state(PaymentPhase.Succeeded), "s1", emptyList()))
    }

    @Test
    fun `결제 실패와 결제 전 차단을 구분한다`() {
        val failed = Events.payment(state(PaymentPhase.Confirming()), state(PaymentPhase.Failed("PG_01")), "s1", emptyList())!!
        assertEquals("payment_fail", failed.name)
        assertEquals("PG_01", failed.params["reason"])

        val idle = PaymentState()
        val blocked = Events.payment(state(PaymentPhase.Preparing), idle.copy(prepareError = PrepareError.ALL_SOLD_OUT), "s1", emptyList())!!
        assertEquals("checkout_blocked", blocked.name)
        assertEquals("all_sold_out", blocked.params["reason"])
    }

    @Test
    fun `확인이 늦어 다시 묻는 것은 이벤트가 아니다`() {
        assertNull(Events.payment(state(PaymentPhase.Confirming()), state(PaymentPhase.Confirming(checkFailed = true)), "s1", emptyList()))
    }
}
