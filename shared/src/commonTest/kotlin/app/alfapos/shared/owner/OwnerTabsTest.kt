package app.alfapos.shared.owner

import app.alfapos.shared.owner.ui.OwnerTab
import kotlin.test.Test
import kotlin.test.assertEquals

class OwnerTabsTest {
    private fun visible(owner: Owner) = OwnerTab.entries.filter { owner.allows(it.scopes) }

    @Test
    fun admin_sees_every_tab() {
        assertEquals(OwnerTab.entries, visible(Owner(1, "Sahib", "admin", emptySet(), "Kafe")))
    }

    @Test
    fun manager_sees_only_tabs_of_his_scopes() {
        val manager = Owner(2, "Menecer", "user", setOf("REPORTS", "INVENTORY"), "Kafe")
        assertEquals(listOf(OwnerTab.Reports, OwnerTab.Stock, OwnerTab.Returns), visible(manager))
    }
}
