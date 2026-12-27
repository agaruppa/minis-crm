package io.github.agaruppa.miniscrm

import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.miniscrm.data.CrmConfig
import io.github.agaruppa.miniscrm.data.CrmSettingsStore
import io.github.agaruppa.miniscrm.ui.MainTab
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TabOrderTest {

    @Test
    fun resolveEffectiveTabOrderPlacesPinnedFirstInUserOrder() {
        val result = CrmConfig.resolveEffectiveTabOrder(
            order = listOf("MORE", "OBJECTS", "REPORTS", "BOARD", "CLIENTS"),
            pinned = listOf("CLIENTS", "REPORTS"),
        )
        assertEquals(
            listOf("CLIENTS", "REPORTS", "MORE", "OBJECTS", "BOARD"),
            result,
        )
    }

    @Test
    fun resolveEffectiveTabOrderFiltersUnknownAndDuplicatesAndAppendsMissing() {
        val result = CrmConfig.resolveEffectiveTabOrder(
            order = listOf("UNKNOWN", "BOARD", "BOARD", "CLIENTS"),
            pinned = listOf("REPORTS", "BAD_KEY", "REPORTS"),
        )
        assertEquals(
            listOf("REPORTS", "BOARD", "CLIENTS", "OBJECTS", "MORE"),
            result,
        )
    }

    @Test
    fun mainTabHelpersMatchConfigResolution() {
        val ordered = MainTab.resolveOrder(
            orderKeys = listOf("REPORTS", "CLIENTS", "OBJECTS", "BOARD", "MORE"),
            pinnedKeys = listOf("CLIENTS", "OBJECTS"),
        )
        assertEquals(
            listOf(MainTab.CLIENTS, MainTab.OBJECTS, MainTab.REPORTS, MainTab.BOARD, MainTab.MORE),
            ordered,
        )
        assertEquals(
            listOf(MainTab.CLIENTS, MainTab.OBJECTS),
            MainTab.resolvePinned(listOf("CLIENTS", "INVALID", "OBJECTS")),
        )
    }

    @Test
    fun settingsStorePersistsAndResetsTabLayout() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = CrmSettingsStore(ctx)

        store.setTabLayout(
            order = listOf("REPORTS", "OBJECTS", "BOARD", "MORE", "CLIENTS"),
            pinned = listOf("CLIENTS", "BOARD"),
        )
        val saved = store.config.first()
        assertEquals(listOf("CLIENTS", "BOARD"), saved.pinnedTabs)
        assertEquals(
            listOf("CLIENTS", "BOARD", "REPORTS", "OBJECTS", "MORE"),
            saved.tabOrder,
        )

        store.resetTabLayout()
        val reset = store.config.first()
        assertTrue(reset.pinnedTabs.isEmpty())
        assertEquals(CrmConfig.DEFAULT_TAB_ORDER, reset.tabOrder)
    }
}
