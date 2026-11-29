package com.hisabpro.app

import android.content.Context
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object DriveBackup {
    private const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

    private fun accessToken(context: Context): String {
        val account = GoogleSignIn.getLastSignedInAccount(context)
            ?: throw IllegalStateException("Pehle Google account sign in karein.")
        val androidAccount = account.account
            ?: throw IllegalStateException("Google account details unavailable.")
        return GoogleAuthUtil.getToken(context, androidAccount, "oauth2:$DRIVE_SCOPE")
    }

    fun upload(context: Context, backupJson: String): String {
        val token = accessToken(context)
        val boundary = "HisabProBoundary${System.currentTimeMillis()}"
        val metadata = JSONObject()
            .put("name", "HisabPro-backup-${System.currentTimeMillis()}.json")
            .put("mimeType", "application/json")
            .put("parents", org.json.JSONArray().put("appDataFolder"))
        val body = buildString {
            append("--$boundary\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadata.toString())
            append("\r\n--$boundary\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(backupJson)
            append("\r\n--$boundary--")
        }
        val connection = (URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            connectTimeout = 20000
            readTimeout = 30000
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val response = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Drive upload failed ($code): $response")
            return "Backup Google Drive ke private app folder mein save ho gaya."
        } finally {
            connection.disconnect()
        }
    }

    fun downloadLatest(context: Context): String {
        val token = accessToken(context)
        val query = URLEncoder.encode("trashed = false", "UTF-8")
        val listUrl = "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=$query&orderBy=modifiedTime%20desc&pageSize=1&fields=files(id,name)"
        val listConnection = (URL(listUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $token")
            connectTimeout = 20000
            readTimeout = 30000
        }
        val fileId: String
        try {
            val code = listConnection.responseCode
            val response = (if (code in 200..299) listConnection.inputStream else listConnection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Drive list failed ($code): $response")
            val files = JSONObject(response).optJSONArray("files")
            if (files == null || files.length() == 0) throw IllegalStateException("Google Drive mein HisabPro backup nahi mila.")
            fileId = files.getJSONObject(0).getString("id")
        } finally {
            listConnection.disconnect()
        }

        val downloadConnection = (URL("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $token")
            connectTimeout = 20000
            readTimeout = 30000
        }
        try {
            val code = downloadConnection.responseCode
            val response = (if (code in 200..299) downloadConnection.inputStream else downloadConnection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Drive download failed ($code): $response")
            JSONObject(response).getString("format")
            return response
        } finally {
            downloadConnection.disconnect()
        }
    }
}
