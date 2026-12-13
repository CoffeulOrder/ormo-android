package com.ormo.customer.monitoring

import io.sentry.Breadcrumb
import io.sentry.SentryBaseEvent
import io.sentry.SentryEvent
import io.sentry.protocol.SentryTransaction
import io.sentry.protocol.User

/**
 * Sentry 로 나가기 전에 개인정보를 지운다.
 *
 * - 요청 정보(본문·쿼리·헤더·쿠키)는 통째로 버린다.
 * - 사용자 정보는 SDK 가 붙이는 무작위 설치 ID 만 남긴다.
 * - 글자(오류 메시지·브레드크럼·태그·추가 값) 안의 이메일·토큰·URL 쿼리·주문 ID 는 가린다.
 *
 * 이름·닉네임은 모양으로 알아낼 수 없다 → 오류 메시지나 태그에 처음부터 넣지 않는다.
 */
object SentryScrubber {

    private val JSON_INPUT = Regex("""JSON input:.*""", RegexOption.DOT_MATCHES_ALL)
    private val URL_QUERY = Regex("""((?:https?|ormo)://[^\s?#"']*)[?#][^\s"']*""")
    private val PATH_QUERY = Regex("""(?<![\w:/])(/[\w\-./%]*)\?[^\s"']+""")
    private val BEARER = Regex("""(?i)bearer\s+[\w\-.~+/]+=*""")
    private val JWT = Regex("""eyJ[\w\-]+\.[\w\-]+\.[\w\-]*""")
    private val EMAIL = Regex("""[\w.+\-]+(?:@|%40)[\w\-]+(?:\.[\w\-]+)+""")
    private val ORDER_PATH = Regex("""(/(?:orders|payments)/)[^/\s?#"']*\d[^/\s?#"']*""")
    private val ORDER_FIELD = Regex("""(?i)(order_?id["']?\s*[=:]\s*["']?)[\w\-]+""")

    fun text(value: String): String = value
        // JSON 해석 오류 메시지에는 서버 응답 원문이 붙는다
        .replace(JSON_INPUT, "JSON input: [removed]")
        .replace(URL_QUERY, "$1")
        .replace(PATH_QUERY, "$1")
        .replace(BEARER, "Bearer [token]")
        .replace(JWT, "[token]")
        .replace(EMAIL, "[email]")
        .replace(ORDER_PATH, "$1[id]")
        .replace(ORDER_FIELD, "$1[id]")

    fun event(event: SentryEvent): SentryEvent {
        common(event)
        event.message?.let { m ->
            m.formatted = m.formatted?.let(::text)
            m.message = m.message?.let(::text)
            m.params = m.params?.map(::text)
        }
        event.exceptions?.forEach { e -> e.value = e.value?.let(::text) }
        return event
    }

    /**
     * 성능 트랜잭션. 이름과 구간 설명은 SDK 가 바꾸지 못하게 해 두었다
     * → 가려야 할 값이 들어 있으면 고치지 않고 통째로 버린다(null).
     */
    fun transaction(transaction: SentryTransaction): SentryTransaction? {
        val labels = listOfNotNull(transaction.transaction) + transaction.spans.mapNotNull { it.description }
        if (labels.any { text(it) != it }) return null
        common(transaction)
        transaction.spans.forEach { span -> span.data = span.data?.mapValues { value(it.value) } }
        return transaction
    }

    /** 오류 이벤트와 성능 트랜잭션에 함께 있는 값 */
    private fun common(event: SentryBaseEvent) {
        event.request = null
        event.user = event.user?.let { old -> User().apply { id = old.id } }
        event.breadcrumbs?.forEach { breadcrumb(it) }
        event.tags?.let { tags -> event.tags = tags.mapValues { text(it.value) } }
        event.extras?.let { extras -> event.extras = extras.mapValues { value(it.value) } }
    }

    fun breadcrumb(breadcrumb: Breadcrumb): Breadcrumb {
        breadcrumb.message = breadcrumb.message?.let(::text)
        breadcrumb.data.keys.toList().forEach { key ->
            breadcrumb.data[key]?.let { breadcrumb.setData(key, value(it)) }
        }
        return breadcrumb
    }

    /** 숫자·참거짓은 그대로, 그 밖의 값(글자·목록·객체)은 글자로 바꿔 가린다 */
    private fun value(raw: Any): Any = when (raw) {
        is Number, is Boolean -> raw
        else -> text(raw.toString())
    }
}
