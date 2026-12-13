package com.hongpu.autosilent.features.linerpa

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * 只讀的檔案分享（類似 FileProvider，不額外加套件）：只分享 files/linerpa/ 底下的檔案，
 * 不對外公開（exported=false），只有收到暫時授權（FLAG_GRANT_READ_URI_PERMISSION）的 App 能讀。
 */
class LineFileProvider : ContentProvider() {
    companion object {
        fun authority(c: Context) = c.packageName + ".linerpa.files"
        fun uriFor(c: Context, f: File): Uri {
            val root = File(c.filesDir, "linerpa").canonicalFile
            val rel = f.canonicalFile.path.removePrefix(root.path).trimStart('/')
            return Uri.Builder().scheme("content").authority(authority(c)).encodedPath("/" + rel.split('/').joinToString("/") { Uri.encode(it) }).build()
        }
    }

    private fun fileFor(uri: Uri): File {
        val c = context ?: throw FileNotFoundException()
        val root = File(c.filesDir, "linerpa").canonicalFile
        val f = File(root, uri.path.orEmpty()).canonicalFile
        if (!f.path.startsWith(root.path + File.separator) || !f.isFile) throw FileNotFoundException()
        return f
    }

    override fun onCreate() = true
    override fun getType(uri: Uri): String = try { SafeName.guessMime(fileFor(uri).name) } catch (_: Exception) { "application/octet-stream" }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("read only")
        return ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = fileFor(uri)
        val cols = projection?.filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }?.toTypedArray()
            ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(cols, 1).apply { addRow(cols.map { if (it == OpenableColumns.SIZE) f.length() else f.name }) }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
