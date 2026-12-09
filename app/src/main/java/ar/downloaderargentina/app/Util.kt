package ar.downloaderargentina.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val AR = Locale("es", "AR")

fun fmtBytes(n: Long): String {
    if (n < 1024) return "$n B"
    val kb = n / 1024.0
    if (kb < 1024) return String.format(AR, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(AR, "%.1f MB", mb)
    return String.format(AR, "%.2f GB", mb / 1024.0)
}

fun fmtDate(ms: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", AR).format(Date(ms))

// Aviso de seguridad según el tipo de archivo (null si no hay riesgo particular).
fun riskOf(name: String): String? {
    return when (name.substringAfterLast('.', "").lowercase()) {
        "apk", "xapk", "apks" ->
            "Archivo de instalación (APK): puede contener virus. Instalalo solo si confiás en el origen."
        "exe", "msi", "bat", "cmd", "scr", "jar", "vbs", "js", "sh", "ps1" ->
            "Archivo ejecutable: puede dañar tu equipo. Descargalo solo si confiás en el origen."
        "zip", "rar", "7z", "tar", "gz" ->
            "Archivo comprimido: puede contener programas. Revisá el contenido antes de abrirlo."
        else -> null
    }
}

fun isApk(name: String): Boolean = name.lowercase().endsWith(".apk")

private fun uriFor(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, context.packageName + ".files", file)

private fun mimeOf(file: File): String =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"

// Todas devuelven un mensaje de error, o null si salió bien.
fun openFile(context: Context, file: File): String? {
    if (!file.exists()) return "El archivo ya no existe."
    return try {
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriFor(context, file), mimeOf(file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
        null
    } catch (e: ActivityNotFoundException) {
        "No hay ninguna app instalada para abrir este tipo de archivo."
    } catch (e: Exception) {
        "No se pudo abrir el archivo."
    }
}

fun shareFile(context: Context, file: File): String? {
    if (!file.exists()) return "El archivo ya no existe."
    return try {
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeOf(file))
            .putExtra(Intent.EXTRA_STREAM, uriFor(context, file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, "Compartir").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        null
    } catch (e: ActivityNotFoundException) {
        "No hay ninguna app para compartir en este equipo."
    } catch (e: Exception) {
        "No se pudo compartir el archivo."
    }
}

// La instalación la hace el instalador oficial de Android, con tu autorización.
fun installApk(context: Context, file: File): String? {
    if (!file.exists()) return "El archivo ya no existe."
    if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
        return try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "Permití instalar apps desde Downloader Argentina y volvé a tocar Instalar."
        } catch (e: Exception) {
            "Este equipo no deja abrir el permiso. Activá 'Orígenes desconocidos' en los Ajustes de Android."
        }
    }
    return try {
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriFor(context, file), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
        null
    } catch (e: Exception) {
        "No se pudo abrir el instalador de Android."
    }
}
