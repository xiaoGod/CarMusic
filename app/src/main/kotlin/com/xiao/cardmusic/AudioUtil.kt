package com.xiao.cardmusic

import android.content.Context
import android.media.MediaMetadataRetriever
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

object AudioUtil {

    /**
     * 从 MP3 文件中提取内嵌的专辑封面
     */
    fun getCoverFromAssets(context: Context, fileName: String): Bitmap? {
        val retriever = MediaMetadataRetriever()
        var bitmap: Bitmap?=null
        try {
            // 使用 AssetManager 打开文件描述符
            val fd = context.assets.openFd(fileName)
            retriever.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)

            val artBytes = retriever.embeddedPicture
            if (artBytes != null) {
                bitmap=BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size)
                saveCoverToCache(context,bitmap,fileName)
                return bitmap
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            retriever.release()
        }
        return null
    }



    fun saveCoverToCache(context: Context, bitmap: Bitmap, fileName: String): Uri {
        val cacheFile = File(context.cacheDir, "cover_$fileName.jpg")
        if (cacheFile.exists()) {
            return Uri.fromFile(cacheFile)
        }
        FileOutputStream(cacheFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        // 获取缓存文件的 Uri
        return Uri.fromFile(cacheFile)
    }
}