package tv.nextv.core.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import tv.nextv.core.epg.EpgChannelRef
import tv.nextv.core.model.Channel
import tv.nextv.core.model.Credentials
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.Programme
import tv.nextv.core.model.SourceStatus

class InMemoryPlaylistStore : PlaylistStore {

    private val state = MutableStateFlow<Map<Long, PlaylistSource>>(emptyMap())
    private var nextId = 1L
    val channels = mutableMapOf<Long, List<Pair<Long, Channel>>>()
    val programmes = mutableMapOf<Long, List<Programme>>()
    val epgMapping = mutableMapOf<Long, Map<Long, String>>()
    private var nextChannelId = 1L

    /** Pannes simulées (stockage plein) : levées à l'enregistrement des chaînes ou des programmes. */
    var failOnReplaceChannels: Exception? = null
    var failOnProgrammeWrite: Exception? = null
    var failOnStatusUpdate: Exception? = null

    override fun observeSources(): Flow<List<PlaylistSource>> = state.map { it.values.sortedBy(PlaylistSource::id) }

    override suspend fun getSources() = state.value.values.sortedBy(PlaylistSource::id)

    override suspend fun getSource(id: Long) = state.value[id]

    override suspend fun insertSource(source: PlaylistSource): Long {
        val id = nextId++
        state.update { it + (id to source.copy(id = id)) }
        return id
    }

    override suspend fun updateSourceDefinition(source: PlaylistSource) {
        state.update { current ->
            val existing = current.getValue(source.id)
            current + (source.id to source.copy(status = existing.status))
        }
    }

    override suspend fun deleteSource(id: Long) {
        state.update { it - id }
        channels.remove(id)
        programmes.remove(id)
        epgMapping.remove(id)
    }

    override suspend fun replaceChannels(sourceId: Long, channels: List<Channel>, onSaved: (Int) -> Unit) {
        failOnReplaceChannels?.let { throw it }
        this.channels[sourceId] = channels.map { nextChannelId++ to it }
    }

    /** Listes de playlists réunies refaites : la playlist, et si c'était la première fois. */
    val assembled = mutableListOf<Pair<Long, Boolean>>()

    override suspend fun assemble(id: Long, first: Boolean, onStep: (Int, Int) -> Unit): AssembledPlaylist {
        failOnReplaceChannels?.let { throw it }
        val rows = state.value.getValue(id).members.flatMap { member -> channels[member].orEmpty().map { it.second } }
        channels[id] = rows.map { nextChannelId++ to it }
        assembled += id to first
        onStep(1, 1)
        return AssembledPlaylist(rows.size)
    }

    /** Écritures du statut (chacune fait relire les listes affichées dans l'application). */
    var statusUpdates = 0

    override suspend fun updateStatus(sourceId: Long, status: SourceStatus) {
        failOnStatusUpdate?.let { throw it }
        statusUpdates++
        state.update { current -> current + (sourceId to current.getValue(sourceId).copy(status = status)) }
    }

    override suspend fun getEpgChannelRefs(sourceId: Long): List<EpgChannelRef> =
        channels[sourceId].orEmpty().map { (id, channel) -> EpgChannelRef(id, channel.tvgId, channel.tvgName, channel.name) }

    override suspend fun beginEpgImport(sourceId: Long): EpgImportSession = object : EpgImportSession {
        private val pending = mutableListOf<Programme>()

        override suspend fun write(batch: List<Programme>) {
            failOnProgrammeWrite?.let { throw it }
            pending += batch
        }

        override suspend fun commit(mapping: Map<Long, String>, guideOnlyChannels: Map<String, String>) {
            programmes[sourceId] = pending.toList()
            epgMapping[sourceId] = mapping
        }

        override suspend fun abort() = pending.clear()
    }

    fun source(id: Long) = state.value.getValue(id)
}

class InMemoryCredentialStore : CredentialStore {
    val values = mutableMapOf<Long, Credentials>()

    override suspend fun get(sourceId: Long) = values[sourceId]

    override suspend fun put(sourceId: Long, credentials: Credentials) {
        values[sourceId] = credentials
    }

    override suspend fun delete(sourceId: Long) {
        values.remove(sourceId)
    }
}
