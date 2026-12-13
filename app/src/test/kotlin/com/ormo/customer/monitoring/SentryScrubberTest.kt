package com.ormo.customer.monitoring

import io.sentry.Breadcrumb
import io.sentry.SentryEvent
import io.sentry.protocol.Message
import io.sentry.protocol.Request
import io.sentry.protocol.SentryException
import io.sentry.protocol.SentryId
import io.sentry.protocol.SentrySpan
import io.sentry.protocol.SentryTransaction
import io.sentry.protocol.TransactionInfo
import io.sentry.SpanId
import io.sentry.protocol.User
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SentryScrubberTest {

    private fun scrub(value: String) = SentryScrubber.text(value)

    @Test
    fun `이메일과 토큰을 가린다`() {
        assertEquals("login failed for [email]", scrub("login failed for hong.gd+1@univ.ac.kr"))
        assertEquals("Authorization: Bearer [token]", scrub("Authorization: Bearer abc.DEF-123_="))
        assertEquals("token=[token] expired", scrub("token=eyJhbGciOi.eyJzdWIiOi.c2ln expired"))
    }

    @Test
    fun `URL 쿼리를 지운다`() {
        assertEquals("GET https://api.orso.it.kr/api/v1/menus failed", scrub("GET https://api.orso.it.kr/api/v1/menus?school=3&q=abc failed"))
        assertEquals("-> GET /schools/search", scrub("-> GET /schools/search?keyword=hong"))
    }

    @Test
    fun `주문 ID 를 가린다`() {
        assertEquals("GET /api/v1/orders/[id]/status", scrub("GET /api/v1/orders/48213/status"))
        assertEquals("orderId=[id], status=READY", scrub("orderId=ord-12, status=READY"))
        assertEquals("""{"orderId":"[id]"}""", scrub("""{"orderId":"48213"}"""))
    }

    @Test
    fun `JSON 해석 오류에 붙은 응답 원문을 지운다`() {
        assertEquals(
            "Unexpected JSON token at offset 1\nJSON input: [removed]",
            scrub("Unexpected JSON token at offset 1\nJSON input: {\"nickname\":\"길동\",\n\"pickupNo\":12}"),
        )
    }

    @Test
    fun `개인정보가 없는 글자는 그대로 둔다`() {
        val plain = "HTTP 409 ORDER_IN_PROGRESS at com.ormo.customer.MainActivity"
        assertEquals(plain, scrub(plain))
    }

    @Test
    fun `이벤트의 요청·사용자·메시지·브레드크럼을 정리한다`() {
        val event = SentryEvent().apply {
            request = Request().apply { url = "https://api.orso.it.kr/x?a=1"; data = "password" }
            user = User().apply { id = "install-id"; email = "a@b.com"; ipAddress = "1.2.3.4"; username = "길동" }
            message = Message().apply { formatted = "mail a@b.com" }
            exceptions = listOf(SentryException().apply { value = "no user a@b.com" })
            addBreadcrumb(Breadcrumb("open /orders/1234").apply { setData("url", "https://x.kr/p?t=1"); setData("code", 200) })
            setTag("who", "a@b.com")
            setExtra("list", listOf("a@b.com"))
        }

        val out = SentryScrubber.event(event)

        assertNull(out.request)
        assertEquals("install-id", out.user?.id)
        assertNull(out.user?.email)
        assertNull(out.user?.ipAddress)
        assertNull(out.user?.username)
        assertEquals("mail [email]", out.message?.formatted)
        assertEquals("no user [email]", out.exceptions?.single()?.value)
        val crumb = out.breadcrumbs!!.single()
        assertEquals("open /orders/[id]", crumb.message)
        assertEquals("https://x.kr/p", crumb.data["url"])
        assertEquals(200, crumb.data["code"])
        assertEquals("[email]", out.getTag("who"))
        assertEquals("[[email]]", out.getExtra("list"))
    }

    private fun transaction(name: String, description: String) = SentryTransaction(
        name,
        1.0,
        2.0,
        listOf(SentrySpan(1.0, 2.0, SentryId(), SpanId(), null, "activity.load", description, null, "auto", emptyMap(), emptyMap(), mapOf("note" to "a@b.com"))),
        emptyMap(),
        TransactionInfo("component"),
    )

    @Test
    fun `성능 트랜잭션은 사용자 정보와 구간 값을 정리한다`() {
        val tx = transaction("MainActivity", "MainActivity.onCreate").apply {
            user = User().apply { id = "install-id"; email = "a@b.com" }
        }

        val out = assertNotNull(SentryScrubber.transaction(tx))

        assertEquals("install-id", out.user?.id)
        assertNull(out.user?.email)
        assertEquals("[email]", out.spans.single().data?.get("note"))
    }

    @Test
    fun `이름이나 구간 설명에 가릴 값이 있는 트랜잭션은 버린다`() {
        assertNull(SentryScrubber.transaction(transaction("/orders/48213", "MainActivity.onCreate")))
        assertNull(SentryScrubber.transaction(transaction("MainActivity", "GET https://x.kr/p?token=1")))
    }
}
