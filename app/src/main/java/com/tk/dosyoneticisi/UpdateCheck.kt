package com.tk.dosyoneticisi

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class TkUpdate(
    val version: String,
    val build: Long,
    val variant: String,
    val size: Long,
    val downloadUrl: String,
    val sha256: String
)

internal object UpdateCheck {
    private const val repo = "https://github.com/harbinet-ops/TK-Dosya-Yoneticisi"
    private const val manifest = "$repo/releases/latest/download/update.json"
    private val supported = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
    private val hex = Regex("[a-fA-F0-9]{64}")
    fun variant(abis: Array<String>): String? = when {
        "arm64-v8a" in abis -> "arm64"
        abis.any { it in supported } -> "universal"
        else -> null
    }
    @Suppress("DEPRECATION")
    fun installedBuild(context: Context): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }

    fun fetch(context: Context): TkUpdate? {
        val root = JSONObject(readManifest())
        require(root.getInt("schemaVersion") == 1 && root.getString("packageName") == context.packageName)
        val build = root.getLong("versionCode")
        if (build <= installedBuild(context)) return null
        val version = root.getString("versionName")
        require(Regex("[0-9]+(\\.[0-9]+){1,3}").matches(version))
        val tag = root.getString("tag")
        require(Regex("v[0-9]+(\\.[0-9]+){1,3}(-build-[0-9]+)?").matches(tag))
        val key = variant(Build.SUPPORTED_ABIS) ?: error("Bu işlemci için APK bulunamadı.")
        val apk = root.getJSONObject("apks").getJSONObject(key)
        val file = apk.getString("fileName")
        val expected = "TK-Dosya-Yoneticisi-$version-Build-$build-" +
            if (key == "arm64") "ARM64.apk" else "Universal.apk"
        require(file == expected)
        val sha = apk.getString("sha256")
        val bytes = apk.getLong("sizeBytes")
        require(hex.matches(sha) && bytes in 1L..1_000_000_000L)
        return TkUpdate(version, build, if (key == "arm64") "ARM64 (64 bit ARM)" else "Universal (geniş cihaz uyumluluğu)", bytes,
            "$repo/releases/download/$tag/$file", sha)
    }

    private fun trusted(url: URL): Boolean = url.protocol == "https" &&
        url.userInfo == null && (url.port == -1 || url.port == 443) &&
        (url.host == "github.com" || url.host.endsWith(".githubusercontent.com"))

    private fun readManifest(): String {
        var url = URL(manifest)
        repeat(6) {
            require(trusted(url))
            val connection = url.openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 7000
                connection.readTimeout = 7000
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("User-Agent", "TK-Dosya-Yoneticisi")
                val status = connection.responseCode
                if (status in 300..399) {
                    val location = connection.getHeaderField("Location") ?: error("Yönlendirme adresi eksik.")
                    url = URL(url, location)
                } else {
                    if (status != 200) error("Yayın dosyasına ulaşılamadı. Yayın henüz açık olmayabilir.")
                    val out = ByteArrayOutputStream()
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(4096)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (out.size() + count > 65_536) error("Güncelleme bilgisi çok büyük.")
                            out.write(buffer, 0, count)
                        }
                    }
                    return out.toString("UTF-8")
                }
            } finally {
                connection.disconnect()
            }
        }
        error("Güncelleme adresi yönlendirilemedi.")
    }
}
