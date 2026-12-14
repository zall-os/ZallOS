package dev.zall.os

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Entrega a ROM como content:// para emuladores que não aceitam caminho de arquivo (PPSSPP, melonDS…).
 * Só serve arquivos que estejam dentro de uma pasta "Roms", e só para quem recebeu a permissão no Intent.
 */
class RomProvider : ContentProvider() {
    companion object {
        const val AUTH = "dev.zall.os.roms"
        fun uri(path: String): Uri = Uri.parse("content://$AUTH/" + Uri.encode(path))
    }

    private fun file(u: Uri): File {
        val f = File(Uri.decode(u.encodedPath.orEmpty().removePrefix("/"))).canonicalFile
        if (!f.path.contains("/Roms/", ignoreCase = true) || !f.isFile) throw FileNotFoundException(u.toString())
        return f
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = "application/octet-stream"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val f = file(uri)
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any>(f.name, f.length())) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
