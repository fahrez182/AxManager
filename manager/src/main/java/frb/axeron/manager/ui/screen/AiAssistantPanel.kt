package frb.axeron.manager.ui.screen

import android.util.AtomicFile
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import frb.axeron.manager.ai.AssistantConnections
import frb.axeron.manager.ai.ChatClient
import frb.axeron.manager.ai.ChatImage
import frb.axeron.manager.ai.loadVideoFrame
import frb.axeron.manager.ai.ChatTextFile
import frb.axeron.manager.ai.ConversationMemory
import frb.axeron.manager.codm.CodmDiagnosticPrompt
import frb.axeron.manager.codm.CodmDiagnostics
import frb.axeron.manager.codm.CodmLauncher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val GROQ_CHAT_ENDPOINT = "https://api.groq.com/openai/v1/chat/completions"

/** A configured online model or a separately running local model server. */
@Composable
fun AiAssistantPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val memoryFile = remember { File(context.noBackupFilesDir, "assistant_instructions.txt") }
    val connectionFile = remember { AtomicFile(File(context.noBackupFilesDir, "assistant_connections.json")) }
    val loaded = remember(connectionFile) {
        runCatching { AssistantConnections.decode(connectionFile.readFully().toString(Charsets.UTF_8)) }
            .getOrDefault(AssistantConnections())
    }
    var savedConnections by remember(loaded) { mutableStateOf(loaded) }
    var instructions by remember {
        mutableStateOf(runCatching { AtomicFile(memoryFile).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() } }.getOrDefault(""))
    }
    var offline by remember { mutableStateOf(loaded.offline) }
    var localEndpoint by remember { mutableStateOf(loaded.local?.endpoint ?: AssistantConnections.DEFAULT_LOCAL_ENDPOINT) }
    var onlineEndpoint by remember { mutableStateOf(loaded.online?.endpoint.orEmpty()) }
    var localModel by remember { mutableStateOf(loaded.local?.model.orEmpty()) }
    var onlineModel by remember { mutableStateOf(loaded.online?.model.orEmpty()) }
    val endpoint = if (offline) localEndpoint else onlineEndpoint
    val model = if (offline) localModel else onlineModel
    var apiKey by remember { mutableStateOf("") }
    var question by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var modelChoices by remember { mutableStateOf<List<String>>(emptyList()) }
    val history = remember { mutableStateListOf<ChatClient.Turn>() }
    val historyDirectory = remember { File(context.noBackupFilesDir, "assistant_history") }
    val profile = ConversationMemory.Profile(offline, endpoint.trim(), model.trim(), if (offline) "" else apiKey.trim())
    var loadedProfile by remember { mutableStateOf<ConversationMemory.Profile?>(null) }
    var historyStorageAvailable by remember { mutableStateOf(false) }
    var historyWarning by remember { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }
    var showOnDevice by remember { mutableStateOf(false) }
    if (showOnDevice) OfflineAssistantDialog { showOnDevice = false }
    var attachment by remember(profile) { mutableStateOf<ChatImage?>(null) }
    var attachmentFromVideo by remember(profile) { mutableStateOf(false) }
    var pickingVideo by remember { mutableStateOf(false) }
    var textAttachment by remember(profile) { mutableStateOf<ChatTextFile?>(null) }
    var pickingTextFor by remember { mutableStateOf<ConversationMemory.Profile?>(null) }
    val pickText = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val selectedFor = pickingTextFor
        pickingTextFor = null
        if (uri != null && !busy && selectedFor == profile && loadedProfile == profile) {
            busy = true
            textAttachment = null
            scope.launch {
                try {
                    textAttachment = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { ChatTextFile.read(it) }
                            ?: error("Unable to read file")
                    }
                    result = ""
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    result = "فایل خوانده نشد. متن UTF-8 تا ۱۲۸ کیلوبایت و ۲۴٬۰۰۰ نویسه انتخاب کن."
                } finally { busy = false }
            }
        }
    }
    var pickingFor by remember { mutableStateOf<ConversationMemory.Profile?>(null) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val selectedFor = pickingFor
        val fromVideo = pickingVideo
        pickingVideo = false
        pickingFor = null
        if (uri != null && !busy && selectedFor == profile && loadedProfile == profile) {
            busy = true
            attachment = null
            scope.launch {
                try {
                    attachment = withContext(Dispatchers.IO) {
                        if (fromVideo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                            loadVideoFrame(context, uri)
                        } else {
                            context.contentResolver.openInputStream(uri)?.use { ChatImage.read(it) }
                                ?: error("Unable to read image")
                        }
                    }
                    attachmentFromVideo = fromVideo
                    result = ""
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    result = if (fromVideo) "خواندن فریم ویدیو ناموفق بود. ویدیوی محلی با وضوح تا 4K را امتحان کن."
                    else "عکس خوانده نشد. یک فایل JPEG یا PNG حداکثر ۴ مِبی‌بایت انتخاب کن."
                } finally { busy = false }
            }
        }
    }

    LaunchedEffect(profile) {
        loadedProfile = null
        historyStorageAvailable = false
        historyWarning = ""
        history.clear()
        if (profile.endpoint.isBlank() || profile.model.isBlank()) return@LaunchedEffect
        try {
            val previous = withContext(Dispatchers.IO) { ConversationMemory.load(historyDirectory, profile) }
            history.addAll(previous)
            historyStorageAvailable = true
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { historyWarning = "خواندن تاریخچه ناموفق بود؛ گفت‌وگوی جدید در این نشست ذخیره نمی‌شود." }
        loadedProfile = profile
    }

    fun selectModel(value: String) {
        if (offline) localModel = value.take(AssistantConnections.MAX_MODEL_LENGTH)
        else onlineModel = value.take(AssistantConnections.MAX_MODEL_LENGTH)
        history.clear()
        result = ""
    }

    fun updateOnlineEndpoint(value: String) {
        if (value == onlineEndpoint) return
        onlineEndpoint = value
        onlineModel = ""
        apiKey = ""
        history.clear()
        result = ""
    }

    fun saveConnections(clear: Boolean) {
        val local = offline
        busy = true
        scope.launch {
            try {
                val updated = if (clear) AssistantConnections()
                else savedConnections.withConnection(local, endpoint, model)
                withContext(Dispatchers.IO) {
                    val stream = connectionFile.startWrite()
                    try {
                        stream.write(updated.encode().toByteArray(Charsets.UTF_8))
                        connectionFile.finishWrite(stream)
                    } catch (e: Exception) {
                        connectionFile.failWrite(stream)
                        throw e
                    }
                }
                savedConnections = updated
                if (clear) {
                    offline = true
                    localEndpoint = AssistantConnections.DEFAULT_LOCAL_ENDPOINT
                    onlineEndpoint = ""
                    localModel = ""
                    onlineModel = ""
                    apiKey = ""
                    history.clear()
                }
                result = if (clear) "تنظیمات اتصال پاک شدند." else "نشانی و نام مدل روی گوشی ذخیره شدند."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                result = if (clear) "پاک کردن تنظیمات ناموفق بود."
                else "ذخیره ناموفق بود. نشانی اتصال و نام مدل را بررسی کنید."
            } finally {
                busy = false
            }
        }
    }

    if (showHistory) {
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text("گفت‌وگوهای اخیر") },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(history.toList()) { turn ->
                        Text((if (turn.role == "user") "شما: " else "دستیار: ") + turn.content,
                            modifier = Modifier.padding(vertical = 6.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHistory = false }) { Text("بستن") } }
        )
    }

    if (modelChoices.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { modelChoices = emptyList() },
            title = { Text("انتخاب مدل از سرویس") },
            text = {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(modelChoices, key = { it }) { name ->
                        TextButton(onClick = {
                            selectModel(name)
                            modelChoices = emptyList()
                        }, modifier = Modifier.fillMaxWidth()) { Text(name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { modelChoices = emptyList() }) { Text("بستن") } }
        )
    }

    Card {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = !busy, onClick = { showOnDevice = true }) { Text("مدل آفلاین روی گوشی") }
            Text("دستیار هوش مصنوعی")
            TextButton(onClick = {
                if (!CodmLauncher.open(context)) {
                    Toast.makeText(context, "نسخهٔ قابل اجرای کالاف موبایل پیدا نشد.", Toast.LENGTH_SHORT).show()
                }
            }) { Text("باز کردن کالاف موبایل روی گوشی") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = offline, enabled = !busy, onCheckedChange = {
                    offline = it
                    history.clear()
                    result = ""
                })
                Text(if (offline) "مدل محلی روی گوشی" else "سرویس آنلاین")
            }
            Text(if (offline) "یک سرور مدل سازگار باید روی گوشی در حال اجرا باشد."
                 else "نشانی HTTPS سرویس سازگار و در صورت نیاز کلید آن را وارد کنید.")
            if (offline) {
                TextButton(enabled = !busy, onClick = {
                    localEndpoint = AssistantConnections.COLIBRI_LOCAL_ENDPOINT
                    localModel = ""
                    modelChoices = emptyList()
                    history.clear()
                    result = "برای اتصال، سرور Colibri باید روی همین گوشی اجرا باشد؛ سپس فهرست مدل‌ها را دریافت کن."
                }) { Text("نشانی Colibri روی همین گوشی") }
            }
            if (!offline) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !busy, onClick = {
                        updateOnlineEndpoint("https://api.openai.com/v1/chat/completions")
                    }) { Text("OpenAI") }
                    TextButton(enabled = !busy, onClick = {
                        updateOnlineEndpoint("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions")
                    }) { Text("Gemini") }
                    TextButton(enabled = !busy, onClick = {
                        updateOnlineEndpoint(GROQ_CHAT_ENDPOINT)
                    }) { Text("Groq") }
                }
                if (onlineEndpoint.trim() == GROQ_CHAT_ENDPOINT) {
                    Text("برای سهمیهٔ رایگان Groq، کلید API حساب خودت را وارد کن و «دریافت فهرست مدل‌ها» را بزن. سهمیه محدود است.")
                }
            }
            OutlinedTextField(
                value = endpoint,
                onValueChange = {
                    val value = it.take(AssistantConnections.MAX_ENDPOINT_LENGTH)
                    if (value != endpoint) {
                        if (offline) localEndpoint = value else updateOnlineEndpoint(value)
                    }
                    history.clear()
                    result = ""
                }, enabled = !busy,
                modifier = Modifier.fillMaxWidth(), label = { Text("نشانی کامل chat completions") }, singleLine = true
            )
            OutlinedTextField(value = model, onValueChange = ::selectModel, enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("نام مدل") }, singleLine = true)
            if (!offline) {
                OutlinedTextField(value = apiKey, onValueChange = {
                    apiKey = it
                    history.clear()
                    result = ""
                }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                    label = { Text("کلید API (ذخیره نمی‌شود)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
            }
            TextButton(enabled = !busy && endpoint.isNotBlank(), onClick = {
                val address = endpoint
                val local = offline
                val token = if (local) "" else apiKey.trim()
                busy = true
                scope.launch {
                    try {
                        modelChoices = withContext(Dispatchers.IO) { ChatClient.listModels(address, local, token) }
                        result = ""
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { result = "دریافت مدل‌ها ناموفق بود: ${e.message ?: "خطای اتصال"}" }
                    finally { busy = false }
                }
            }) { Text("دریافت فهرست مدل‌ها") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !busy && endpoint.isNotBlank() && model.isNotBlank(),
                    onClick = { saveConnections(clear = false) }) { Text("ذخیره اتصال") }
                TextButton(enabled = !busy && (savedConnections.local != null || savedConnections.online != null),
                    onClick = { saveConnections(clear = true) }) { Text("پاک کردن اتصال‌ها") }
            }
            OutlinedTextField(value = instructions, onValueChange = { instructions = it.take(8000) },
                modifier = Modifier.fillMaxWidth(), label = { Text("دستورهایی که دستیار به خاطر می‌سپارد") })
            Text("دستورهای بالا همراه پرسش به مدل انتخابی ارسال می‌شوند؛ این کار مدل را آموزش نمی‌دهد.")
            Text("تا شش پرسش و پاسخ اخیر هر اتصال و کلید روی گوشی رمزگذاری و ذخیره می‌شوند و همراه پرسش بعدی به همان مدل ارسال می‌شوند. پاسخ‌های طولانی ممکن است در تاریخچه نمانند. این حافظه مدل را آموزش نمی‌دهد.")
            if (historyWarning.isNotEmpty()) Text(historyWarning)
            Button(enabled = !busy, onClick = {
                val text = instructions
                scope.launch {
                    busy = true
                    try {
                        withContext(Dispatchers.IO) {
                            val file = AtomicFile(memoryFile)
                            val stream = file.startWrite()
                            try { stream.write(text.toByteArray(Charsets.UTF_8)); file.finishWrite(stream) }
                            catch (e: Exception) { file.failWrite(stream); throw e }
                        }
                        result = "دستورها روی گوشی ذخیره شدند."
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { result = "ذخیره دستورها ناموفق بود." }
                    finally { busy = false }
                }
            }) { Text("ذخیره دستورها") }
            OutlinedTextField(value = question, onValueChange = { question = it.take(12000) },
                modifier = Modifier.fillMaxWidth(), label = { Text("پرسش") })
            TextButton(enabled = !busy && question.isBlank(), onClick = {
                busy = true
                scope.launch {
                    try {
                        val prepared = withContext(Dispatchers.IO) {
                            CodmDiagnosticPrompt.format(CodmDiagnostics.capture(context))
                        }
                        if (question.isBlank()) question = prepared
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { result = "خواندن وضعیت دستگاه ناموفق بود." }
                    finally { busy = false }
                }
            }) { Text("تهیه پرسش تشخیص کالاف") }
            Text("وضعیت گرما و باتری به پرسش اضافه می‌شود؛ فقط با زدن «ارسال» به مدل فرستاده می‌شود.")
            if (question.isBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !busy, onClick = {
                        question = "چه راه‌های امنی برای کاهش گرما و مصرف باتری در اندروید وجود دارد؟"
                    }) { Text("گرما و باتری") }
                    TextButton(enabled = !busy, onClick = {
                        question = "چه اطلاعاتی برای تشخیص خطای نصب APK لازم است؟"
                    }) { Text("خطای نصب") }
                }
            }
            fun chooseImage(video: Boolean) {
                pickingFor = profile
                pickingVideo = video
                try {
                    pickImage.launch(if (video) arrayOf("video/*") else arrayOf("image/jpeg", "image/png"))
                } catch (_: android.content.ActivityNotFoundException) {
                    pickingFor = null
                    pickingVideo = false
                    result = "انتخابگر فایل در دسترس نیست."
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !busy && loadedProfile == profile, onClick = { chooseImage(false) }) {
                    Text("انتخاب عکس")
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    TextButton(enabled = !busy && loadedProfile == profile, onClick = { chooseImage(true) }) {
                        Text("انتخاب فریم ویدیو")
                    }
                }
            }
            if (attachment != null) {
                TextButton(enabled = !busy, onClick = { attachment = null }) { Text("برداشتن پیوست تصویری") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !busy && loadedProfile == profile, onClick = {
                    pickingTextFor = profile
                    try {
                        pickText.launch(arrayOf("*/*"))
                    } catch (_: android.content.ActivityNotFoundException) {
                        pickingTextFor = null
                        result = "انتخابگر فایل در دسترس نیست."
                    }
                }) { Text(if (textAttachment == null) "انتخاب فایل متنی" else "تغییر فایل متنی") }
                if (textAttachment != null) {
                    TextButton(enabled = !busy, onClick = { textAttachment = null }) { Text("برداشتن فایل") }
                }
            }
            if (textAttachment != null) {
                Text("فایل فقط با «ارسال» به مدل این اتصال فرستاده می‌شود. فایل در تاریخچه ذخیره نمی‌شود؛ پرسش و پاسخ ذخیره می‌شوند.")
            }
            if (attachment != null) {
                Text(if (attachmentFromVideo) "فقط یک فریم نزدیک میانهٔ ویدیو با «ارسال» فرستاده می‌شود. صدا و خود ویدیو فرستاده نمی‌شوند."
                    else "عکس فقط با «ارسال» به مدل این اتصال فرستاده می‌شود. خود عکس در تاریخچه نمی‌ماند.")
            }
            Button(enabled = !busy && loadedProfile == profile && question.isNotBlank(), onClick = {
                val requestEndpoint = endpoint.trim()
                val local = offline
                val selectedModel = model
                val key = if (local) "" else apiKey.trim()
                val savedInstructions = instructions
                val prompt = question
                val previous = history.toList()
                val selectedImage = attachment
                val selectedText = textAttachment
                val requestProfile = profile
                val canSave = historyStorageAvailable
                scope.launch {
                    busy = true
                    try {
                        val answer = withContext(Dispatchers.IO) {
                            ChatClient.ask(requestEndpoint, local, selectedModel, key, savedInstructions,
                                selectedText?.withQuestion(prompt) ?: prompt, previous, selectedImage)
                        }
                        attachment = null
                        textAttachment = null
                        history.add(ChatClient.Turn("user", prompt))
                        history.add(ChatClient.Turn("assistant", answer))
                        while (history.size > ChatClient.MAX_HISTORY_MESSAGES ||
                            history.sumOf { it.content.length } > ChatClient.MAX_HISTORY_CHARS) {
                            history.removeAt(0)
                            history.removeAt(0)
                        }
                        result = answer
                        if (canSave) {
                            try {
                                val snapshot = history.toList()
                                withContext(Dispatchers.IO) { ConversationMemory.save(historyDirectory, requestProfile, snapshot) }
                                historyWarning = ""
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { historyWarning = "ذخیره تاریخچه ناموفق بود؛ این گفت‌وگو فقط در همین نشست باقی می‌ماند." }
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { result = "خطا: ${e.message ?: "اتصال ناموفق"}" }
                    finally { busy = false }
                }
            }) { Text(if (busy) "در حال انجام..." else "ارسال") }
            TextButton(enabled = !busy && loadedProfile == profile && history.isNotEmpty(),
                onClick = { showHistory = true }) { Text("نمایش گفت‌وگوهای اخیر") }
            Button(enabled = !busy && loadedProfile == profile && (history.isNotEmpty() || !historyStorageAvailable), onClick = {
                val selected = profile
                scope.launch {
                    busy = true
                    try {
                        withContext(Dispatchers.IO) {
                            ConversationMemory.save(historyDirectory, selected, emptyList())
                        }
                        historyStorageAvailable = true
                        history.clear()
                        historyWarning = ""
                        result = "تاریخچه این اتصال پاک شد."
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { historyWarning = "پاک کردن تاریخچه ناموفق بود." }
                    finally { busy = false }
                }
            }) { Text("پاک کردن تاریخچه گفت‌وگو") }
            if (result.isNotEmpty()) Text(result)
        }
    }
}
