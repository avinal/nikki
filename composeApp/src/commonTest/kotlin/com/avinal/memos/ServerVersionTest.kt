package com.avinal.memos

import com.avinal.memos.domain.ServerVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerVersionTest {

    @Test fun minimumIsSupported() = assertTrue(ServerVersion.isSupported("26.10.0"))
    @Test fun newerIsSupported() = assertTrue(ServerVersion.isSupported("26.11.3"))
    @Test fun majorBumpIsSupported() = assertTrue(ServerVersion.isSupported("27.1.0"))
    @Test fun olderPatchIsRejected() = assertFalse(ServerVersion.isSupported("26.9.9"))
    @Test fun oldMajorIsRejected() = assertFalse(ServerVersion.isSupported("0.31.0"))
    @Test fun emptyIsRejected() = assertFalse(ServerVersion.isSupported(""))
    @Test fun vPrefixIsIgnored() = assertTrue(ServerVersion.isSupported("v26.10.0"))

    @Test fun numericNotLexicalComparison() {
        // "26.9.0" must be less than "26.10.0" even though "9" > "1" lexically.
        assertTrue(ServerVersion.compare("26.9.0", "26.10.0") < 0)
        assertTrue(ServerVersion.compare("26.10.0", "26.9.0") > 0)
    }

    @Test fun missingComponentsTreatedAsZero() {
        assertEquals(0, ServerVersion.compare("26.10", "26.10.0"))
        assertTrue(ServerVersion.compare("26.10.1", "26.10") > 0)
    }

    @Test fun equalVersionsCompareZero() {
        assertEquals(0, ServerVersion.compare("26.11.3", "26.11.3"))
    }
}
