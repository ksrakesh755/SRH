package com.shrinkit.data

import android.graphics.Bitmap
import android.net.Uri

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

enum class PdfCompressionStrategy(val description: String) {
    RE_COMPRESS("Re-compress with full compression"),
    STRIP_METADATA("Strip metadata and re-compress"),
    COMPRESS_IMAGES("Compress embedded images"),
    AGGRESSIVE("Aggressive compression"),
    FINAL("Final attempt - minimal quality")
}

enum class CompressionStage(val label: String, val progressWeight: Int) {
    ANALYZING("Analyzing file...", 5),
    COPYING_INPUT("Preparing input file...", 10),
    RE_COMPRESSING("Re-compressing PDF...", 25),
    STRIPPING_METADATA("Removing metadata...", 40),
    COMPRESSING_IMAGES("Compressing images...", 60),
    AGGRESSIVE("Applying aggressive compression...", 80),
    FINALIZING("Finalizing output...", 90),
    DONE("Done", 100)
}

typealias CompressionProgressCallback = (CompressionStage) -> Unit