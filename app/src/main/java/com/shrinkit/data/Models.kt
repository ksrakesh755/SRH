package com.shrinkit.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

sealed class CompressionResult {
    data class Success(val outputUri: Uri, val originalSize: Long, val compressedSize: Long, val outputPath: String) : CompressionResult()
    data class Error(val message: String) : CompressionResult()
}

data class FileInfo(
    val name: String,
    val size: Long,
    val uri: Uri,
    val mimeType: String
) {
    val isPdf: Boolean get() = mimeType == "application/pdf" || name.endsWith(".pdf", ignoreCase = true)
    val isImage: Boolean get() = mimeType.startsWith("image/") || imageExtensions.any { name.endsWith(it, ignoreCase = true) }

    companion object {
        private val imageExtensions = listOf(".jpg", ".jpeg", ".png", ".webp", ".bmp")
    }
}

sealed class CompressionType {
    data class Pdf(val targetSizeBytes: Long) : CompressionType()
    data class Image(val targetSizeBytes: Long, val format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG) : CompressionType()
}
