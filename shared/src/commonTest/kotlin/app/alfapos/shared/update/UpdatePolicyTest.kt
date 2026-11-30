package app.alfapos.shared.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Avtomatik yeniləmə yoxlamasının qərarları: 1 saat, təkrar yükləmə yoxdur, "Sonra"dan sonra sual qayıdır. */
class UpdatePolicyTest {
    private val minute = 60_000L

    @Test
    fun first_check_is_due_immediately() {
        assertTrue(UpdatePolicy.due(null, 5 * minute))
        assertEquals(0, UpdatePolicy.waitMs(null, 5 * minute))
    }

    @Test
    fun not_due_at_59_minutes_but_due_at_60() {
        assertFalse(UpdatePolicy.due(1000, 1000 + 59 * minute))
        assertTrue(UpdatePolicy.due(1000, 1000 + 60 * minute))
        assertEquals(minute, UpdatePolicy.waitMs(1000, 1000 + 59 * minute))
        assertEquals(0, UpdatePolicy.waitMs(1000, 1000 + 61 * minute))
    }

    @Test
    fun nothing_offered_does_nothing() {
        assertEquals(UpdatePolicy.Action.Nothing, UpdatePolicy.decide(null, null))
        assertEquals(UpdatePolicy.Action.Nothing, UpdatePolicy.decide(null, "1.1.0"))
    }

    @Test
    fun new_version_is_downloaded_and_newer_replaces_downloaded() {
        assertEquals(UpdatePolicy.Action.Download, UpdatePolicy.decide("1.1.0", null))
        assertEquals(UpdatePolicy.Action.Download, UpdatePolicy.decide("1.2.0", "1.1.0"))
    }

    @Test
    fun same_version_is_not_downloaded_again_but_question_returns_after_later() {
        assertEquals(UpdatePolicy.Action.Ask, UpdatePolicy.decide("1.1.0", "1.1.0"))
    }
}
