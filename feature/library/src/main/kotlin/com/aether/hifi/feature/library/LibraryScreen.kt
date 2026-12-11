package com.aether.hifi.feature.library

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aether.hifi.core.common.ArtworkProvider
import com.aether.hifi.core.common.LibraryRepository
import com.aether.hifi.core.common.PlaybackController
import com.aether.hifi.core.common.ScanState
import com.aether.hifi.core.common.Track
import com.aether.hifi.core.common.TrackFilter
import com.aether.hifi.core.common.UserLibraryRepository
import com.aether.hifi.core.common.countLabel
import com.aether.hifi.core.common.formatChannels
import com.aether.hifi.core.common.formatDuration
import com.aether.hifi.core.common.formatSampleRate
import com.aether.hifi.core.common.formatSize
import com.aether.hifi.core.common.formatSummary
import com.aether.hifi.core.designsystem.AetherButton
import com.aether.hifi.core.designsystem.AetherColors
import com.aether.hifi.core.designsystem.AetherDialog
import com.aether.hifi.core.designsystem.AetherIcons
import com.aether.hifi.core.designsystem.AetherPanel
import com.aether.hifi.core.designsystem.AetherSearchField
import com.aether.hifi.core.designsystem.AetherText
import com.aether.hifi.core.designsystem.AetherTextField
import com.aether.hifi.core.designsystem.DataRow
import com.aether.hifi.core.designsystem.FilterPill
import com.aether.hifi.core.designsystem.IconAction
import com.aether.hifi.core.designsystem.PlaylistCoverFill
import com.aether.hifi.core.designsystem.QualityChip
import com.aether.hifi.core.designsystem.ScreenHeader
import com.aether.hifi.core.designsystem.TextTabs
import com.aether.hifi.core.designsystem.TrackCover
import com.aether.hifi.core.designsystem.TrackCoverFill
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Everything the library screen can ask for. Keeps the composables free of view-model and player details. */
class LibraryActions(
    val onQuery: (String) -> Unit,
    val onFilter: (QualityFilter) -> Unit,
    val onExtraFilter: (TrackFilter) -> Unit,
    val onOpen: (LibraryDetail) -> Unit,
    val onCloseDetail: () -> Unit,
    val onAddFolder: () -> Unit,
    val onRescan: () -> Unit,
    val onRemoveFolder: (String) -> Unit,
    val onPlay: (tracks: List<Track>, index: Int, shuffle: Boolean?) -> Unit,
    val onAddToQueue: (Track) -> Unit,
    val onSetFavorite: (Track, Boolean) -> Unit,
    val onCreatePlaylist: (String, Track?) -> Unit,
    val onAddToPlaylist: (Long, Track) -> Unit,
    val onRemoveEntry: (Long) -> Unit,
    val onDeletePlaylist: (Long) -> Unit,
    val onSetPlaylistCover: (Long, String) -> Unit,
    val onRemovePlaylistCover: (Long) -> Unit,
)

