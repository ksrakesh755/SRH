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
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.WriterProperties
import java.io.File
import java.io.FileOutputStream

class CompressionEngine(private val context: Context) {

    companion object {
        private const val TAG = "CompressionEngine"
        private const val OUTPUT_DIR = "ShrinkIt"

        fun getOutputDirectory(context: Context): File {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), OUTPUT_DIR)
            if (!dir.exists()) dir.mkdirs()
            return dir
        }
    }

    fun compress(fileInfo: FileInfo, type: CompressionType): CompressionResult {
        return when (type) {
            is CompressionType.Pdf -> compressPdf(fileInfo, type.targetSizeBytes)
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

            // If we couldn't hit target, use best found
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
        targetSizeBytes: Long
    ): CompressionResult {
        return try {
            val inputFile = copyUriToTempFile(fileInfo.uri, "input_${fileInfo.name}")
            val outputDir = getOutputDirectory(context)
            val outputFile = File(outputDir, "compressed_${fileInfo.name}")

            compressPdfWithIText(inputFile, outputFile, targetSizeBytes)

            if (!outputFile.exists() || outputFile.length() == 0L) {
                return CompressionResult.Error("PDF compression produced empty output")
            }

            CompressionResult.Success(
                outputUri = Uri.fromFile(outputFile),
                originalSize = fileInfo.size,
                compressedSize = outputFile.length(),
                outputPath = outputFile.absolutePath
            )
        } catch (e: Exception) {
            Log.e(TAG, "PDF compression failed", e)
            CompressionResult.Error("PDF compression failed: ${e.message}")
        }
    }

    private fun compressPdfWithIText(inputFile: File, outputFile: File, targetSizeBytes: Long) {
        // First pass: full compression mode
        val reader = PdfReader(inputFile)
        val writerProperties = WriterProperties().setFullCompression(true)
        val writer = PdfWriter(outputFile, writerProperties)
        val pdfDoc = PdfDocument(reader, writer)
        pdfDoc.close()

        // If still too large, try more aggressive compression
        if (outputFile.length() > targetSizeBytes) {
            val reader2 = PdfReader(inputFile)
            val outputFile2 = File(outputFile.parentFile, "compressed_v2_${outputFile.name}")

            val writer2Properties = WriterProperties()
                .setFullCompression(true)
                .setCompressionLevel(9)
            val writer2 = PdfWriter(outputFile2, writer2Properties)
            val pdfDoc2 = PdfDocument(reader2, writer2)
            pdfDoc2.close()

            if (outputFile2.exists() && outputFile2.length() < outputFile.length()) {
                outputFile2.renameTo(outputFile)
            } else {
                outputFile2.delete()
            }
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
}
