package com.tk.dosyoneticisi

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import java.io.File

object DeviceStorage {
    fun permitted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    fun roots(context: Context): List<File> {
        val primary = Environment.getExternalStorageDirectory()
        val candidates = mutableListOf(primary)
        if (Build.VERSION.SDK_INT >= 30) {
            val manager = context.getSystemService(StorageManager::class.java)
            manager.storageVolumes.mapNotNull { it.directory }.forEach { candidates.add(it) }
        } else {
            context.getExternalFilesDirs(null).filterNotNull().forEach { f ->
                f.parentFile?.parentFile?.parentFile?.parentFile?.let { candidates.add(it) }
            }
        }
        return candidates.mapNotNull { runCatching { it.canonicalFile }.getOrNull() }
            .distinct().filter { it == primary || it.isDirectory }.ifEmpty { listOf(primary) }
    }
    fun engine(context: Context, file: File): FileEngine {
        val canonical = file.absoluteFile.toPath().normalize()
        val root = roots(context).filter { canonical.startsWith(it.toPath()) }
            .maxByOrNull { it.path.length } ?: error("Bu depolama alanına erişilemiyor")
        return FileEngine(root)
    }
}