@Composable
private fun rememberNotificationPermissionRequest(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var asked by rememberSaveable { mutableStateOf(false) }
    return {
        // Notification permission exists from Android 13. It is asked once, when playback is first started.
        if (Build.VERSION.SDK_INT >= 33 && !asked &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            asked = true
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
fun LibraryRoute(
    library: LibraryRepository,
    user: UserLibraryRepository,
    playback: PlaybackController,
    artwork: ArtworkProvider,
    modifier: Modifier = Modifier,
) {
    val vm: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(library, user))
    val state by vm.state.collectAsStateWithLifecycle()
    val currentId by remember(playback) {
        playback.state.map { it.currentTrack?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val askNotifications = rememberNotificationPermissionRequest()
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) vm.addFolder(uri.toString())
    }
    val actions = LibraryActions(
        onQuery = vm::setQuery,
        onFilter = vm::setFilter,
        onExtraFilter = vm::setExtraFilter,
        onOpen = vm::openDetail,
        onCloseDetail = vm::closeDetail,
        onAddFolder = { picker.launch(null) },
        onRescan = vm::rescan,
        onRemoveFolder = vm::removeFolder,
        onPlay = { tracks, index, shuffle ->
            askNotifications()
            playback.playTracks(tracks, index, shuffle)
        },
        onAddToQueue = playback::addToQueue,
        onSetFavorite = vm::setFavorite,
        onCreatePlaylist = vm::createPlaylist,
        onAddToPlaylist = vm::addToPlaylist,
        onRemoveEntry = vm::removeEntry,
        onDeletePlaylist = { id ->
            vm.deletePlaylist(id)
            artwork.removePlaylistCover(id)
        },
        onSetPlaylistCover = { id, uri -> scope.launch { artwork.setPlaylistCover(id, uri) } },
        onRemovePlaylistCover = artwork::removePlaylistCover,
    )
    LibraryScreen(state = state, currentTrackId = currentId, artwork = artwork, actions = actions, modifier = modifier)
}

@Composable
fun LibraryScreen(
    state: LibraryUiState,
    currentTrackId: Long?,
    artwork: ArtworkProvider,
    actions: LibraryActions,
    modifier: Modifier = Modifier,
) {
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var showFolders by remember { mutableStateOf(false) }
    var showFilters by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<DetailRow?>(null) }
    var playlistPickerFor by remember { mutableStateOf<Track?>(null) }
    var showNewPlaylist by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val detail = state.detail

    BackHandler(enabled = detail != null) { actions.onCloseDetail() }

    Column(modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
        if (detail != null) {
            ScreenHeader(title = detail.title, subtitle = detail.subtitle, onBack = actions.onCloseDetail)
            Spacer(Modifier.height(16.dp))
            DetailBody(
                detail = detail,
                currentTrackId = currentTrackId,
                artwork = artwork,
                actions = actions,
                onInfo = { selected = it },
                onDelete = { confirmDelete = true },
            )
        } else {
            ScreenHeader(
                title = "Library",
                subtitle = if (state.loaded && state.totalCount > 0) countLabel(state.totalCount, "track") else null,
                actions = { IconAction(AetherIcons.Folder, "Music folders", { showFolders = true }) },
            )
            Spacer(Modifier.height(12.dp))
            BrowseBody(
                state = state,
                currentTrackId = currentTrackId,
                artwork = artwork,
                actions = actions,
                tabIndex = tabIndex,
                onTabIndex = { tabIndex = it },
                onInfo = { selected = DetailRow(it) },
                onNewPlaylist = { showNewPlaylist = true },
                onOpenFilters = { showFilters = true },
            )
        }
    }

    if (showFolders) {
        AetherDialog(onDismiss = { showFolders = false }, title = "Music folders") {
            if (state.folders.isEmpty()) {
                Text("No folders added.", style = MaterialTheme.typography.bodyMedium, color = AetherColors.Titanium)
            }
            state.folders.forEach { folder ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        folder.displayName,
                        style = AetherText.Data,
                        color = AetherColors.Platinum,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconAction(AetherIcons.Close, "Remove folder ${folder.displayName}", { actions.onRemoveFolder(folder.treeUri) })
                }
            }
            AetherButton("Add folder", { showFolders = false; actions.onAddFolder() }, Modifier.fillMaxWidth())
            if (state.folders.isNotEmpty()) {
                AetherButton("Scan again", { showFolders = false; actions.onRescan() }, Modifier.fillMaxWidth(), primary = false)
            }
            AetherButton("Close", { showFolders = false }, Modifier.fillMaxWidth(), primary = false)
        }
    }

    selected?.let { row ->
        val track = row.track
        val isFavorite = track.uri in state.favoriteUris
        AetherDialog(onDismiss = { selected = null }, title = track.title) {
            AetherButton("Add to queue", { actions.onAddToQueue(track); selected = null }, Modifier.fillMaxWidth())
            AetherButton(
                if (isFavorite) "Remove from favorites" else "Add to favorites",
                { actions.onSetFavorite(track, !isFavorite); selected = null },
                Modifier.fillMaxWidth(),
                primary = false,
            )
            AetherButton("Add to playlist", { playlistPickerFor = track; selected = null }, Modifier.fillMaxWidth(), primary = false)
            row.entryId?.let { entryId ->
                AetherButton("Remove from this playlist", { actions.onRemoveEntry(entryId); selected = null }, Modifier.fillMaxWidth(), primary = false)
            }
            TrackDetail(track)
            AetherButton("Close", { selected = null }, Modifier.fillMaxWidth(), primary = false)
        }
    }

    playlistPickerFor?.let { track ->
        AetherDialog(onDismiss = { playlistPickerFor = null }, title = "Add to playlist") {
            if (state.playlists.isEmpty()) {
                Text("No playlists yet. Create the first one below.", style = MaterialTheme.typography.bodyMedium, color = AetherColors.Silver)
            }
            state.playlists.forEach { pl ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(onClickLabel = "Add to ${pl.name}") { actions.onAddToPlaylist(pl.id, track); playlistPickerFor = null },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(pl.name, style = MaterialTheme.typography.bodyLarge, color = AetherColors.Platinum, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${pl.count}", style = AetherText.DataSmall, color = AetherColors.Titanium)
                }
            }
            var name by remember { mutableStateOf("") }
            AetherTextField(name, { name = it }, "New playlist name")
            AetherButton(
                "Create and add",
                { if (name.isNotBlank()) { actions.onCreatePlaylist(name, track); playlistPickerFor = null } },
                Modifier.fillMaxWidth(),
            )
            AetherButton("Cancel", { playlistPickerFor = null }, Modifier.fillMaxWidth(), primary = false)
        }
    }

    if (showNewPlaylist) {
        AetherDialog(onDismiss = { showNewPlaylist = false }, title = "New playlist") {
            var name by remember { mutableStateOf("") }
            AetherTextField(name, { name = it }, "Playlist name")
            AetherButton(
                "Create",
                { if (name.isNotBlank()) { actions.onCreatePlaylist(name, null); showNewPlaylist = false } },
                Modifier.fillMaxWidth(),
            )
            AetherButton("Cancel", { showNewPlaylist = false }, Modifier.fillMaxWidth(), primary = false)
        }
    }

    if (showFilters) {
        val current = state.extraFilter
        val options = state.filterOptions
        AetherDialog(onDismiss = { showFilters = false }, title = "Filters") {
            FilterGroup("Format", listOf<String?>(null) + options.codecs, current.codec, { it ?: "Any" }) {
                actions.onExtraFilter(current.copy(codec = it))
            }
            FilterGroup("Sample rate", listOf<Int?>(null) + options.sampleRates, current.sampleRateHz, { it?.let(::formatSampleRate) ?: "Any" }) {
                actions.onExtraFilter(current.copy(sampleRateHz = it))
            }
            FilterGroup("Bit depth", listOf<Int?>(null) + options.bitDepths, current.bitDepth, { it?.let { bits -> "$bits-bit" } ?: "Any" }) {
                actions.onExtraFilter(current.copy(bitDepth = it))
            }
            AetherButton("Clear all", { actions.onExtraFilter(TrackFilter()) }, Modifier.fillMaxWidth(), primary = false)
            AetherButton("Done", { showFilters = false }, Modifier.fillMaxWidth())
        }
    }

    val playlistIdToDelete = detail?.playlistId
    if (confirmDelete && playlistIdToDelete != null) {
        AetherDialog(onDismiss = { confirmDelete = false }, title = "Delete playlist?") {
            Text(
                "\"${detail?.title.orEmpty()}\" will be deleted. The tracks stay in your library.",
                style = MaterialTheme.typography.bodyMedium,
                color = AetherColors.Silver,
            )
            AetherButton("Delete", { confirmDelete = false; actions.onDeletePlaylist(playlistIdToDelete) }, Modifier.fillMaxWidth())
            AetherButton("Cancel", { confirmDelete = false }, Modifier.fillMaxWidth(), primary = false)
        }
    }
}

