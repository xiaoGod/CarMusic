package com.xiao.cardmusic

import android.content.Context
import android.media.MediaMetadataRetriever
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

object AudioUtil {

    /**
     * 从 MP3 文件中提取内嵌的专辑封面
     */
    fun getCoverFromAssetsWithCache(context: Context, fileName: String): Bitmap? {
        // 1. 清洗文件名，防止带斜杠的路径导致创建文件失败
        val safeFileName = fileName.replace("/", "_").replace(".mp3", "")
        val cacheFile = File(context.cacheDir, "cover_$safeFileName.jpg")

        // ================= [第一步：查缓存] =================
        // 如果缓存文件已经存在，直接从本地存储里读出来返回，跳过解析 MP3 的昂贵操作
        if (cacheFile.exists()) {
            return BitmapFactory.decodeFile(cacheFile.absolutePath)
        }

        // ================= [第二步：抠原图并保存] =================
        val retriever = MediaMetadataRetriever()
        try {
            context.assets.openFd(fileName).use { fd ->
                retriever.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)

                // 拿到原汁原味的图片字节流
                val artBytes = retriever.embeddedPicture

                if (artBytes != null) {
                    // 【黑科技极速保存】：直接把字节流塞进文件，不经过任何 Bitmap 转换！
                    FileOutputStream(cacheFile).use { fos ->
                        fos.write(artBytes)
                    }

                    // 保存完之后，再转成 Bitmap 返回给当前的 UI 显示
                    return BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            retriever.release() // 永远别忘了释放底层 C++ 资源
        }

        // 如果 MP3 本身就没封面，返回 null
        return null
    }

    /**
     * 从 Assets 提取封面，带本地文件缓存
     * 返回原汁原味的 ByteArray
     */
     fun getCoverUriFromAssetsWithCache(context: Context, fileName: String): Uri? {
        val safeFileName = fileName.replace("/", "_").replace(".mp3", "").hashCode().toString().replace("-","")

        // 最终的缓存文件名变成了类似 "cover_123456789.jpg"

        val cacheFile = File(context.cacheDir, "cover_$safeFileName.jpg")

        // 如果文件不存在，就去 MP3 里抠出来存进去
        if (!cacheFile.exists()) {
            val retriever = MediaMetadataRetriever()
            try {
                context.assets.openFd(fileName).use { fd ->
                    retriever.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                    val artBytes = retriever.embeddedPicture
                    if (artBytes != null) {
                        FileOutputStream(cacheFile).use { fos -> fos.write(artBytes) }
                    } else {
                        return null // 没图
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                return null
            } finally {
                retriever.release()
            }
        }
      var url=  FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            cacheFile
        )
        Log.e("uri====",url.toString())
        // ================= [最核心的一步] =================
        // 不要返回 file://，而是使用 FileProvider 生成带有跨进程读取权限的 content:// Uri
        return url
    }


    /**
     * 专为车机 Launcher 优化的图片压缩方法
     * 将高清大图的 ByteArray 压缩成 300x300 的安全大小，防止 Binder 传输超限
     */
    fun getSafeArtworkData(artBytes: ByteArray, reqSize: Int = 300): ByteArray {
        // 1. 只读边界，不读内容，避免 OOM
        val options = BitmapFactory.Options()
        options.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size, options)

        // 2. 计算缩放比例
        options.inSampleSize = calculateInSampleSize(options, reqSize, reqSize)

        // 3. 真正解码并缩小图片
        options.inJustDecodeBounds = false
        val scaledBitmap = BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size, options)

        // 4. 重新转回 ByteArray 准备跨进程发送
        val stream = ByteArrayOutputStream()
        // 使用 JPEG 格式并压缩质量到 80%，极大地减小体积
        scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 80, stream)
        val safeBytes = stream.toByteArray()
        scaledBitmap.recycle()

        return safeBytes
    }

    private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
        val (height: Int, width: Int) = options.outHeight to options.outWidth
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight: Int = height / 2
            val halfWidth: Int = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

}