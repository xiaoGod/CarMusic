package com.xiao.cardmusic.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

object ArtworkRepository {
    private val memoryCache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun loadArtwork(context: Context, assetPath: String, reqSizePx: Int): Bitmap? {
        val appContext = context.applicationContext
        val safeSize = reqSizePx.coerceAtLeast(MIN_ARTWORK_SIZE_PX)
        val cacheKey = "${assetPath.hashCode()}_$safeSize"
        memoryCache.get(cacheKey)?.let { return it }

        return withContext(Dispatchers.IO) {
            memoryCache.get(cacheKey)?.let { return@withContext it }
            val diskFile = File(appContext.cacheDir, "artwork_$cacheKey.jpg")
            val bitmap = if (diskFile.exists()) {
                BitmapFactory.decodeFile(diskFile.absolutePath)
            } else {
                extractArtwork(appContext, assetPath, safeSize)?.also { decoded ->
                    runCatching {
                        FileOutputStream(diskFile).use { stream ->
                            decoded.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
                        }
                    }
                }
            }
            bitmap?.also { memoryCache.put(cacheKey, it) }
        }
    }

    private fun extractArtwork(context: Context, assetPath: String, reqSizePx: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            context.assets.openFd(assetPath).use { fd ->
                retriever.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                val artBytes = retriever.embeddedPicture ?: return null
                decodeSampledBitmap(artBytes, reqSizePx)
            }
        } catch (_: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    private fun decodeSampledBitmap(bytes: ByteArray, reqSizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val sampleSize = calculateInSampleSize(bounds, reqSizePx, reqSizePx)
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = false
            inSampleSize = sampleSize
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
        var inSampleSize = 1
        val height = max(options.outHeight, 1)
        val width = max(options.outWidth, 1)
        while (height / inSampleSize >= reqHeight * 2 && width / inSampleSize >= reqWidth * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private const val MIN_ARTWORK_SIZE_PX = 96
    private const val JPEG_QUALITY = 82
}
