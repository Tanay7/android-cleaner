package io.github.tanay7.cleaner.sys

import android.content.ActivityNotFoundException
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import io.github.tanay7.cleaner.core.Guard
import java.io.File
import java.io.FileNotFoundException

/**
 * Hands one file in shared storage to the app you choose, read only, to open or share it (Android doesn't allow
 * file:// links between apps). Not exported: only a link the app grants can be read, and only for a file inside a
 * storage volume.
 */
class FileShare : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun fileOf(uri: Uri): File {
        val segs = uri.pathSegments
        if (segs.size < 2 || segs[0] != "f") throw FileNotFoundException("not a file link")
        val path = Guard.clean("/" + segs.drop(1).joinToString("/")) ?: throw FileNotFoundException("bad path")
        val ctx = context ?: throw FileNotFoundException("no context")
        if (Guard(Storage.volumes(ctx).map { it.path }).relOf(path) == null) throw FileNotFoundException("outside storage")
        val f = File(path)
        if (!f.isFile) throw FileNotFoundException(path)
        return f
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = fileOf(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val c = MatrixCursor(cols, 1)
        c.addRow(cols.map { col ->
            when (col) {
                OpenableColumns.DISPLAY_NAME -> f.name
                OpenableColumns.SIZE -> f.length()
                else -> null
            }
        })
        return c
    }

    override fun getType(uri: Uri): String = mimeOf(uri.lastPathSegment.orEmpty())

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("read only")
        return ParcelFileDescriptor.open(fileOf(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        fun uri(ctx: Context, path: String): Uri {
            val b = Uri.Builder().scheme("content").authority(ctx.packageName + ".files").appendPath("f")
            for (s in path.split('/')) if (s.isNotEmpty()) b.appendPath(s)
            return b.build()
        }

        fun mimeOf(name: String): String {
            val ext = name.substringAfterLast('.', "").lowercase()
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }

        /** Opens the file in the app you choose; false if no app can. */
        fun open(ctx: Context, path: String): Boolean = try {
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(ctx, path), mimeOf(path)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(i, "Open with"))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }

        fun share(ctx: Context, path: String): Boolean = try {
            val i = Intent(Intent.ACTION_SEND).setType(mimeOf(path)).putExtra(Intent.EXTRA_STREAM, uri(ctx, path))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(i, "Share"))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