@Composable
private fun ColumnScope.BrowseBody(
    state: LibraryUiState,
    currentTrackId: Long?,
    artwork: ArtworkProvider,
    actions: LibraryActions,
    tabIndex: Int,
    onTabIndex: (Int) -> Unit,
    onInfo: (Track) -> Unit,
    onNewPlaylist: () -> Unit,
    onOpenFilters: () -> Unit,
) {
    val scanning = state.scan is ScanState.Scanning
    when {
        !state.loaded -> Unit
        state.folders.isEmpty() && state.totalCount == 0 -> EmptyLibrary(
            title = "Add your music",
            body = "Choose the folder that holds your music. AETHER reads files only from folders you pick, and nothing leaves your device.",
            action = "Add music folder",
            onAction = actions.onAddFolder,
        )
        state.totalCount == 0 && !scanning -> EmptyLibrary(
            title = "No supported audio found",
            body = "Your folders contain no FLAC, WAV, AIFF, MP3, AAC, M4A, OGG or Opus files that AETHER could read.",
            action = "Scan again",
            onAction = actions.onRescan,
        )
        else -> {
            val pagerState = rememberPagerState(initialPage = tabIndex) { LibraryTab.entries.size }
            val scope = rememberCoroutineScope()
            LaunchedEffect(pagerState.currentPage) { onTabIndex(pagerState.currentPage) }

            TextTabs(
                labels = LibraryTab.entries.map { it.label },
                selectedIndex = pagerState.currentPage,
                onSelect = { scope.launch { pagerState.animateScrollToPage(it) } },
            )
            if (LibraryTab.entries[pagerState.currentPage] != LibraryTab.Playlists) {
                AetherSearchField(state.query, actions.onQuery, placeholder = "Search title, artist, album")
            }
            ScanStatus(state.scan)
            HorizontalPager(state = pagerState, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
                Column(Modifier.fillMaxSize()) {
                    when (LibraryTab.entries[page]) {
                        LibraryTab.Albums -> CardGrid(state.albums.isEmpty(), "No albums match.") {
                            items(state.albums, key = { it.key }) { album ->
                                GridCard(
                                    title = album.title,
                                    subtitle = "${album.artist}, ${countLabel(album.trackCount, "track")}",
                                    onClick = { actions.onOpen(LibraryDetail.Album(album.key)) },
                                ) { TrackCoverFill(album.tracks.firstOrNull(), artwork, Modifier.fillMaxSize()) }
                            }
                        }
                        LibraryTab.Artists -> CardGrid(state.artists.isEmpty(), "No artists match.") {
                            items(state.artists, key = { it.name }) { artist ->
                                GridCard(
                                    title = artist.name,
                                    subtitle = "${countLabel(artist.albumCount, "album")}, ${countLabel(artist.trackCount, "track")}",
                                    onClick = { actions.onOpen(LibraryDetail.Artist(artist.name)) },
                                ) { TrackCoverFill(artist.tracks.firstOrNull(), artwork, Modifier.fillMaxSize()) }
                            }
                        }
                        LibraryTab.Genres -> CardGrid(state.genres.isEmpty(), "No genres match.") {
                            items(state.genres, key = { it.name }) { genre ->
                                GridCard(
                                    title = genre.name,
                                    subtitle = countLabel(genre.trackCount, "track"),
                                    onClick = { actions.onOpen(LibraryDetail.Genre(genre.name)) },
                                ) { TrackCoverFill(genre.tracks.firstOrNull(), artwork, Modifier.fillMaxSize()) }
                            }
                        }
                        LibraryTab.Playlists -> CardGrid(false, "") {
                            items(state.smartLists, key = { it.title }) { list ->
                                GridCard(
                                    title = list.title,
                                    subtitle = countLabel(list.count, "track"),
                                    onClick = { actions.onOpen(list.detail) },
                                ) { TrackCoverFill(list.cover, artwork, Modifier.fillMaxSize()) }
                            }
                            item(key = "new") { NewPlaylistCard(onNewPlaylist) }
                            items(state.playlists, key = { "p${it.id}" }) { pl ->
                                GridCard(
                                    title = pl.name,
                                    subtitle = countLabel(pl.count, "track"),
                                    onClick = { actions.onOpen(LibraryDetail.UserPlaylist(pl.id)) },
                                ) { PlaylistCoverFill(pl.id, pl.firstTrack, artwork, Modifier.fillMaxSize()) }
                            }
                        }
                        LibraryTab.Tracks -> TracksTab(state, currentTrackId, artwork, actions, onInfo, onOpenFilters)
                        LibraryTab.Folders -> CardGrid(state.folderGroups.isEmpty(), "No folders match.") {
                            items(state.folderGroups, key = { it.path }) { folder ->
                                GridCard(
                                    title = folder.name,
                                    subtitle = countLabel(folder.trackCount, "track"),
                                    onClick = { actions.onOpen(LibraryDetail.Folder(folder.path)) },
                                ) { TrackCoverFill(folder.tracks.firstOrNull(), artwork, Modifier.fillMaxSize()) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> FilterGroup(
    title: String,
    options: List<T?>,
    selected: T?,
    label: (T?) -> String,
    onSelect: (T?) -> Unit,
) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = AetherColors.Silver)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option -> FilterPill(label(option), selected == option, { onSelect(option) }) }
    }
}

@Composable
private fun ColumnScope.CardGrid(isEmpty: Boolean, emptyText: String, content: LazyGridScope.() -> Unit) {
    if (isEmpty) {
        Text(emptyText, style = MaterialTheme.typography.bodyMedium, color = AetherColors.Titanium, modifier = Modifier.padding(top = 16.dp))
    } else {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            content = content,
        )
    }
}

@Composable
private fun GridCard(title: String, subtitle: String, onClick: () -> Unit, cover: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Open $title", onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) { cover() }
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = AetherColors.Platinum, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AetherColors.Titanium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NewPlaylistCard(onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Create a playlist", onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).border(1.dp, AetherColors.Titanium, shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AetherIcons.PlaylistAdd, contentDescription = null, tint = AetherColors.Champagne, modifier = Modifier.size(36.dp))
        }
        Text("New playlist", style = MaterialTheme.typography.bodyLarge, color = AetherColors.Platinum)
    }
}

@Composable
private fun ColumnScope.TracksTab(
    state: LibraryUiState,
    currentTrackId: Long?,
    artwork: ArtworkProvider,
    actions: LibraryActions,
    onInfo: (Track) -> Unit,
    onOpenFilters: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        QualityFilter.entries.forEach { f ->
            FilterPill("${f.label} ${state.counts[f] ?: 0}", state.filter == f, { actions.onFilter(f) })
        }
        val active = state.extraFilter.activeCount
        FilterPill(if (active > 0) "Filters $active" else "Filters", active > 0, onOpenFilters)
    }
    if (state.tracks.isEmpty()) {
        Text("No tracks match.", style = MaterialTheme.typography.bodyMedium, color = AetherColors.Titanium, modifier = Modifier.padding(top = 16.dp))
    } else {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            itemsIndexed(state.tracks, key = { _, track -> track.id }) { index, track ->
                TrackRow(
                    track = track,
                    artwork = artwork,
                    isCurrent = track.id == currentTrackId,
                    onPlay = { actions.onPlay(state.tracks, index, null) },
                    onInfo = { onInfo(track) },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.DetailBody(
    detail: DetailContent,
    currentTrackId: Long?,
    artwork: ArtworkProvider,
    actions: LibraryActions,
    onInfo: (DetailRow) -> Unit,
    onDelete: () -> Unit,
) {
    val tracks = detail.rows.map { it.track }
    val playlistId = detail.playlistId
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null && playlistId != null) actions.onSetPlaylistCover(playlistId, uri.toString())
    }

    if (tracks.isNotEmpty() || playlistId != null) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (playlistId != null) {
                PlaylistCoverFill(playlistId, tracks.firstOrNull(), artwork, Modifier.size(112.dp))
            } else {
                TrackCover(tracks.firstOrNull(), artwork, 112.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (tracks.isNotEmpty()) {
                    AetherButton("Play", { actions.onPlay(tracks, 0, false) }, Modifier.fillMaxWidth())
                    AetherButton("Shuffle", { actions.onPlay(tracks, tracks.indices.random(), true) }, Modifier.fillMaxWidth(), primary = false)
                } else {
                    Text("Nothing here yet.", style = MaterialTheme.typography.bodyMedium, color = AetherColors.Titanium)
                }
            }
        }
    }
    if (playlistId != null) {
        val version by artwork.coverVersion.collectAsState()
        val hasCustomCover = remember(version, playlistId) { artwork.hasPlaylistCover(playlistId) }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AetherButton("Choose cover", { coverPicker.launch("image/*") }, Modifier.weight(1f), primary = false)
            if (hasCustomCover) {
                AetherButton("Remove cover", { actions.onRemovePlaylistCover(playlistId) }, Modifier.weight(1f), primary = false)
            }
        }
    }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)) {
        itemsIndexed(detail.rows, key = { _, r -> r.entryId?.let { "e$it" } ?: "t${r.track.id}" }) { index, row ->
            TrackRow(
                track = row.track,
                artwork = artwork,
                isCurrent = row.track.id == currentTrackId,
                onPlay = { actions.onPlay(tracks, index, null) },
                onInfo = { onInfo(row) },
            )
        }
        if (playlistId != null) {
            item(key = "delete") {
                AetherButton("Delete playlist", onDelete, Modifier.fillMaxWidth().padding(top = 16.dp), primary = false)
            }
        }
    }
}

