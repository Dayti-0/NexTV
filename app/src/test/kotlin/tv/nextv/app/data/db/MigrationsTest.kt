package tv.nextv.app.data.db

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * Chaque version du schéma a sa migration : une version augmentée sans elle empêcherait l'application de
 * démarrer (les données ne sont plus effacées en silence), ce test l'attrape avant la publication.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MigrationsTest {

    @Test
    fun everySchemaVersionHasItsMigration() {
        val expected = (NexTvDatabase.FIRST_MIGRATED_VERSION until NexTvDatabase.VERSION).map { it to it + 1 }
        assertEquals(expected, NexTvDatabase.MIGRATIONS.map { it.startVersion to it.endVersion })
    }

    @Test
    fun theSchemaOfTheCurrentVersionIsKept() {
        // Écrit par la compilation dans app/schemas, à ajouter au dépôt avec la version : la migration suivante
        // s'écrit (et se teste) à partir de lui.
        val schema = File("schemas/tv.nextv.app.data.db.NexTvDatabase/${NexTvDatabase.VERSION}.json")
        assertTrue("schéma absent : ${schema.absolutePath}", schema.isFile)
    }

    /**
     * Base de la version précédente ouverte par celle-ci : ses playlists et ses chaînes sont là, et Room accepte le schéma obtenu
     * (il compare chaque table à celle qu'il attend, et refuse d'ouvrir une base différente : l'appli ne démarrerait plus).
     */
    @Test
    fun aDatabaseOfThePreviousVersionOpensWithItsData() {
        val previous = NexTvDatabase.VERSION - 1
        val context = RuntimeEnvironment.getApplication()
        val schema = JSONObject(File("schemas/tv.nextv.app.data.db.NexTvDatabase/$previous.json").readText()).getJSONObject("database")
        val file = context.getDatabasePath("nextv.db").apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                fun create(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", entity.getString("tableName")))
                create(entity.getString("createSql"))
                val indices = entity.optJSONArray("indices")
                for (j in 0 until (indices?.length() ?: 0)) create(indices!!.getJSONObject(j).getString("createSql"))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.version = previous
            for ((table, row) in listOf("sources" to mapOf("id" to 3, "name" to "King"), "channels" to mapOf("id" to 8, "sourceId" to 3, "name" to "TF1", "itemKey" to "live:tf1"))) {
                db.insertOrThrow(table, null, filled(db, table, row))
            }
        }

        val database = NexTvDatabase.create(context)
        try {
            runBlocking {
                assertEquals("King", database.sourceDao().get(3)?.name)
                val channel = checkNotNull(database.channelDao().get(8))
                assertEquals("live:tf1", channel.itemKey)
                assertEquals(0L, channel.originId)
                assertEquals(3L, channel.providerId)
            }
        } finally {
            database.close()
        }
    }

    /** Ligne de [table] : [values], et une valeur neutre pour chaque autre colonne obligatoire. */
    private fun filled(db: SQLiteDatabase, table: String, values: Map<String, Any>) = ContentValues().apply {
        db.rawQuery("PRAGMA table_info(`$table`)", null).use { columns ->
            while (columns.moveToNext()) {
                val name = columns.getString(1)
                val required = columns.getInt(3) == 1
                when (val value = values[name]) {
                    is Int -> put(name, value)
                    is String -> put(name, value)
                    else -> if (required) { if (columns.getString(2) == "TEXT") put(name, "") else put(name, 0) }
                }
            }
        }
    }
}
