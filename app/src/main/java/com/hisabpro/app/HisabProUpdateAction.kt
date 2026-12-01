package com.hisabpro.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun HisabProUpdateAction() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var apkFile by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun install(file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            status = "HisabPro ko APK install karne ki permission dein. Android Settings khulega."
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            context.startActivity(settings)
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    IconButton(enabled = !busy, onClick = {
        busy = true
        status = "Update check ho raha hai…"
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val api = URL("https://api.github.com/repos/paharashik1/hisabpro/releases/latest")
                    val connection = (api.openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10000; readTimeout = 10000
                        setRequestProperty("Accept", "application/vnd.github+json")
                        setRequestProperty("User-Agent", "HisabPro-Android")
                    }
                    val release = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                    connection.disconnect()
                    val tag = release.optString("tag_name")
                    val latest = tag.removePrefix("v").toIntOrNull() ?: error("Release version sahi nahi hai.")
                    val current = if (Build.VERSION.SDK_INT >= 28) context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt() else @Suppress("DEPRECATION") context.packageManager.getPackageInfo(context.packageName, 0).versionCode
                    if (latest <= current) null else {
                        val assets = release.getJSONArray("assets")
                        var downloadUrl: String? = null
                        for (i in 0 until assets.length()) {
                            val asset = assets.getJSONObject(i)
                            if (asset.optString("name") == "HisabPro.apk") downloadUrl = asset.optString("browser_download_url")
                        }
                        val safeUrl = downloadUrl ?: error("Release me APK file nahi mila.")
                        if (!safeUrl.startsWith("https://github.com/")) error("APK download link trusted GitHub host par nahi hai.")
                        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                        val target = File(dir, "HisabPro.apk")
                        val apkConnection = (URL(safeUrl).openConnection() as HttpURLConnection).apply { connectTimeout = 15000; readTimeout = 30000; instanceFollowRedirects = true }
                        apkConnection.inputStream.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                        apkConnection.disconnect()
                        if (target.length() < 1024 * 1024) { target.delete(); error("Downloaded APK adhura lag raha hai.") }
                        Pair(latest, target)
                    }
                }
                if (result == null) status = "Aapka HisabPro latest version par hai."
                else {
                    apkFile = result.second
                    status = "Naya version ${result.first} mil gaya. Install karne ke liye Update dabayein."
                }
            } catch (e: Exception) {
                status = "Update check nahi ho saka: ${e.localizedMessage ?: "Internet connection check karein."}"
            } finally { busy = false }
        }
    }) { Text("Update") }

    status?.let { message ->
        AlertDialog(
            onDismissRequest = { status = null },
            title = { Text("HisabPro update") },
            text = { Text(message) },
            confirmButton = {
                val file = apkFile
                if (file != null && file.exists()) TextButton(onClick = { status = null; install(file) }) { Text("Update now") }
                else TextButton(onClick = { status = null }) { Text("OK") }
            },
            dismissButton = { if (apkFile != null) TextButton(onClick = { status = null; apkFile = null }) { Text("Later") } }
        )
    }
}
