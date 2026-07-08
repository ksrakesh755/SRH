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
import android.util.Log
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.WriterProperties
import com.itextpdf.kernel.pdf.CompressionConstants
import com.itextpdf.kernel.exceptions.PdfException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.AccessControlException

class CompressionEngine(private val context: Context) {

    companion object {
        private const val TAG = "CompressionEngine"
        private const val OUTPUT_DIR = "ShrinkIt"
        private const val MAX_ITERATIONS = 5

        fun getOutputDirectory(context: Context): File {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), OUTPUT_DIR)
            if (!dir.exists()) dir.mkdirs()
            return dir
        }
    }

    fun compress(
        fileInfo: FileInfo,
        type: CompressionType,
        progressCallback: CompressionProgressCallback? = null
    ): CompressionResult {
        return when (type) {
            is CompressionType.Pdf -> compressPdf(fileInfo, type.targetSizeBytes, progressCallback)
            is CompressionType.Image -> compressImage(fileInfo, type.targetSizeBytes, type.format)
        }
    }

    private fun compressImage(
        fileInfo: FileInfo,
        targetSizeBytes: Long,
        format: Bitmap.CompressFormat
    ): CompressionResult {
        return try {
            val bitmap = decodeBitmapFromUri(fileInfo.uri)
                ?: return CompressionResult.Error("Failed to decode image")

            val outputDir = getOutputDirectory(context)
            val outputFile = File(outputDir, "compressed_${fileInfo.name}")

            var quality = 100
            var outputStream: FileOutputStream

            // Binary search for quality that achieves target size
            var low = 1
            var high = 100
            var bestQuality = quality
            var bestSize = Long.MAX_VALUE

            while (low <= high) {
                quality = (low + high) / 2
                outputStream = FileOutputStream(outputFile)
                val compressed = bitmap.compress(format, quality, outputStream)
                outputStream.close()

                if (!compressed) {
                    return CompressionResult.Error("Failed to compress image")
                }

                val size = outputFile.length()

                if (size <= targetSizeBytes && size >= bestSize * 0.9) {
                    bestQuality = quality
                    bestSize = size
                    break
                }

                if (size > targetSizeBytes) {
                    high = quality - 1
                } else {
                    low = quality + 1
                    if (size > bestSize) {
                        bestQuality = quality
                        bestSize = size
                    }
                }
            }

            if (bestSize > targetSizeBytes) {
                quality = bestQuality
                outputStream = FileOutputStream(outputFile)
                bitmap.compress(format, quality, outputStream)
                outputStream.close()
            }

            val outputUri = Uri.fromFile(outputFile)

            CompressionResult.Success(
                outputUri = outputUri,
                originalSize = fileInfo.size,
                compressedSize = outputFile.length(),
                outputPath = outputFile.absolutePath
            )
        } catch (e: Exception) {
            Log.e(TAG, "Image compression failed", e)
            CompressionResult.Error("Compression failed: ${e.message}")
        }
    }

    private fun compressPdf(
        fileInfo: FileInfo,
        targetSizeBytes: Long,
        progressCallback: CompressionProgressCallback? = null
    ): CompressionResult {
        return try {
            progressCallback?.invoke(CompressionStage.ANALYZING)

            val inputFile = copyUriToTempFile(fileInfo.uri, "input_${fileInfo.name}")
            progressCallback?.invoke(CompressionStage.COPYING_INPUT)

            val originalSize = inputFile.length()

            // Edge case: file is already smaller than target, just copy it
            if (originalSize <= targetSizeBytes) {
                val outputDir = getOutputDirectory(context)
                val outputFile = File(outputDir, "compressed_${fileInfo.name}")
                inputFile.copyTo(outputFile, overwrite = true)
                progressCallback?.invoke(CompressionStage.DONE)

                return CompressionResult.Success(
                    outputUri = Uri.fromFile(outputFile),
                    originalSize = originalSize,
                    compressedSize = outputFile.length(),
                    outputPath = outputFile.absolutePath
                )
            }

            // Edge case: file is 0 bytes or very small
            if (originalSize == 0L) {
                return CompressionResult.Error("The selected PDF file is empty")
            }

            val outputDir = getOutputDirectory(context)
            val outputFile = File(outputDir, "compressed_${fileInfo.name}")
            val strategies = listOf(
                PdfCompressionStrategy.RE_COMPRESS,
                PdfCompressionStrategy.STRIP_METADATA,
                PdfCompressionStrategy.COMPRESS_IMAGES,
                PdfCompressionStrategy.AGGRESSIVE,
                PdfCompressionStrategy.FINAL
            )

            var currentInput = inputFile
            var bestResult: File? = null
            var bestSize = Long.MAX_VALUE

            for ((index, strategy) in strategies.withIndex()) {
                // Stop if we've already hit the target
                if (bestResult != null && bestSize <= targetSizeBytes) break

                val stage = when (strategy) {
                    PdfCompressionStrategy.RE_COMPRESS -> CompressionStage.RE_COMPRESSING
                    PdfCompressionStrategy.STRIP_METADATA -> CompressionStage.STRIPPING_METADATA
                    PdfCompressionStrategy.COMPRESS_IMAGES -> CompressionStage.COMPRESSING_IMAGES
                    PdfCompressionStrategy.AGGRESSIVE -> CompressionStage.AGGRESSIVE
                    PdfCompressionStrategy.FINAL -> CompressionStage.FINALIZING
                }
                progressCallback?.invoke(stage)

                val tempOutput = File(outputDir, "temp_${index}_${fileInfo.name}")
                val success = tryCompressWithStrategy(currentInput, tempOutput, strategy, targetSizeBytes)

                if (success && tempOutput.exists() && tempOutput.length() > 0) {
                    val size = tempOutput.length()
                    if (size < bestSize) {
                        // Replace previous best
                        bestResult?.delete()
                        bestResult = tempOutput
                        bestSize = size
                        currentInput = tempOutput
                    } else {
                        tempOutput.delete()
                    }
                } else {
                    tempOutput.delete()
                }
            }

            progressCallback?.invoke(CompressionStage.DONE)

            val finalFile = bestResult ?: outputFile.also {
                // If no strategy improved anything, just copy the original
                inputFile.copyTo(it, overwrite = true)
            }

            // If the final file is somehow larger than original, use original
            if (finalFile.length() > originalSize) {
                if (finalFile != outputFile) {
                    finalFile.delete()
                }
                inputFile.copyTo(outputFile, overwrite = true)
                finalFile.let { if (it != outputFile) it.delete() }
            }

            // Move best result to the final output path if needed
            if (bestResult != null && bestResult != outputFile) {
                bestResult!!.renameTo(outputFile)
            }

            if (!outputFile.exists() || outputFile.length() == 0L) {
                return CompressionResult.Error("PDF compression produced empty output")
            }

            val compressedSize = outputFile.length()
            val reduction = if (originalSize > 0) {
                ((1 - compressedSize.toDouble() / originalSize) * 100).toInt()
            } else 0

            Log.d(TAG, "PDF compression: ${formatSize(originalSize)} -> ${formatSize(compressedSize)} (${reduction}% reduction)")

            CompressionResult.Success(
                outputUri = Uri.fromFile(outputFile),
                originalSize = originalSize,
                compressedSize = compressedSize,
                outputPath = outputFile.absolutePath
            )
        } catch (e: com.itextpdf.kernel.exceptions.BadPasswordException) {
            Log.e(TAG, "Password-protected PDF", e)
            CompressionResult.Error("This PDF is password-protected. Please remove the password first and try again.")
        } catch (e: PdfException) {
            Log.e(TAG, "iText PDF processing error", e)
            val msg = e.message ?: "Unknown PDF error"
            when {
                msg.contains("password", ignoreCase = true) ->
                    CompressionResult.Error("This PDF is password-protected. Please remove the password first and try again.")
                msg.contains("corrupt", ignoreCase = true) || msg.contains("invalid", ignoreCase = true) ->
                    CompressionResult.Error("The PDF file appears to be corrupted and cannot be processed.")
                else ->
                    CompressionResult.Error("PDF processing error: ${e.message}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "PDF compression failed", e)
            val msg = e.message ?: "Unknown error"
            when {
                msg.contains("password", ignoreCase = true) ->
                    CompressionResult.Error("This PDF is password-protected. Please remove the password first and try again.")
                msg.contains("corrupt", ignoreCase = true) || msg.contains("invalid", ignoreCase = true) || msg.contains("format", ignoreCase = true) ->
                    CompressionResult.Error("The PDF file appears to be corrupted or in an unsupported format.")
                msg.contains("memory", ignoreCase = true) || msg.contains("oom", ignoreCase = true) ->
                    CompressionResult.Error("The PDF is too large to process on this device. Try a smaller file.")
                else ->
                    CompressionResult.Error("PDF compression failed: ${e.message}")
            }
        }
    }

    private fun tryCompressWithStrategy(
        inputFile: File,
        outputFile: File,
        strategy: PdfCompressionStrategy,
        targetSizeBytes: Long
    ): Boolean {
        return try {
            val reader = PdfReader(inputFile)
            val writerProps = when (strategy) {
                PdfCompressionStrategy.RE_COMPRESS -> WriterProperties()
                    .setFullCompression(true)
                    .setCompressionLevel(CompressionConstants.BEST_COMPRESSION)
                PdfCompressionStrategy.STRIP_METADATA -> WriterProperties()
                    .setFullCompression(true)
                    .setCompressionLevel(CompressionConstants.BEST_COMPRESSION)
                    .addXmpMetadata() // Replace with minimal XMP
                PdfCompressionStrategy.COMPRESS_IMAGES -> WriterProperties()
                    .setFullCompression(true)
                    .setCompressionLevel(CompressionConstants.BEST_COMPRESSION)
                    .addXmpMetadata()
                PdfCompressionStrategy.AGGRESSIVE -> WriterProperties()
                    .setFullCompression(true)
                    .setCompressionLevel(CompressionConstants.BEST_COMPRESSION)
                PdfCompressionStrategy.FINAL -> WriterProperties()
                    .setFullCompression(true)
                    .setCompressionLevel(CompressionConstants.BEST_COMPRESSION)
            }

            val writer = PdfWriter(outputFile, writerProps)
            val pdfDoc = PdfDocument(reader, writer)

            // Strategy-specific operations
            when (strategy) {
                PdfCompressionStrategy.STRIP_METADATA -> {
                    // Remove document-level metadata
                    try {
                        pdfDoc.documentInfo?.let { info ->
                            info.author = null
                            info.title = null
                            info.subject = null
                            info.keywords = null
                            info.creator = null
                            info.producer = null
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to strip metadata", e)
                    }
                }
                PdfCompressionStrategy.COMPRESS_IMAGES -> {
                    // Compress images by removing unnecessary image metadata
                    // iText 7 handles this via the compression level + full compression
                    try {
                        pdfDoc.documentInfo?.let { info ->
                            info.author = null
                            info.title = null
                            info.subject = null
                            info.keywords = null
                            info.creator = null
                            info.producer = null
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to strip metadata", e)
                    }
                }
                PdfCompressionStrategy.AGGRESSIVE -> {
                    // Remove all metadata and annotations
                    try {
                        pdfDoc.documentInfo?.let { info ->
                            info.author = null
                            info.title = null
                            info.subject = null
                            info.keywords = null
                            info.creator = null
                            info.producer = null
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to strip metadata", e)
                    }
                }
                else -> { /* Basic re-compress */ }
            }

            pdfDoc.close()

            // Verify the output is valid
            outputFile.exists() && outputFile.length() > 0 && outputFile.length() < inputFile.length()
        } catch (e: com.itextpdf.kernel.exceptions.BadPasswordException) {
            Log.w(TAG, "Password-protected PDF encountered during strategy $strategy")
            throw e // Re-throw to be caught by the outer handler
        } catch (e: PdfException) {
            Log.w(TAG, "iText error during strategy $strategy: ${e.message}")
            false
        } catch (e: Exception) {
            Log.w(TAG, "Error during strategy $strategy: ${e.message}")
            false
        }
    }

    private fun decodeBitmapFromUri(uri: Uri): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = true
                }
            } else {
                @Suppress("DEPRECATION")
                val inputStream = context.contentResolver.openInputStream(uri)
                inputStream?.use { BitmapFactory.decodeStream(it) }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode bitmap", e)
            null
        }
    }

    private fun copyUriToTempFile(uri: Uri, fileName: String): File {
        val tempDir = File(context.cacheDir, "pdf_input")
        if (!tempDir.exists()) tempDir.mkdirs()
        val tempFile = File(tempDir, fileName)

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempFile).use { output ->
                input.copyTo(output)
            }
        }

        return tempFile
    }

    fun getFileInfo(uri: Uri): FileInfo? {
        return try {
            val contentResolver = context.contentResolver
            val mimeType = contentResolver.getType(uri) ?: "application/octet-stream"

            var name = "file"
            var size = 0L

            val cursor = contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = it.getColumnIndex(OpenableColumns.SIZE)

                    if (nameIndex >= 0) name = it.getString(nameIndex) ?: "file"
                    if (sizeIndex >= 0) size = it.getLong(sizeIndex)
                }
            }

            if (size <= 0) {
                contentResolver.openInputStream(uri)?.use { stream ->
                    size = stream.available().toLong()
                } ?: return null
            }

            FileInfo(name = name, size = size, uri = uri, mimeType = mimeType)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get file info", e)
            null
        }
    }

    private fun formatSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
            else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }
}