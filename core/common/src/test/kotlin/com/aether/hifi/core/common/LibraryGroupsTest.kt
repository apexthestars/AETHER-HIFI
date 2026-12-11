package com.aether.hifi.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryGroupsTest {
    private var nextId = 1L

    private fun t(
        title: String,
        artist: String? = null,
        album: String? = null,
        albumArtist: String? = null,
        genre: String? = null,
        no: Int? = null,
        rate: Int = 44_100,
        depth: Int = 16,
        uri: String? = null,
    ) = Track(
        id = nextId++, uri = uri ?: "u$nextId", treeUri = "t", fileName = "$title.flac", title = title,
        artist = artist, album = album, albumArtist = albumArtist, genre = genre, year = null,
        trackNumber = no, durationMs = null, codec = "FLAC", isLossless = true, sampleRateHz = rate,
        bitDepth = depth, channels = 2, bitrateKbps = null, sizeBytes = 0,
        formatSource = FormatSource.FileHeader, quality = classifyQuality(true, rate, depth),
    )

    @Test fun albumsGroupByTitleAndArtistAndSortTracksByNumber() {
        val tracks = listOf(
            t("B", "ABBA", "Gold", no = 2), t("A", "ABBA", "Gold", no = 1),
            t("X", "Other", "Gold", no = 1),
        )
        val albums = groupAlbums(tracks)
        assertEquals(2, albums.size)
        val abba = albums.first { it.artist == "ABBA" }
        assertEquals(listOf("A", "B"), abba.tracks.map { it.title })
    }

    @Test fun albumArtistWinsOverTrackArtist() {
        val tracks = listOf(
            t("1", "Guest One", "Comp", albumArtist = "Various", no = 1),
            t("2", "Guest Two", "Comp", albumArtist = "Various", no = 2),
        )
        val albums = groupAlbums(tracks)
        assertEquals(1, albums.size)
        assertEquals("Various", albums[0].artist)
    }

    @Test fun missingAlbumFilesUnderUnknownAlbum() {
        val albums = groupAlbums(listOf(t("Solo", "Someone", null)))
        assertEquals(UNKNOWN_ALBUM, albums[0].title)
    }

    @Test fun albumQualityIsBestTrack() {
        val albums = groupAlbums(listOf(t("a", "X", "Y", rate = 44_100), t("b", "X", "Y", rate = 96_000, depth = 24)))
        assertEquals(AudioQuality.HiRes, albums[0].quality)
    }

    @Test fun artistsCountAlbumsAndAreCaseInsensitive() {
        val artists = groupArtists(listOf(t("1", "abba", "Gold"), t("2", "ABBA", "Arrival"), t("3", "Coolio", "G")))
        assertEquals(2, artists.size)
        val abba = artists.first { it.name.equals("abba", ignoreCase = true) }
        assertEquals(2, abba.albumCount)
        assertEquals(2, abba.trackCount)
    }

    @Test fun unknownArtistBucket() =
        assertEquals(UNKNOWN_ARTIST, groupArtists(listOf(t("x")))[0].name)

    @Test fun genresSplitOnSemicolonAndShareTracks() {
        val genres = groupGenres(listOf(t("1", genre = "J-Pop; Anime"), t("2", genre = "anime"), t("3")))
        assertEquals(listOf("Anime", "J-Pop", UNKNOWN_GENRE), genres.map { it.name })
        assertEquals(2, genres.first { it.name == "Anime" }.trackCount)
    }

    @Test fun groupsAreSortedIgnoringCase() {
        val names = groupAlbums(listOf(t("1", "a", "beta"), t("2", "a", "Alpha"), t("3", "a", "gamma"))).map { it.title }
        assertEquals(listOf("Alpha", "beta", "gamma"), names)
    }

    @Test fun bestQualityOfEmptyIsStandard() = assertEquals(AudioQuality.Standard, bestQuality(emptyList()))

    private fun doc(path: String) =
        "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3A" + path.replace("/", "%2F")

    @Test fun foldersGroupTracksByTheirDirectory() {
        val folders = groupFolders(
            listOf(
                t("b", uri = doc("Music/ABBA/02 b.flac")),
                t("a", uri = doc("Music/ABBA/01 a.flac")),
                t("c", uri = doc("Music/Coolio/01 c.flac")),
            ),
        )
        assertEquals(listOf("ABBA", "Coolio"), folders.map { it.name })
        assertEquals("Internal storage/Music/ABBA", folders[0].path)
        assertEquals(2, folders[0].trackCount)
    }

    @Test fun trackWithoutDocumentUriGoesToUnknownFolder() =
        assertEquals(UNKNOWN_FOLDER, groupFolders(listOf(t("x")))[0].path)
}
