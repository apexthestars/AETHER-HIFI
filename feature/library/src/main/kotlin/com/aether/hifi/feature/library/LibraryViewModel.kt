package com.aether.hifi.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.aether.hifi.core.common.AlbumGroup
import com.aether.hifi.core.common.ArtistGroup
import com.aether.hifi.core.common.AudioQuality
import com.aether.hifi.core.common.FilterOptions
import com.aether.hifi.core.common.FolderGroup
import com.aether.hifi.core.common.GenreGroup
import com.aether.hifi.core.common.LibraryFolder
import com.aether.hifi.core.common.LibraryRepository
import com.aether.hifi.core.common.ScanState
import com.aether.hifi.core.common.Track
import com.aether.hifi.core.common.TrackFilter
import com.aether.hifi.core.common.UserLibraryRepository
import com.aether.hifi.core.common.UserSnapshot
import com.aether.hifi.core.common.countLabel
import com.aether.hifi.core.common.deepBitTracks
import com.aether.hifi.core.common.filterOptions
import com.aether.hifi.core.common.groupAlbums
import com.aether.hifi.core.common.groupArtists
import com.aether.hifi.core.common.groupFolders
import com.aether.hifi.core.common.groupGenres
import com.aether.hifi.core.common.hiResTracks
import com.aether.hifi.core.common.newestFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class QualityFilter(val label: String) {
    All("All"),
    HiRes("Hi-Res"),
    Lossless("Lossless"),
    Standard("Standard");

    fun matches(q: AudioQuality): Boolean = when (this) {
        All -> true
        HiRes -> q == AudioQuality.HiRes
        Lossless -> q == AudioQuality.Lossless
        Standard -> q == AudioQuality.Standard
    }
}

enum class LibraryTab(val label: String) {
    Albums("Albums"),
    Artists("Artists"),
    Playlists("Playlists"),
    Tracks("Tracks"),
    Genres("Genres"),
    Folders("Folders"),
}

/** A page that opens from one of the browse lists. */
sealed interface LibraryDetail {
    data class Album(val key: String) : LibraryDetail
    data class Artist(val name: String) : LibraryDetail
    data class Genre(val name: String) : LibraryDetail
    data class UserPlaylist(val id: Long) : LibraryDetail
    data object Favorites : LibraryDetail
    data object Recent : LibraryDetail
    data object MostPlayed : LibraryDetail
    data class Folder(val path: String) : LibraryDetail
    data object NewestFiles : LibraryDetail
    data object HiRes : LibraryDetail
    data object Bit24 : LibraryDetail
}

/** One row of a detail page. [entryId] is set only inside a user playlist and is used to remove that entry. */
data class DetailRow(val track: Track, val entryId: Long? = null)

data class DetailContent(
    val title: String,
    val subtitle: String?,
    val rows: List<DetailRow>,
    val playlistId: Long? = null,
)

data class PlaylistSummary(val id: Long, val name: String, val count: Int, val firstTrack: Track?)
data class SmartListSummary(val detail: LibraryDetail, val title: String, val count: Int, val cover: Track?)

data class LibraryUiState(
    val loaded: Boolean = false,
    val totalCount: Int = 0,
    val detail: DetailContent? = null,
    val query: String = "",
    val filter: QualityFilter = QualityFilter.All,
    val scan: ScanState = ScanState.Idle,
    val folders: List<LibraryFolder> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val counts: Map<QualityFilter, Int> = emptyMap(),
    val albums: List<AlbumGroup> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
    val genres: List<GenreGroup> = emptyList(),
    val folderGroups: List<FolderGroup> = emptyList(),
    val extraFilter: TrackFilter = TrackFilter(),
    val filterOptions: FilterOptions = FilterOptions(),
    val smartLists: List<SmartListSummary> = emptyList(),
    val playlists: List<PlaylistSummary> = emptyList(),
    val favoriteUris: Set<String> = emptySet(),
)

