package tv.nextv.app.ui.player

import android.app.Application
import android.content.pm.PackageManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.map
import kotlinx.coroutines.flow.map
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.app.data.db.ChannelListRow
import tv.nextv.app.ui.home.Category
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle

/**
 * Menu des chaînes du lecteur ouvert : la sélection se pose sur la chaîne regardée, même loin dans la liste, ou sur la
 * première chaîne quand celle regardée n'est pas dans la catégorie (le repli comptait sur une exception que Compose ne
 * lève plus : menu ouvert sans sélection, puis sur la première chaîne).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class ChannelMenuFocusTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun televisionDevice() {
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
    }

    private fun row(id: Long) = ChannelListRow(
        id = id, name = "Chaîne $id", title = "Chaîne $id", groupTitle = "Sport", logoUrl = null, channelNumber = null,
        streamSupport = "", streamIssues = "", quality = "HD", variantCount = 1, itemKey = "live:$id",
        nowTitle = null, nowStart = null, nowStop = null,
    )

    private inner class Source(private val rows: List<ChannelListRow>) : PagingSource<Int, ChannelListRow>() {
        override fun getRefreshKey(state: PagingState<Int, ChannelListRow>): Int? = null
        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ChannelListRow> =
            LoadResult.Page(rows, prevKey = null, nextKey = null)
    }

    private fun openMenu(current: Long, initialIndex: Int) {
        val category = Category.Group("Sport")
        val pager = Pager(PagingConfig(pageSize = 60, enablePlaceholders = false)) { Source((1L..40L).map(::row)) }
        val menuChannels = pager.flow.map { data -> data.map { MenuChannel(category, it) } }
        compose.setContent {
            val channels = menuChannels.collectAsLazyPagingItems()
            NexTvTheme(ThemeStyle.NIGHT) {
                ChannelMenu(
                    menu = ChannelMenuState(open = true, category = category, currentChannelId = current, initialIndex = initialIndex),
                    groups = emptyList(),
                    channels = channels,
                    favorites = emptyList(),
                    now = System.currentTimeMillis(),
                    onCategory = {},
                    onPlay = {},
                )
            }
        }
    }

    private fun focusedTexts(): List<String> =
        compose.onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.toString() }

    private fun awaitFocusOn(name: String) {
        val found = runCatching { compose.waitUntil(10_000) { focusedTexts().any { "[$name]" in it || "$name," in it || "$name]" in it } } }
        assertTrue("sélection attendue sur $name : ${focusedTexts()}", found.isSuccess)
    }

    @Test
    fun theWatchedChannelFarDownTheListIsSelected() {
        openMenu(current = 32, initialIndex = 31)
        awaitFocusOn("Chaîne 32")
        assertTrue(focusedTexts().toString(), focusedTexts().none { "Chaîne 1," in it || "[Chaîne 1]" in it })
    }

    @Test
    fun aWatchedChannelOutsideTheCategoryFallsBackToTheFirstOne() {
        openMenu(current = 999, initialIndex = 0)
        awaitFocusOn("Chaîne 1")
    }
}
