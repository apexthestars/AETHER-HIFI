package com.aether.hifi.core.common

import kotlinx.coroutines.flow.Flow

data class PlaylistEntry(val entryId: Long, val trackUri: String)

data class Playlist(val id: Long, val name: String, val entries: List<PlaylistEntry>)

/** Everything the user has built on top of the scanned library. Tracks are referenced by their file URI. */
data class UserSnapshot(
    val favorites: Set<String> = emptySet(),
    val playlists: List<Playlist> = emptyList(),
    val recentUris: List<String> = emptyList(),
    val mostPlayedUris: List<String> = emptyList(),
)

interface UserLibraryRepository {
    val snapshot: Flow<UserSnapshot>
    suspend fun setFavorite(trackUri: String, favorite: Boolean)
    suspend fun createPlaylist(name: String): Long
    suspend fun deletePlaylist(id: Long)
    suspend fun addToPlaylist(playlistId: Long, trackUri: String)
    suspend fun removeFromPlaylist(entryId: Long)

    /** Counts one play and stamps the time. Called when a track starts. */
    suspend fun recordPlay(trackUri: String)
}
