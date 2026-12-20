package com.example.viddl

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {

    private val vm: DownloadViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applySharedText(intent)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { DownloaderScreen(vm) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applySharedText(intent)
    }

    private fun applySharedText(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { shared ->
                val link = Regex("https?://\\S+").find(shared)?.value ?: shared
                vm.setUrl(link)
                vm.fetch()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloaderScreen(vm: DownloadViewModel) {
    val state by vm.ui.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier.systemBarsPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("ViDL", style = MaterialTheme.typography.headlineMedium)

        OutlinedTextField(
            value = state.url,
            onValueChange = vm::setUrl,
            label = { Text("ভিডিওর লিংক") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedButton(
            onClick = { clipboard.getText()?.text?.let(vm::setUrl) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("ক্লিপবোর্ড থেকে পেস্ট") }

        state.title?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.qualities) { h ->
                    FilterChip(
                        selected = !state.audioOnly && state.selectedHeight == h,
                        onClick = { vm.selectQuality(h) },
                        enabled = !state.busy,
                        label = { Text("${h}p") },
                    )
                }
                item {
                    FilterChip(
                        selected = state.audioOnly,
                        onClick = vm::selectAudio,
                        enabled = !state.busy,
                        label = { Text("MP3") },
                    )
                }
            }
        }

        if (state.busy) {
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = vm::cancel, modifier = Modifier.fillMaxWidth()) { Text("বাতিল") }
        } else if (state.title == null) {
            Button(
                onClick = vm::fetch,
                enabled = state.ready && !state.fetching && state.url.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (state.fetching) "খোঁজা হচ্ছে…" else "ভিডিও খুঁজুন") }
        } else {
            Button(onClick = vm::start, modifier = Modifier.fillMaxWidth()) { Text("ডাউনলোড") }
        }

        Text(state.status, style = MaterialTheme.typography.bodyMedium)

        OutlinedButton(
            onClick = vm::updateEngine,
            enabled = state.ready && !state.busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("ইঞ্জিন আপডেট (সাইট কাজ না করলে চাপুন)") }
    }
}
