package frb.axeron.manager.ui.screen

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import frb.axeron.manager.codm.CodmFileInspector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable
internal fun CodmFileReviewDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var gameReports by remember { mutableStateOf<List<String>>(emptyList()) }
    var archiveReport by remember { mutableStateOf("") }
    var pickerError by remember { mutableStateOf("") }

    val gamePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty() && !busy) {
            pickerError = ""
            if (uris.distinct().size > 4) {
                gameReports = listOf("حداکثر چهار فایل بازی را انتخاب کن.")
            } else {
                busy = true
                gameReports = emptyList()
                scope.launch {
                    try {
                        gameReports = withContext(Dispatchers.IO) {
                            val jobContext = coroutineContext
                            uris.distinct().map { uri ->
                                val resolver = context.contentResolver
                                try {
                                    jobContext.ensureActive()
                                    val name = resolver.selectedFileName(uri)
                                    if (name == null || !CodmFileInspector.isGameFile(name)) {
                                        "نام فایل انتخاب‌شده با فایل‌های مورد انتظار کالاف مطابقت ندارد."
                                    } else {
                                        val fingerprint = resolver.openInputStream(uri)?.use { input ->
                                            CodmFileInspector.fingerprint(input) { jobContext.ensureActive() }
                                        } ?: throw IOException("File input unavailable")
                                        "$name\nاندازه: ${fingerprint.bytes()} بایت\nSHA-256: ${fingerprint.sha256()}"
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    "خواندن یکی از فایل‌های انتخاب‌شده ممکن نبود."
                                }
                            }
                        }
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) {
            pickerError = ""
            busy = true
            archiveReport = ""
            scope.launch {
                try {
                    val archive = withContext(Dispatchers.IO) {
                        val jobContext = coroutineContext
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            CodmFileInspector.inspectZip(input, context.cacheDir) { jobContext.ensureActive() }
                        } ?: throw IOException("ZIP input unavailable")
                    }
                    val manifest = if (archive.hasModuleProp()) "وجود دارد" else "پیدا نشد"
                    archiveReport = "ZIP افزونه\nورودی‌ها: ${archive.entries()}\nmodule.prop: $manifest\n" +
                        "فایل‌های .sh: ${archive.shellScripts()}\nاین گزارش، سازگاری یا سلامت محتوای ZIP را تأیید نمی‌کند."
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    archiveReport = "خواندن فهرست ZIP ممکن نبود. فایل ZIP سالم تا ۶۴ مِبی‌بایت انتخاب کن."
                } finally {
                    busy = false
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("بررسی فایل‌های کالاف و ZIP افزونه") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("اگر نسخهٔ کپی فایل‌ها را داری، آن‌ها را از Downloads یا Documents انتخاب کن. اندروید جدید انتخاب مستقیم از Android/data را محدود می‌کند.")
                Text("QTCVFSDB، AssetBundle.pak، AssetBundle_0.pak و AssetBundle_1.pak")
                TextButton(enabled = !busy, onClick = {
                    try { gamePicker.launch(arrayOf("*/*")) }
                    catch (_: ActivityNotFoundException) { pickerError = "انتخابگر فایل در دسترس نیست." }
                }) { Text("انتخاب فایل‌های بازی") }
                TextButton(enabled = !busy, onClick = {
                    try { zipPicker.launch(arrayOf("*/*")) }
                    catch (_: ActivityNotFoundException) { pickerError = "انتخابگر فایل در دسترس نیست." }
                }) { Text("انتخاب ZIP افزونه") }
                if (pickerError.isNotEmpty()) Text(pickerError)
                if (busy) Text("در حال بررسی فایل…")
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        gameReports.forEach { Text(it) }
                        if (archiveReport.isNotEmpty()) Text(archiveReport)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("بستن") } },
    )
}

private fun ContentResolver.selectedFileName(uri: Uri): String? =
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
