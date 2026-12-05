package tv.nextv.app.data.db

import android.app.Application
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.nextv.app.AppContainer
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.repository.SourceInput
import java.io.File

/**
 * Outil (ignoré sans `LINEUP_PLAYLIST` = adresse locale d'une playlist, par exemple la liste envoyée par une télé,
 * `PlaylistOutline`) : rangement de chaque entrée par l'appli, chaînes rassemblées, écrit en TSV dans `LINEUP_OUT`
 * (type, catégorie de la playlist, nom de la playlist, catégorie rangée, nom affiché, ordre, qualité, rang de qualité,
 * française, clé de version, nombre de versions, version affichée, identifiant de guide, tvg-name, numéro d'entrée).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PlaylistLineupTool {

    @Test
    fun lineup() = runBlocking {
        val url = System.getenv("LINEUP_PLAYLIST")
        assumeTrue(url != null)
        val container = AppContainer(RuntimeEnvironment.getApplication())
        val id = container.sourceRepository.add(SourceInput(name = "P", location = SourceLocation.Remote(url!!)))
        container.sourceRepository.refresh(id, includeEpg = false)
        container.channelFilters.apply(id, hideUhd = false, france3Region = null, mergeChannels = true, frenchOnly = false)
        val database = AppContainer::class.java.getDeclaredField("database").apply { isAccessible = true }.get(container) as NexTvDatabase
        val columns = listOf(
            "kind", "groupTitle", "name", "listGroup", "title", "listOrder", "quality", "qualityRank", "french",
            "variantKey", "variantCount", "isPrimary", "tvgId", "tvgName", "position",
        )
        val out = File(System.getenv("LINEUP_OUT") ?: "lineup.tsv")
        out.bufferedWriter().use { writer ->
            writer.write(columns.joinToString("\t") + "\n")
            database.openHelper.readableDatabase.query("SELECT ${columns.joinToString()} FROM channels WHERE sourceId = $id ORDER BY kind, listOrder, position").use { cursor ->
                while (cursor.moveToNext()) {
                    writer.write(columns.indices.joinToString("\t") { cursor.getString(it).orEmpty().replace('\t', ' ') } + "\n")
                }
            }
        }
        println("Rangement écrit dans ${out.absolutePath}")
    }
}
