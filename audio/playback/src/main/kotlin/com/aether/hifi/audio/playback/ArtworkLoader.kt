package com.aether.hifi.audio.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.palette.graphics.Palette
import com.aether.hifi.core.common.Artwork
import com.aether.hifi.core.common.ArtworkProvider
import com.aether.hifi.core.common.Track
import com.aether.hifi.core.common.groupArtist
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Reads artwork embedded in the audio file. Folder images (cover.jpg) are not read yet. */
class ArtworkLoader(private val context: Context) : ArtworkProvider {

    private val cache = LruCache<Long, Artwork>(6)
    private val noArtwork = HashSet<Long>()

    private val thumbCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val thumbMisses = HashSet<String>()
    private val thumbGate = Semaphore(3) // list scrolling must not start dozens of file reads at once
    private val coverDir: File by lazy { File(context.cacheDir, "covers").apply { mkdirs() } }

    override suspend fun thumbnail(track: Track, sizePx: Int): Bitmap? {
        val key = thumbKey(track)
        thumbCache.get(key)?.let { return it }
        if (synchronized(thumbMisses) { key in thumbMisses }) return null
        return thumbGate.withPermit {
            withContext(Dispatchers.IO) {
                thumbCache.get(key)?.let { return@withContext it }
                val file = File(coverDir, "${sha1(key)}_$sizePx.jpg")
                if (file.isFile) {
                    BitmapFactory.decodeFile(file.path)?.let {
                        thumbCache.put(key, it)
                        return@withContext it
                    }
                }
                val source = decode(track, sizePx)
                if (source == null) {
                    synchronized(thumbMisses) { thumbMisses += key }
                    return@withContext null
                }
                val scaled = scaleToFit(source, sizePx)
                try {
                    file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                } catch (e: Exception) {
                    file.delete()
                }
                thumbCache.put(key, scaled)
                scaled
            }
        }
    }

    private val _coverVersion = MutableStateFlow(0)
    override val coverVersion: StateFlow<Int> = _coverVersion.asStateFlow()
    private val playlistDir: File by lazy { File(context.filesDir, "playlist_covers").apply { mkdirs() } }

    private fun playlistFile(id: Long) = File(playlistDir, "$id.jpg")

    override fun hasPlaylistCover(playlistId: Long): Boolean = playlistFile(playlistId).isFile

    override suspend fun playlistCover(playlistId: Long, fallback: Track?, sizePx: Int): Bitmap? {
        val file = playlistFile(playlistId)
        if (file.isFile) {
            val key = "pl$playlistId@${_coverVersion.value}@$sizePx"
            thumbCache.get(key)?.let { return it }
            val bitmap = withContext(Dispatchers.IO) { decodeSampled(file, sizePx) }
            if (bitmap != null) {
                thumbCache.put(key, bitmap)
                return bitmap
            }
        }
        return fallback?.let { thumbnail(it, sizePx) }
    }

    override suspend fun setPlaylistCover(playlistId: Long, imageUri: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val uri = Uri.parse(imageUri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext false
            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / (sample * 2) >= 768) sample *= 2
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@withContext false
            val scaled = scaleToFit(decoded, 768)
            playlistFile(playlistId).outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            _coverVersion.value += 1
            true
        } catch (e: Exception) {
            false
        }
    }

    override fun removePlaylistCover(playlistId: Long) {
        playlistFile(playlistId).delete()
        _coverVersion.value += 1
    }

    private fun decodeSampled(file: File, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / (sample * 2) >= maxSide) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun thumbKey(track: Track): String {
        val album = track.album?.trim()?.lowercase()
        return if (album.isNullOrEmpty()) "t${track.id}" else "${track.groupArtist().lowercase()}|$album"
    }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun scaleToFit(src: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= maxSide) return src
        val f = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(
            src,
            (src.width * f).toInt().coerceAtLeast(1),
            (src.height * f).toInt().coerceAtLeast(1),
            true,
        )
    }

    override suspend fun load(track: Track, maxSizePx: Int): Artwork? = withContext(Dispatchers.Default) {
        cache.get(track.id)?.let { return@withContext it }
        if (track.id in noArtwork) return@withContext null
        val bitmap = decode(track, maxSizePx)
        if (bitmap == null) {
            synchronized(noArtwork) { noArtwork += track.id }
            return@withContext null
        }
        val palette = Palette.from(bitmap).maximumColorCount(16).generate()
        val swatch = palette.darkMutedSwatch ?: palette.mutedSwatch ?: palette.darkVibrantSwatch ?: palette.dominantSwatch
        Artwork(bitmap, swatch?.rgb).also { cache.put(track.id, it) }
    }

    override suspend fun jpegBytes(track: Track, maxSizePx: Int): ByteArray? = withContext(Dispatchers.Default) {
        val bitmap = decode(track, maxSizePx) ?: return@withContext null
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray()
        }
    }

    private fun decode(track: Track, maxSizePx: Int): Bitmap? {
        val bytes = try {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, Uri.parse(track.uri))
                r.embeddedPicture
            } finally {
                r.release()
            }
        } catch (e: Exception) {
            null
        } ?: return null

        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / (sample * 2) >= maxSizePx) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (e: Exception) {
            null
        }
    }
}
