package frb.axeron.manager.ui.screen

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import frb.axeron.manager.ai.OfflineInference
import frb.axeron.manager.ai.ChatClient
import frb.axeron.manager.ai.ConversationMemory
import frb.axeron.manager.ai.OfflineModelFile
import frb.axeron.manager.ai.OfflineModelParts
import frb.axeron.manager.ai.OfflineModel
import frb.axeron.manager.codm.CodmDiagnosticPrompt
import frb.axeron.manager.codm.CodmDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private val modelLock = Mutex()

@Composable
internal fun OfflineAssistantDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val supported = Process.is64Bit() && Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a"
    val directory = remember(context) { context.noBackupFilesDir }
    var selection by rememberSaveable { mutableStateOf(OfflineModel.preferredIn(directory).name) }
    val selected = OfflineModel.valueOf(selection)
    val model = selected.fileIn(directory)
    var installed by remember(selected, directory) { mutableStateOf(selected.isInstalledIn(directory)) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    var exporting by rememberSaveable { mutableStateOf<String?>(null) }
    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    val historyDirectory = remember(directory) { File(directory, "on-device-history") }
    val profile = remember(selected) { ConversationMemory.Profile(true, "on-device:v1", selected.name, "") }
    var historyReady by remember(profile) { mutableStateOf(false) }
    var savedQuestion by remember(profile) { mutableStateOf("") }
    var historyStatus by remember(profile) { mutableStateOf("") }

    LaunchedEffect(profile, supported) {
        if (!supported) return@LaunchedEffect
        try {
            val last = withContext(Dispatchers.IO) { ConversationMemory.load(historyDirectory, profile) }
            savedQuestion = last.getOrNull(0)?.content.orEmpty()
            answer = last.getOrNull(1)?.content.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            historyStatus = "خواندن پاسخ ذخیره‌شده ناموفق بود."
        } finally {
            historyReady = true
        }
    }

    val importModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val requested = picking
        picking = null
        if (uri != null && requested == selection && !working && supported) {
            working = true
            status = "در حال بررسی و وارد کردن مدل…"
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        modelLock.withLock {
                            if (directory.usableSpace < selected.bytes + 16L * 1024 * 1024)
                                throw java.io.IOException("فضای خالی کافی نیست.")
                            context.contentResolver.openInputStream(uri)?.use { stream ->
                                OfflineModelFile.install(model, stream, { ensureActive() }, selected.bytes, selected.sha256)
                            } ?: throw java.io.IOException("فایل انتخاب‌شده خوانده نشد.")
                        }
                    }
                    status = "مدل آماده است."
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    status = "وارد کردن ناموفق بود. فایل رسمی Qwen را کامل دانلود کن و فضای خالی را بررسی کن."
                } finally {
                    installed = selected.isInstalledIn(directory)
                    working = false
                }
            }
        }
    }

    val importParts = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val requested = picking
        picking = null
        if (uris.isNotEmpty() && requested == selection && !working && supported) {
            working = true
            status = "در حال بازسازی و بررسی همهٔ قسمت‌ها…"
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        modelLock.withLock {
                            if (directory.usableSpace < selected.bytes + 16L * 1024 * 1024)
                                throw java.io.IOException("فضای خالی کافی نیست.")
                            val parts = uris.map { uri ->
                                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                                    if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
                                } ?: throw java.io.IOException("نام قسمت در دسترس نیست")
                                name to uri
                            }
                            OfflineModelParts.open(parts) { uri ->
                                context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("خواندن قسمت ناموفق بود")
                            }.use { stream ->
                                OfflineModelFile.install(model, stream, { ensureActive() }, selected.bytes, selected.sha256)
                            }
                        }
                    }
                    installed = selected.isInstalledIn(directory)
                    status = "مدل آماده است."
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    status = "بازسازی ناموفق بود. همهٔ قسمت‌های یک مدل را انتخاب کن و فضای خالی را بررسی کن."
                } finally {
                    installed = selected.isInstalledIn(directory)
                    working = false
                }
            }
        }
    }

    val exportModel = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gzip")) { uri ->
        val requested = exporting
        exporting = null
        if (uri != null && requested == selection && !working && supported) {
            working = true
            status = "در حال ساخت کپی فشرده؛ این کار ممکن است چند دقیقه طول بکشد."
            scope.launch {
                var completed = false
                try {
                    withContext(Dispatchers.IO) {
                        modelLock.withLock {
                            context.contentResolver.openOutputStream(uri, "w")?.use { stream ->
                                model.inputStream().use { input ->
                                    OfflineModelFile.exportGzip(stream, input, { ensureActive() }, selected.bytes, selected.sha256)
                                }
                            } ?: throw java.io.IOException("Unable to write document")
                        }
                    }
                    completed = true
                    status = "کپی فشرده ذخیره شد. برای اجرا، آن را دوباره وارد کن تا فایل اصلی بازیابی و بررسی شود."
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    status = "ساخت کپی ناموفق بود؛ در صورت باقی ماندن فایل ناقص آن را پاک کن."
                } finally {
                    if (!completed) withContext(NonCancellable + Dispatchers.IO) {
                        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                    }
                    working = false
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!working) onClose() },
        title = { Text("دستیار آفلاین روی گوشی") },
        text = {
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!supported) {
                    Text("این موتور به دستگاه و نسخهٔ ARM64 برنامه نیاز دارد.")
                } else {
                    Text("مدل را انتخاب کن. آخرین سؤال و پاسخ هر مدل به‌صورت رمزگذاری‌شده روی گوشی می‌ماند. هر درخواست مستقل است.")
                    OfflineModel.entries.forEach { option ->
                        FilterChip(
                            selected = option == selected,
                            enabled = !working && picking == null && exporting == null,
                            onClick = {
                                if (selection != option.name) {
                                    selection = option.name
                                    question = ""
                                    answer = ""
                                    status = ""
                                }
                            },
                            label = { Text(option.title) },
                        )
                    }
                    if (!installed) {
                        TextButton(enabled = !working, onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(selected.download)))
                            } catch (_: ActivityNotFoundException) {
                                status = "مرورگر در دسترس نیست."
                            }
                        }) { Text("دانلود فایل رسمی مدل") }
                        TextButton(enabled = !working && picking == null, onClick = {
                            picking = selected.name
                            try {
                                importModel.launch(arrayOf("*/*"))
                            } catch (_: ActivityNotFoundException) {
                                picking = null
                                status = "انتخابگر فایل در دسترس نیست."
                            }
                        }) { Text("انتخاب فایل مدل یا کپی فشرده") }
                        TextButton(enabled = !working && picking == null, onClick = {
                            picking = selected.name
                            try {
                                importParts.launch(arrayOf("*/*"))
                            } catch (_: ActivityNotFoundException) {
                                picking = null
                                status = "انتخابگر فایل در دسترس نیست."
                            }
                        }) { Text("انتخاب همهٔ قسمت‌های مدل") }
                        Text("همهٔ فایل‌های شماره‌دار یک مدل را با هم انتخاب کن؛ بازسازی به فضای فایل کامل نیاز دارد.")
                    } else {
                        OutlinedTextField(
                            value = question, onValueChange = { question = it.take(1000) },
                            modifier = Modifier.fillMaxWidth(), enabled = !working, maxLines = 5,
                            label = { Text("پرسش") },
                        )
                        TextButton(enabled = !working && question.isBlank(), onClick = {
                            working = true
                            scope.launch {
                                try {
                                    question = withContext(Dispatchers.IO) {
                                        CodmDiagnosticPrompt.format(CodmDiagnostics.capture(context))
                                    }
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { status = "خواندن وضعیت دستگاه ناموفق بود." }
                                finally { working = false }
                            }
                        }) { Text("تهیه پرسش تشخیص کالاف") }
                        TextButton(enabled = !working && historyReady && question.isNotBlank(), onClick = {
                            val prompt = question.trim()
                            val input = selected.formatQuestion(prompt).toByteArray(Charsets.UTF_8)
                            working = true
                            status = "در حال پاسخ‌گویی روی گوشی…"
                            scope.launch {
                                try {
                                    val response = withContext(Dispatchers.IO) {
                                        modelLock.withLock {
                                            val info = ActivityManager.MemoryInfo()
                                            context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
                                                ?: throw java.io.IOException("وضعیت حافظه در دسترس نیست.")
                                            if (!selected.canRunWith(info.availMem, info.lowMemory))
                                                throw java.io.IOException("حافظهٔ آزاد برای این مدل کافی نیست. مدل کوچک‌تر را امتحان کن.")
                                            if (!selected.isInstalledIn(directory))
                                                throw java.io.IOException("مدل نصب نیست.")
                                            OfflineInference.generate(model.path.toByteArray(Charsets.UTF_8), input)
                                                .toString(Charsets.UTF_8)
                                                .let(selected::formatAnswer)
                                        }
                                    }
                                    answer = response
                                    savedQuestion = prompt
                                    status = ""
                                    try {
                                        withContext(Dispatchers.IO) {
                                            ConversationMemory.save(historyDirectory, profile, listOf(
                                                ChatClient.Turn("user", prompt),
                                                ChatClient.Turn("assistant", response.take(ChatClient.MAX_HISTORY_CHARS - prompt.length)),
                                            ))
                                        }
                                        historyStatus = ""
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        historyStatus = "پاسخ تولید شد، اما ذخیرهٔ آن ناموفق بود."
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: java.io.IOException) {
                                    status = e.message ?: "مدل نتوانست پاسخ دهد."
                                } catch (_: LinkageError) {
                                    status = "موتور آفلاین در این نسخه بارگذاری نشد."
                                } finally {
                                    working = false
                                }
                            }
                        }) { Text("پاسخ آفلاین") }
                        Text("کپی فشرده همان مدل را حفظ می‌کند؛ حجم ذخیره‌شده کم است و برای اجرا دوباره به فضای فایل اصلی نیاز داری.")
                        TextButton(enabled = !working && exporting == null, onClick = {
                            exporting = selected.name
                            try {
                                exportModel.launch(model.name + ".gz")
                            } catch (_: ActivityNotFoundException) {
                                exporting = null
                                status = "انتخاب محل ذخیره در دسترس نیست."
                            }
                        }) { Text("ساخت کپی فشردهٔ مدل") }
                        TextButton(enabled = !working && exporting == null, onClick = {
                            working = true
                            scope.launch {
                                try {
                                    val removed = withContext(Dispatchers.IO) {
                                        modelLock.withLock { model.delete() || !model.exists() }
                                    }
                                    if (removed) {
                                        installed = false
                                        status = "فایل مدل پاک شد."
                                    } else {
                                        status = "پاک کردن مدل ناموفق بود."
                                    }
                                } finally { working = false }
                            }
                        }) { Text("پاک کردن مدل") }
                    }
                    if (status.isNotEmpty()) Text(status)
                    if (historyStatus.isNotEmpty()) Text(historyStatus)
                    if (answer.isNotEmpty()) {
                        Text("پرسش آخر: $savedQuestion")
                        Text(answer)
                    }
                    if (answer.isNotEmpty() || historyStatus.isNotEmpty()) {
                        TextButton(enabled = !working && historyReady, onClick = {
                            working = true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { ConversationMemory.save(historyDirectory, profile, emptyList()) }
                                    savedQuestion = ""
                                    answer = ""
                                    historyStatus = ""
                                    status = "پاسخ ذخیره‌شده پاک شد."
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    historyStatus = "پاک کردن پاسخ ذخیره‌شده ناموفق بود."
                                } finally {
                                    working = false
                                }
                            }
                        }) { Text("پاک کردن پاسخ ذخیره‌شده") }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !working, onClick = onClose) { Text("بستن") } },
    )
}
