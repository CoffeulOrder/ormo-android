package com.ormo.data.auth

import com.ormo.domain.rules.EmailRules
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BundledSchoolDirectoryTest {

    @Test
    fun `학생 메일과 교직원 메일을 모두 고를 수 있고 학생 메일이 기본이다`() = runTest {
        val domains = BundledSchoolDirectory().fetchEmailDomains()

        assertEquals(listOf("g.eulji.ac.kr", "eulji.ac.kr"), domains.domains)
        assertEquals("g.eulji.ac.kr", domains.default?.domain)
        assertTrue(domains.showsPicker)
        assertEquals(domains.schoolIdOf("g.eulji.ac.kr"), domains.schoolIdOf("eulji.ac.kr"))
    }

    @Test
    fun `붙여 넣은 이메일은 도메인이 정확히 같은 항목으로 나뉜다`() = runTest {
        val allowed = BundledSchoolDirectory().fetchEmailDomains().domains

        assertEquals(EmailRules.Parts("kim", "eulji.ac.kr"), EmailRules.splitPasted("kim@eulji.ac.kr", allowed))
        assertEquals(EmailRules.Parts("kim", "g.eulji.ac.kr"), EmailRules.splitPasted("kim@g.eulji.ac.kr", allowed))
        assertEquals(EmailRules.Parts("kim", null), EmailRules.splitPasted("kim@sub.eulji.ac.kr", allowed))
    }
}
