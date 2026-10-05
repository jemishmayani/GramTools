package com.insula.gramtools.core.storage

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** Image formats GramTools accepts. HEIF needs Android 9+, checked by the caller. */
enum class ImageFormat(val extension: String) { JPEG("jpg"), PNG("png"), WEBP("webp"), HEIF("heic") }

/** A photo copied into a project's assets folder, named by its content hash. */
data class StoredAsset(val sha256: String, val fileName: String, val format: ImageFormat, val isNew: Boolean)

class UnsupportedImageException(message: String) : IOException(message)

/**
 * Copies photos into a project's assets folder. Files are named by content hash, so adding the
 * same photo twice stores it once. Blocking: call off the main thread.
 */
object AssetStore {

    /** Detects the format from the file's first bytes, or null if unsupported. */
    fun sniff(header: ByteArray): ImageFormat? {
        fun at(i: Int) = header.getOrNull(i)?.toInt()?.and(0xFF) ?: -1
        fun ascii(from: Int, text: String) = text.indices.all { at(from + it) == text[it].code }
        return when {
            at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF -> ImageFormat.JPEG
            at(0) == 0x89 && ascii(1, "PNG") -> ImageFormat.PNG
            ascii(0, "RIFF") && ascii(8, "WEBP") -> ImageFormat.WEBP
            ascii(4, "ftyp") && listOf("heic", "heix", "hevc", "mif1", "msf1").any { ascii(8, it) } -> ImageFormat.HEIF
            else -> null
        }
    }

    /** Copies [input] into [assetsDir]. Throws [UnsupportedImageException] for unknown formats. */
    fun import(input: InputStream, assetsDir: File): StoredAsset {
        assetsDir.mkdirs()
        val tmp = File.createTempFile("import", ".tmp", assetsDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val header = ByteArray(16)
            var headerSize = 0
            tmp.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (headerSize < header.size) {
                        val take = minOf(n, header.size - headerSize)
                        System.arraycopy(buffer, 0, header, headerSize, take)
                        headerSize += take
                    }
                    digest.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                }
                out.fd.sync()
            }
            val format = sniff(header) ?: throw UnsupportedImageException("Unsupported image format")
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            val target = File(assetsDir, "$sha.${format.extension}")
            val isNew = !target.exists()
            if (isNew) {
                if (!tmp.renameTo(target)) throw IOException("Could not store image")
            }
            return StoredAsset(sha, target.name, format, isNew)
        } finally {
            tmp.delete()
        }
    }
}
