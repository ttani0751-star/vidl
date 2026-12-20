package com.example.viddl

import android.app.Application
import android.content.ContentValues
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class UiState(
    val url: String = "",
    val title: String? = null,
    val qualities: List<Int> = emptyList(),
    val selectedHeight: Int? = null,
    val audioOnly: Boolean = false,
    val ready: Boolean = false,
    val fetching: Boolean = false,
    val busy: Boolean = false,
    val progress: Float = 0f,
    val status: String = "ইঞ্জিন চালু হচ্ছে…",
)

class DownloadViewModel(private val app: Application) : AndroidViewModel(app) {

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var job: Job? = null
    private var pendingFetch = false
    private val processId = "viddl-download"
    private val mediaExt = setOf("mp4", "mkv", "webm", "mov", "mp3", "m4a", "opus", "aac", "ogg")
    private val audioExt = setOf("mp3", "m4a", "opus", "aac", "ogg")

    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)
                _ui.update { it.copy(ready = true, status = "লিংক দিন") }
                if (pendingFetch) {
                    pendingFetch = false
                    fetch()
                }
            } catch (e: Exception) {
                _ui.update { it.copy(status = "ইঞ্জিন চালু হয়নি: ${e.message}") }
            }
        }
    }

    fun setUrl(value: String) = _ui.update {
        it.copy(url = value.trim(), title = null, qualities = emptyList(), selectedHeight = null, audioOnly = false)
    }

    fun selectQuality(height: Int) = _ui.update { it.copy(selectedHeight = height, audioOnly = false) }

    fun selectAudio() = _ui.update { it.copy(audioOnly = true) }

    fun fetch() {
        val state = _ui.value
        if (state.url.isBlank() || state.busy || state.fetching) return
        if (!state.ready) {
            pendingFetch = true
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _ui.update { it.copy(fetching = true, status = "তথ্য আনা হচ্ছে…") }
            try {
                val request = YoutubeDLRequest(state.url).apply { addOption("--no-playlist") }
                val info = YoutubeDL.getInstance().getInfo(request)
                val heights = info.formats.orEmpty()
                    .filter { it.vcodec != null && it.vcodec != "none" }
                    .map { minOf(it.width, it.height) }
                    .filter { it > 0 }
                    .distinct()
                    .sortedDescending()
                _ui.update {
                    it.copy(
                        fetching = false,
                        title = info.title ?: "ভিডিও",
                        qualities = heights,
                        selectedHeight = heights.firstOrNull(),
                        audioOnly = false,
                        status = "কোয়ালিটি বেছে ডাউনলোড চাপুন",
                    )
                }
            } catch (e: Exception) {
                _ui.update { it.copy(fetching = false, status = "তথ্য আনা যায়নি: ${e.message}") }
            }
        }
    }

    fun start() {
        val state = _ui.value
        if (!state.ready || state.busy || state.title == null) return
        job = viewModelScope.launch(Dispatchers.IO) {
            _ui.update { it.copy(busy = true, progress = 0f, status = "শুরু হচ্ছে…") }
            val tmp = File(app.cacheDir, "dl").apply { deleteRecursively(); mkdirs() }
            try {
                val request = YoutubeDLRequest(state.url).apply {
                    addOption("--no-playlist")
                    addOption("-o", "${tmp.absolutePath}/%(title).80s.%(ext)s")
                    if (state.audioOnly) {
                        addOption("-x")
                        addOption("--audio-format", "mp3")
                    } else {
                        addOption("-f", "bv*+ba/b")
                        state.selectedHeight?.let { addOption("-S", "res:$it") }
                        addOption("--merge-output-format", "mp4")
                    }
                }
                YoutubeDL.getInstance().execute(request, processId) { progress, _, line ->
                    _ui.update {
                        it.copy(progress = progress.coerceIn(0f, 100f) / 100f, status = line)
                    }
                }
                val saved = tmp.listFiles().orEmpty()
                    .filter { it.extension.lowercase() in mediaExt }
                    .map { saveToGallery(it) }
                _ui.update {
                    it.copy(
                        busy = false,
                        progress = 1f,
                        status = if (saved.isEmpty()) "কোনো ফাইল পাওয়া যায়নি" else "সেভ হয়েছে: ${saved.joinToString()}",
                    )
                }
            } catch (e: Exception) {
                _ui.update { it.copy(busy = false, status = "ব্যর্থ: ${e.message}") }
            } finally {
                tmp.deleteRecursively()
            }
        }
    }

    fun cancel() {
        YoutubeDL.getInstance().destroyProcessById(processId)
        job?.cancel()
        _ui.update { it.copy(busy = false, status = "বাতিল করা হয়েছে") }
    }

    fun updateEngine() {
        if (_ui.value.busy) return
        viewModelScope.launch(Dispatchers.IO) {
            _ui.update { it.copy(busy = true, status = "ইঞ্জিন আপডেট হচ্ছে…") }
            try {
                YoutubeDL.getInstance().updateYoutubeDL(app, YoutubeDL.UpdateChannel.STABLE)
                _ui.update { it.copy(busy = false, status = "আপডেট শেষ") }
            } catch (e: Exception) {
                _ui.update { it.copy(busy = false, status = "আপডেট ব্যর্থ: ${e.message}") }
            }
        }
    }

    private fun saveToGallery(file: File): String {
        val ext = file.extension.lowercase()
        val isAudio = ext in audioExt
        val collection = if (isAudio) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(
                MediaStore.MediaColumns.MIME_TYPE,
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream",
            )
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (isAudio) "Music/ViDL" else "Movies/ViDL")
        }
        val resolver = app.contentResolver
        val uri = resolver.insert(collection, values) ?: error("MediaStore insert failed")
        resolver.openOutputStream(uri)!!.use { out ->
            file.inputStream().use { it.copyTo(out) }
        }
        return file.name
    }
}