@Composable
private fun EmptyLibrary(title: String, body: String, action: String, onAction: () -> Unit) {
    AetherPanel(title = title) {
        Text(body, style = MaterialTheme.typography.bodyMedium, color = AetherColors.Silver)
        AetherButton(action, onAction, Modifier.fillMaxWidth())
    }
}

@Composable
private fun ScanStatus(scan: ScanState) {
    when (scan) {
        is ScanState.Scanning -> Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = AetherColors.Champagne,
                trackColor = AetherColors.Hairline,
            )
            Text("Scanning: ${scan.filesChecked} files checked", style = AetherText.DataSmall, color = AetherColors.Titanium)
        }
        is ScanState.Done -> Text(
            "Last scan: ${scan.added} added, ${scan.updated} updated, ${scan.removed} removed, ${scan.unreadable} unreadable",
            style = AetherText.DataSmall,
            color = AetherColors.Titanium,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        is ScanState.Failed -> Text(
            scan.message,
            style = MaterialTheme.typography.bodySmall,
            color = AetherColors.Danger,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        ScanState.Idle -> Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun TrackRow(track: Track, artwork: ArtworkProvider, isCurrent: Boolean, onPlay: () -> Unit, onInfo: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(onClickLabel = "Play ${track.title}", onClick = onPlay)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TrackCover(track, artwork, 56.dp)
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isCurrent) AetherColors.Champagne else AetherColors.Platinum,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(track.artist, track.album).joinToString(" - ").ifEmpty { "Unknown artist" },
                style = MaterialTheme.typography.bodySmall,
                color = AetherColors.Titanium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                QualityChip(track.quality)
                Text(track.formatSummary(), style = AetherText.DataSmall, color = AetherColors.Titanium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconAction(AetherIcons.Info, "Options for ${track.title}", onInfo)
    }
}

@Composable
private fun TrackDetail(track: Track) {
    Text(
        "Format values come from: ${track.formatSource.label}. Anything the file or Android does not report reads Not available.",
        style = MaterialTheme.typography.bodySmall,
        color = AetherColors.Titanium,
    )
    DataRow("Codec", track.codec)
    DataRow("Class", track.quality.label)
    DataRow("Sample rate", track.sampleRateHz?.let(::formatSampleRate))
    DataRow("Bit depth", track.bitDepth?.let { "$it-bit" })
    DataRow("Channels", track.channels?.let(::formatChannels))
    DataRow("Average bitrate", track.bitrateKbps?.let { "$it kbps" })
    DataRow("Duration", track.durationMs?.let(::formatDuration))
    DataRow("File size", formatSize(track.sizeBytes))
    DataRow("File name", track.fileName)
    DataRow("Artist", track.artist)
    DataRow("Album", track.album)
    DataRow("Album artist", track.albumArtist)
    DataRow("Genre", track.genre)
    DataRow("Year", track.year?.toString())
    DataRow("Track number", track.trackNumber?.toString())
}
