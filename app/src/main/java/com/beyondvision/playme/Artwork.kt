package com.beyondvision.playme

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Cover art: the picture embedded in a song file, read through MediaStore's thumbnail call and kept in memory.
 * Like the Windows app, an album's cover is the art of its first track.
 */
object ArtworkCache {
    private const val SIZE_PX = 384

    private val cache = object : LruCache<Long, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }

    /** Tracks known to have no picture, so they are not read again. */
    private val missing = HashSet<Long>()

    fun cached(id: Long): Bitmap? = cache.get(id)

    fun isMissing(id: Long): Boolean = synchronized(missing) { id in missing }

    suspend fun load(context: Context, track: Track): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(track.id)?.let { return@withContext it }
        if (isMissing(track.id)) return@withContext null
        try {
            context.contentResolver.loadThumbnail(LibraryRepository.uriOf(track), Size(SIZE_PX, SIZE_PX), null)
                .also { cache.put(track.id, it) }
        } catch (_: IOException) {
            synchronized(missing) { missing += track.id }
            null
        } catch (_: SecurityException) {
            null
        }
    }
}

@Composable
fun Artwork(track: Track?, modifier: Modifier = Modifier, fallback: ImageVector = PlayIcons.MusicNote) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(track?.id?.let { ArtworkCache.cached(it) }?.asImageBitmap(), track?.id) {
        // A reused row keeps the last song's picture in `value`: always start from this song's.
        value = track?.id?.let { ArtworkCache.cached(it) }?.asImageBitmap()
        if (track != null && value == null) value = ArtworkCache.load(context, track)?.asImageBitmap()
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val img = image
        if (img != null) {
            Image(img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                fallback, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(0.45f),
            )
        }
    }
}
