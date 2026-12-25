package com.tk.dosyoneticisi

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.zip.ZipFile

internal object ApkInstall {
    private const val MIME = "application/vnd.android.package-archive"

    fun prepare(context: Context, requested: File): Uri {
        val file = DeviceStorage.engine(context, requested).accessible(requested)
        if (!file.isFile || !file.canRead() || file.length() <= 0L ||
            file.extension.lowercase(Locale.ROOT) != "apk") {
            throw IOException("Okunabilir bir APK dosyası seçin.")
        }
        try {
            ZipFile(file).use { require(it.getEntry("AndroidManifest.xml") != null) }
        } catch (_: Exception) {
            throw IOException("APK geçersiz veya eksik indirilmiş. Dosyayı tekrar indirin.")
        }

        val authority = context.packageName + ".files"
        // Normal shared storage: no extra copy. Removable volumes may not be
        // covered by FileProvider; stage only the file the user tapped.
        try {
            return FileProvider.getUriForFile(context, authority, file)
        } catch (_: IllegalArgumentException) {
            val dir = File(context.cacheDir, "apk_install")
            if (!dir.exists() && !dir.mkdirs()) throw IOException("Geçici kurulum alanı oluşturulamadı.")
            val cutoff = System.currentTimeMillis() - 86_400_000L
            dir.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
            if (dir.usableSpace < file.length() + 4_194_304L) throw IOException("APK hazırlamak için yeterli boş alan yok.")
            val size = file.length()
            val modified = file.lastModified()
            val temp = File.createTempFile("tk-install-", ".apk", dir)
            try {
                file.copyTo(temp, overwrite = true)
                if (temp.length() != size || file.length() != size || file.lastModified() != modified)
                    throw IOException("APK hazırlama sırasında dosya değişti. Tekrar deneyin.")
                return FileProvider.getUriForFile(context, authority, temp)
            } catch (e: Exception) {
                temp.delete()
                throw e
            }
        }
    }

    @Suppress("DEPRECATION")
    fun intent(context: Context, uri: Uri, fallback: Boolean = false): Intent =
        Intent(if (fallback) Intent.ACTION_INSTALL_PACKAGE else Intent.ACTION_VIEW).apply {
            setDataAndType(uri, MIME)
            clipData = ClipData.newUri(context.contentResolver, "APK", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
}
