package com.aether.hifi.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.Room
import com.aether.hifi.core.common.LibraryFolder
import com.aether.hifi.core.common.LibraryRepository
import com.aether.hifi.core.common.ScanState
import com.aether.hifi.core.common.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class RoomLibraryRepository private constructor(
    private val context: Context,
    private val dao: TrackDao,
) : LibraryRepository {

    private val probe = AudioFileProbe(context)
    private val scanner = FolderScanner(context.contentResolver)
    private val scanMutex = Mutex()

    private val _scanState = MutableStateFlow<ScanState>(ScanState.Idle)
    private val _folders = MutableStateFlow(readFolders())

    override val tracks: Flow<List<Track>> = dao.observeAll().map { rows -> rows.map { it.toTrack() } }
    override val scanState: StateFlow<ScanState> = _scanState.asStateFlow()
    override val folders: StateFlow<List<LibraryFolder>> = _folders.asStateFlow()

    override suspend fun addFolder(treeUri: String) {
        val uri = Uri.parse(treeUri)
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            _scanState.value = ScanState.Failed("Could not keep access to this folder. Pick it again.")
            return
        }
        _folders.value = readFolders()
        scanFolder(treeUri)
    }

    override suspend fun rescanAll() {
        _folders.value = readFolders()
        for (folder in _folders.value) scanFolder(folder.treeUri)
    }

    override suspend fun removeFolder(treeUri: String) {
        try {
            context.contentResolver.releasePersistableUriPermission(Uri.parse(treeUri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // Already released; still drop its tracks.
        }
        dao.deleteByTree(treeUri)
        _folders.value = readFolders()
    }

    private suspend fun scanFolder(treeUri: String) = scanMutex.withLock {
        withContext(Dispatchers.IO) {
            var checked = 0
            var added = 0
            var updated = 0
            var unreadable = 0
            val existing = dao.index(treeUri).associateBy { it.uri }
            val seen = HashSet<String>()
            _scanState.value = ScanState.Scanning(0)
            try {
                scanner.scan(Uri.parse(treeUri)) { file ->
                    val key = file.uri.toString()
                    seen += key
                    checked++
                    val old = existing[key]
                    val unchanged = old != null && old.lastModified == file.lastModified && old.sizeBytes == file.sizeBytes
                    if (!unchanged) {
                        val result = probe.probe(file)
                        if (result == null) {
                            unreadable++
                        } else {
                            dao.upsert(result.toEntity(old?.id ?: 0, treeUri, key, file))
                            if (old == null) added++ else updated++
                        }
                    }
                    _scanState.value = ScanState.Scanning(checked)
                }
                val gone = existing.values.filter { it.uri !in seen }.map { it.id }
                gone.chunked(500).forEach { dao.deleteByIds(it) }
                _scanState.value = ScanState.Done(added, updated, gone.size, unreadable, System.currentTimeMillis())
            } catch (e: CancellationException) {
                _scanState.value = ScanState.Idle
                throw e
            } catch (e: Exception) {
                _scanState.value = ScanState.Failed(e.message ?: "Scan failed")
            }
        }
    }

    private fun readFolders(): List<LibraryFolder> =
        context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }
            .map { LibraryFolder(it.uri.toString(), folderName(it.uri)) }

    private fun folderName(uri: Uri): String {
        val id = DocumentsContract.getTreeDocumentId(uri)
        return id.substringAfter(':', id).ifEmpty { id }
    }

    companion object {
        fun create(context: Context): LibraryRepository {
            val app = context.applicationContext
            val db = Room.databaseBuilder(app, LibraryDatabase::class.java, "library.db").build()
            return RoomLibraryRepository(app, db.trackDao())
        }
    }
}

private fun ProbeResult.toEntity(id: Long, treeUri: String, uri: String, file: ScannedFile) = TrackEntity(
    id = id, uri = uri, treeUri = treeUri, fileName = file.name, title = title, artist = artist,
    album = album, albumArtist = albumArtist, genre = genre, year = year, trackNumber = trackNumber,
    durationMs = durationMs, codec = codec, isLossless = isLossless, sampleRateHz = sampleRateHz,
    bitDepth = bitDepth, channels = channels, bitrateKbps = bitrateKbps, sizeBytes = file.sizeBytes,
    lastModified = file.lastModified, formatSource = formatSource.name, quality = quality.name,
)
