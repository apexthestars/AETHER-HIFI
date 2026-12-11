package com.aether.hifi.core.common

const val UNKNOWN_ALBUM = "Unknown album"
const val UNKNOWN_ARTIST = "Unknown artist"
const val UNKNOWN_GENRE = "Unknown genre"
const val UNKNOWN_FOLDER = "Unknown folder"

fun bestQuality(tracks: List<Track>): AudioQuality = when {
    tracks.any { it.quality == AudioQuality.HiRes } -> AudioQuality.HiRes
    tracks.any { it.quality == AudioQuality.Lossless } -> AudioQuality.Lossless
    else -> AudioQuality.Standard
}

private fun Track.albumTitle(): String = album?.trim().takeUnless { it.isNullOrEmpty() } ?: UNKNOWN_ALBUM

/** The name used to file a track under an artist: the album artist when tagged, otherwise the track artist. */
fun Track.groupArtist(): String =
    albumArtist?.trim().takeUnless { it.isNullOrEmpty() } ?: artist?.trim().takeUnless { it.isNullOrEmpty() } ?: UNKNOWN_ARTIST

private fun albumOrder(): Comparator<Track> =
    compareBy<Track> { it.trackNumber ?: Int.MAX_VALUE }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }

data class AlbumGroup(val key: String, val title: String, val artist: String, val tracks: List<Track>) {
    val trackCount: Int get() = tracks.size
    val quality: AudioQuality get() = bestQuality(tracks)
}

data class ArtistGroup(val name: String, val albumCount: Int, val tracks: List<Track>) {
    val trackCount: Int get() = tracks.size
}

data class GenreGroup(val name: String, val tracks: List<Track>) {
    val trackCount: Int get() = tracks.size
}

/** Albums are identified by album title plus album artist (or track artist when there is no album artist). */
fun groupAlbums(tracks: List<Track>): List<AlbumGroup> =
    tracks.groupBy { "${it.groupArtist().lowercase()}|${it.albumTitle().lowercase()}" }
        .map { (key, list) ->
            val first = list.first()
            AlbumGroup(key, first.albumTitle(), first.groupArtist(), list.sortedWith(albumOrder()))
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })

fun groupArtists(tracks: List<Track>): List<ArtistGroup> =
    tracks.groupBy { it.groupArtist().lowercase() }
        .map { (_, list) ->
            val name = list.first().groupArtist()
            ArtistGroup(name, albumCount = list.map { it.albumTitle().lowercase() }.distinct().size, tracks = list.sortedWith(
                compareBy<Track, String>(String.CASE_INSENSITIVE_ORDER) { it.albumTitle() }.then(albumOrder()),
            ))
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

/** A genre tag may list several genres separated by semicolons; the track is filed under each. */
fun groupGenres(tracks: List<Track>): List<GenreGroup> {
    val map = LinkedHashMap<String, MutableList<Track>>()
    val display = HashMap<String, String>()
    for (t in tracks) {
        val names = t.genre?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty().ifEmpty { listOf(UNKNOWN_GENRE) }
        for (n in names) {
            val k = n.lowercase()
            display.putIfAbsent(k, n)
            map.getOrPut(k) { mutableListOf() }.add(t)
        }
    }
    return map.map { (k, list) -> GenreGroup(display.getValue(k), list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}

/** The folder a file sits in, as shown to the user, for example "Internal storage/Music/ABBA". */
fun Track.folderPath(): String? =
    trackPathLabel(uri)?.substringBeforeLast('/', "")?.takeIf { it.isNotEmpty() }

data class FolderGroup(val path: String, val name: String, val tracks: List<Track>) {
    val trackCount: Int get() = tracks.size
}

fun groupFolders(tracks: List<Track>): List<FolderGroup> =
    tracks.groupBy { it.folderPath() ?: UNKNOWN_FOLDER }
        .map { (path, list) ->
            FolderGroup(
                path = path,
                name = path.substringAfterLast('/'),
                tracks = list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.fileName }),
            )
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.path })