internal fun Track.matchesQuery(q: String): Boolean =
    q.isEmpty() ||
        title.contains(q, ignoreCase = true) ||
        (artist?.contains(q, ignoreCase = true) == true) ||
        (album?.contains(q, ignoreCase = true) == true) ||
        fileName.contains(q, ignoreCase = true)

private data class Prefs(
    val query: String = "",
    val filter: QualityFilter = QualityFilter.All,
    val extra: TrackFilter = TrackFilter(),
    val detail: LibraryDetail? = null,
)

class LibraryViewModel(
    private val library: LibraryRepository,
    private val user: UserLibraryRepository,
) : ViewModel() {

    private val prefs = MutableStateFlow(Prefs())

    val state: StateFlow<LibraryUiState> = combine(
        library.tracks, user.snapshot, prefs, library.scanState, library.folders,
    ) { tracks, snap, p, scan, folders -> buildState(tracks, snap, p, scan, folders) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    private fun buildState(
        tracks: List<Track>,
        snap: UserSnapshot,
        p: Prefs,
        scan: ScanState,
        folders: List<LibraryFolder>,
    ): LibraryUiState {
        val term = p.query.trim()
        val searched = if (term.isEmpty()) tracks else tracks.filter { it.matchesQuery(term) }
        val extraFiltered = if (p.extra.activeCount == 0) searched else searched.filter { p.extra.matches(it) }
        val byUri = tracks.associateBy { it.uri }

        val favorites = tracks.filter { it.uri in snap.favorites }
        val recent = snap.recentUris.mapNotNull { byUri[it] }
        val mostPlayed = snap.mostPlayedUris.mapNotNull { byUri[it] }
        val newest = newestFiles(tracks)
        val hiRes = hiResTracks(tracks)
        val deep = deepBitTracks(tracks)

        return LibraryUiState(
            loaded = true,
            totalCount = tracks.size,
            detail = p.detail?.let { buildDetail(it, tracks, byUri, snap, favorites, recent, mostPlayed) },
            query = p.query,
            filter = p.filter,
            scan = scan,
            folders = folders,
            tracks = extraFiltered.filter { p.filter.matches(it.quality) },
            counts = QualityFilter.entries.associateWith { f -> extraFiltered.count { f.matches(it.quality) } },
            extraFilter = p.extra,
            filterOptions = filterOptions(tracks),
            folderGroups = groupFolders(searched),
            albums = groupAlbums(searched),
            artists = groupArtists(searched),
            genres = groupGenres(searched),
            smartLists = listOf(
                SmartListSummary(LibraryDetail.Favorites, "Favorites", favorites.size, favorites.firstOrNull()),
                SmartListSummary(LibraryDetail.Recent, "Recently played", recent.size, recent.firstOrNull()),
                SmartListSummary(LibraryDetail.MostPlayed, "Most played", mostPlayed.size, mostPlayed.firstOrNull()),
                SmartListSummary(LibraryDetail.NewestFiles, "Newest files", newest.size, newest.firstOrNull()),
                SmartListSummary(LibraryDetail.HiRes, "Hi-Res", hiRes.size, hiRes.firstOrNull()),
                SmartListSummary(LibraryDetail.Bit24, "24-bit and above", deep.size, deep.firstOrNull()),
            ),
            playlists = snap.playlists.map { pl ->
                PlaylistSummary(
                    id = pl.id,
                    name = pl.name,
                    count = pl.entries.count { it.trackUri in byUri },
                    firstTrack = pl.entries.firstNotNullOfOrNull { byUri[it.trackUri] },
                )
            },
            favoriteUris = snap.favorites,
        )
    }

    private fun buildDetail(
        detail: LibraryDetail,
        tracks: List<Track>,
        byUri: Map<String, Track>,
        snap: UserSnapshot,
        favorites: List<Track>,
        recent: List<Track>,
        mostPlayed: List<Track>,
    ): DetailContent? = when (detail) {
        is LibraryDetail.Album -> groupAlbums(tracks).firstOrNull { it.key == detail.key }?.let {
            DetailContent(it.title, "${it.artist}, ${countLabel(it.trackCount, "track")}", it.tracks.map(::DetailRow))
        }
        is LibraryDetail.Artist -> groupArtists(tracks).firstOrNull { it.name == detail.name }?.let {
            DetailContent(it.name, "${countLabel(it.albumCount, "album")}, ${countLabel(it.trackCount, "track")}", it.tracks.map(::DetailRow))
        }
        is LibraryDetail.Genre -> groupGenres(tracks).firstOrNull { it.name == detail.name }?.let {
            DetailContent(it.name, countLabel(it.trackCount, "track"), it.tracks.map(::DetailRow))
        }
        is LibraryDetail.UserPlaylist -> snap.playlists.firstOrNull { it.id == detail.id }?.let { pl ->
            val rows = pl.entries.mapNotNull { e -> byUri[e.trackUri]?.let { DetailRow(it, e.entryId) } }
            DetailContent(pl.name, countLabel(rows.size, "track"), rows, playlistId = pl.id)
        }
        LibraryDetail.Favorites -> DetailContent("Favorites", countLabel(favorites.size, "track"), favorites.map(::DetailRow))
        LibraryDetail.Recent -> DetailContent("Recently played", countLabel(recent.size, "track"), recent.map(::DetailRow))
        LibraryDetail.MostPlayed -> DetailContent("Most played", countLabel(mostPlayed.size, "track"), mostPlayed.map(::DetailRow))
        is LibraryDetail.Folder -> groupFolders(tracks).firstOrNull { it.path == detail.path }?.let {
            DetailContent(it.name, "${it.path}, ${countLabel(it.trackCount, "track")}", it.tracks.map(::DetailRow))
        }
        LibraryDetail.NewestFiles -> newestFiles(tracks).let {
            DetailContent("Newest files", "By the file's modified date, ${countLabel(it.size, "track")}", it.map(::DetailRow))
        }
        LibraryDetail.HiRes -> hiResTracks(tracks).let {
            DetailContent("Hi-Res", "Lossless, above 16-bit or 48 kHz, ${countLabel(it.size, "track")}", it.map(::DetailRow))
        }
        LibraryDetail.Bit24 -> deepBitTracks(tracks).let {
            DetailContent("24-bit and above", "Bit depth read from the file header, ${countLabel(it.size, "track")}", it.map(::DetailRow))
        }
    }

    fun setQuery(value: String) = prefs.update { it.copy(query = value) }
    fun setFilter(value: QualityFilter) = prefs.update { it.copy(filter = value) }
    fun setExtraFilter(value: TrackFilter) = prefs.update { it.copy(extra = value) }
    fun openDetail(value: LibraryDetail) = prefs.update { it.copy(detail = value) }
    fun closeDetail() = prefs.update { it.copy(detail = null) }

    fun addFolder(treeUri: String) { viewModelScope.launch { library.addFolder(treeUri) } }
    fun rescan() { viewModelScope.launch { library.rescanAll() } }
    fun removeFolder(treeUri: String) { viewModelScope.launch { library.removeFolder(treeUri) } }

    fun setFavorite(track: Track, favorite: Boolean) { viewModelScope.launch { user.setFavorite(track.uri, favorite) } }

    fun createPlaylist(name: String, thenAdd: Track?) {
        viewModelScope.launch {
            val id = user.createPlaylist(name)
            if (thenAdd != null) user.addToPlaylist(id, thenAdd.uri)
        }
    }

    fun addToPlaylist(playlistId: Long, track: Track) { viewModelScope.launch { user.addToPlaylist(playlistId, track.uri) } }
    fun removeEntry(entryId: Long) { viewModelScope.launch { user.removeFromPlaylist(entryId) } }

    fun deletePlaylist(id: Long) {
        closeDetail()
        viewModelScope.launch { user.deletePlaylist(id) }
    }

    companion object {
        fun factory(library: LibraryRepository, user: UserLibraryRepository) = viewModelFactory {
            initializer { LibraryViewModel(library, user) }
        }
    }
}
