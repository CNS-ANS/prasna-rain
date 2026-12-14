package com.prasnarain.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

class FolderBridge(private val activity: MainActivity) {

    private val prefs = activity.getSharedPreferences("prasna_rain_prefs", Context.MODE_PRIVATE)
    private val subfolderName = "PrasnaRain"

    private fun getLinkedTreeUri(): Uri? {
        val raw = prefs.getString("linked_tree_uri", null) ?: return null
        return try {
            val uri = Uri.parse(raw)
            val perms = activity.contentResolver.persistedUriPermissions
            if (perms.any { it.uri == uri && it.isReadPermission && it.isWritePermission }) uri else null
        } catch (_: Exception) {
            null
        }
    }

    fun setLinkedTreeUri(uri: Uri) {
        prefs.edit().putString("linked_tree_uri", uri.toString()).apply()
    }

    private fun sanitizeFileName(name: String): String {
        return name.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "data.json" }
    }

    private fun mimeFor(name: String): String {
        return when {
            name.endsWith(".json", ignoreCase = true) -> "application/json"
            name.endsWith(".zip", ignoreCase = true) -> "application/zip"
            else -> "application/octet-stream"
        }
    }

    @JavascriptInterface
    fun isNative(): Boolean = true

    @JavascriptInterface
    fun getFolderStatus(): String {
        val linked = getLinkedTreeUri() != null
        val obj = JSONObject()
        obj.put("linked", linked)
        obj.put("path", if (linked) "Linked: Download/$subfolderName" else "Download/$subfolderName")
        return obj.toString()
    }

    @JavascriptInterface
    fun pickFolder() {
        activity.runOnUiThread { activity.openFolderPicker() }
    }

    @JavascriptInterface
    fun vibrate(ms: Int) {
        try {
            val duration = ms.coerceIn(8, 150).toLong()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = activity.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val v = activity.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v?.vibrate(duration)
                }
            }
        } catch (_: Exception) {
        }
    }

    @JavascriptInterface
    fun saveFile(filename: String, content: String): Boolean {
        val safeName = sanitizeFileName(filename)
        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        return writeBytes(safeName, bytes)
    }

    @JavascriptInterface
    fun saveBase64File(filename: String, base64: String): Boolean {
        return try {
            val safeName = sanitizeFileName(filename)
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            writeBytes(safeName, bytes)
        } catch (_: Exception) {
            false
        }
    }

    private fun writeBytes(filename: String, bytes: ByteArray): Boolean {
        // 1. Linked SAF folder (full read/write across Android 10-15)
        val treeUri = getLinkedTreeUri()
        if (treeUri != null) {
            try {
                val dir = DocumentFile.fromTreeUri(activity, treeUri)
                if (dir != null && dir.canWrite()) {
                    val existing = dir.findFile(filename)
                    val target = existing ?: dir.createFile(mimeFor(filename), filename)
                    if (target != null) {
                        activity.contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
                            out.write(bytes)
                            out.flush()
                            return true
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        // 2. Android 10+ (API 29+) MediaStore Downloads/PrasnaRain (no extra permissions needed)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val resolver = activity.contentResolver
                val relPath = Environment.DIRECTORY_DOWNLOADS + File.separator + subfolderName + File.separator
                val existingUri = findMediaStoreUri(filename, relPath)
                val targetUri = existingUri ?: run {
                    val cv = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, filename)
                        put(MediaStore.Downloads.MIME_TYPE, mimeFor(filename))
                        put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                    }
                    resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                }
                if (targetUri != null) {
                    resolver.openOutputStream(targetUri, "wt")?.use { out ->
                        out.write(bytes)
                        out.flush()
                        return true
                    }
                }
                false
            } catch (_: Exception) {
                false
            }
        }

        // 3. Legacy Android 7-9 (API 24-28)
        return try {
            @Suppress("DEPRECATION")
            val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(dlDir, subfolderName)
            if (!targetDir.exists()) targetDir.mkdirs()
            File(targetDir, filename).writeBytes(bytes)
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun readFile(filename: String): String {
        val safeName = sanitizeFileName(filename)

        // 1. Linked SAF folder
        val treeUri = getLinkedTreeUri()
        if (treeUri != null) {
            try {
                val dir = DocumentFile.fromTreeUri(activity, treeUri)
                val file = dir?.findFile(safeName)
                if (file != null && file.canRead()) {
                    activity.contentResolver.openInputStream(file.uri)?.use { inp ->
                        return inp.bufferedReader(StandardCharsets.UTF_8).readText()
                    }
                }
            } catch (_: Exception) {
            }
        }

        // 2. Android 10+ MediaStore Downloads/PrasnaRain
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val relPath = Environment.DIRECTORY_DOWNLOADS + File.separator + subfolderName + File.separator
                val uri = findMediaStoreUri(safeName, relPath)
                if (uri != null) {
                    activity.contentResolver.openInputStream(uri)?.use { inp ->
                        return inp.bufferedReader(StandardCharsets.UTF_8).readText()
                    }
                }
            } catch (_: Exception) {
            }
        }

        // 3. Legacy Downloads/PrasnaRain
        try {
            @Suppress("DEPRECATION")
            val f = File(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), subfolderName),
                safeName
            )
            if (f.exists() && f.canRead()) return f.readText(StandardCharsets.UTF_8)
        } catch (_: Exception) {
        }

        return ""
    }

    @JavascriptInterface
    fun listJsonFiles(): String {
        val names = LinkedHashSet<String>()

        // 1. Linked SAF folder
        val treeUri = getLinkedTreeUri()
        if (treeUri != null) {
            try {
                val dir = DocumentFile.fromTreeUri(activity, treeUri)
                dir?.listFiles()?.forEach { f ->
                    val n = f.name
                    if (n != null && n.endsWith(".json", ignoreCase = true)) names.add(n)
                }
            } catch (_: Exception) {
            }
        }

        // 2. Android 10+ MediaStore Downloads/PrasnaRain
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val relPath = Environment.DIRECTORY_DOWNLOADS + File.separator + subfolderName + File.separator
                val proj = arrayOf(MediaStore.Downloads.DISPLAY_NAME)
                val sel = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
                val args = arrayOf("%$subfolderName%")
                activity.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, proj, sel, args, null)?.use { c ->
                    val col = c.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                    while (c.moveToNext()) {
                        if (col >= 0) {
                            val n = c.getString(col)
                            if (n != null && n.endsWith(".json", ignoreCase = true)) names.add(n)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        // 3. Legacy Downloads/PrasnaRain
        try {
            @Suppress("DEPRECATION")
            val targetDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), subfolderName)
            if (targetDir.exists() && targetDir.isDirectory) {
                targetDir.listFiles()?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".json", ignoreCase = true)) names.add(f.name)
                }
            }
        } catch (_: Exception) {
        }

        val arr = JSONArray()
        names.forEach { arr.put(it) }
        return arr.toString()
    }

    private fun findMediaStoreUri(filename: String, relPath: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val proj = arrayOf(MediaStore.Downloads._ID)
        val sel = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?"
        val args = arrayOf(filename, relPath)
        activity.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, proj, sel, args, null)?.use { c ->
            if (c.moveToFirst()) {
                val id = c.getLong(0)
                return Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id.toString())
            }
        }
        return null
    }
}
