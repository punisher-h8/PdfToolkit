package com.wisam.pdftoolkit

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale
import java.util.UUID

/** An error whose message is a localized string resource and can be shown directly to the user. */
class UserError(@StringRes val res: Int) : Exception()

/** A PDF copied into the app cache, with its page count and (optional) password. */
class PdfSource(
    val file: File,
    val name: String,
    val pages: Int,
    val password: String = "",
)

object Files {

    fun outRoot(ctx: Context): File = File(ctx.cacheDir, "out").also { it.mkdirs() }

    /** Folder for scanned page images (shared through the FileProvider with the camera app). */
    fun scanDir(ctx: Context): File = File(ctx.cacheDir, "scan").also { it.mkdirs() }

    /** A fresh sub-folder for the results of one operation. */
    fun newJobDir(ctx: Context): File =
        File(outRoot(ctx), System.currentTimeMillis().toString() + "_" + (0..999).random()).also { it.mkdirs() }

    /** Remove results and temporary copies older than one day. */
    fun cleanup(ctx: Context) {
        val limit = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        listOf("out", "in", "plain", "scan").forEach { dir ->
            File(ctx.cacheDir, dir).listFiles()?.forEach { f ->
                if (f.lastModified() < limit) f.deleteRecursively()
            }
        }
    }

    fun displayName(ctx: Context, uri: Uri): String {
        var name: String? = null
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0)
            }
        } catch (_: Exception) {
        }
        return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "document.pdf"
    }

    /** Copies the content behind [uri] into the cache so that it can be opened as a normal file. */
    fun copyToCache(ctx: Context, uri: Uri): File {
        val dir = File(ctx.cacheDir, "in").also { it.mkdirs() }
        val f = File(dir, UUID.randomUUID().toString() + ".pdf")
        val input = ctx.contentResolver.openInputStream(uri) ?: throw UserError(R.string.err_open_file)
        input.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return f
    }

    fun baseName(name: String): String {
        val n = name.substringBeforeLast('.', name)
        return n.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "document" }
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb)
        return String.format(Locale.US, "%.1f MB", kb / 1024.0)
    }

    fun mimeOf(f: File): String = when (f.extension.lowercase()) {
        "pdf" -> "application/pdf"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "txt" -> "text/plain"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        else -> "application/octet-stream"
    }

    fun uriFor(ctx: Context, f: File): Uri =
        FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)

    /** Saves the files to Downloads/PDF Toolkit. Returns how many were saved. */
    fun saveToDownloads(ctx: Context, files: List<File>): Int {
        var saved = 0
        for (f in files) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, f.name)
                put(MediaStore.Downloads.MIME_TYPE, mimeOf(f))
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/PDF Toolkit")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val target = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: continue
            try {
                resolver.openOutputStream(target)?.use { o -> f.inputStream().use { it.copyTo(o) } }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(target, values, null, null)
                saved++
            } catch (e: Exception) {
                resolver.delete(target, null, null)
            }
        }
        return saved
    }

    fun share(ctx: Context, files: List<File>) {
        if (files.isEmpty()) return
        val uris = ArrayList(files.map { uriFor(ctx, it) })
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mimeOf(files[0])
                putExtra(Intent.EXTRA_STREAM, uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = if (files.all { it.extension.equals("pdf", true) }) "application/pdf" else "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun open(ctx: Context, f: File): Boolean {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uriFor(ctx, f), mimeOf(f))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            ctx.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }
}
