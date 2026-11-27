package app.alfapos.shared

import kotlin.test.Test
import kotlin.test.assertTrue

class PlatformTest {
    @Test
    fun platform_name_is_known() {
        assertTrue(platformName() in setOf("android", "ios"))
    }
}
