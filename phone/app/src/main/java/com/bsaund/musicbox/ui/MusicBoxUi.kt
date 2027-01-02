package com.bsaund.musicbox.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import com.bsaund.musicbox.library.Search
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.work.WorkInfo
import androidx.work.WorkManager
import coil3.compose.AsyncImage
import com.bsaund.musicbox.MusicApp
import com.bsaund.musicbox.library.Album
import com.bsaund.musicbox.library.Library
import com.bsaund.musicbox.sync.OnPhone
import com.bsaund.musicbox.sync.SyncPlanner
import com.bsaund.musicbox.sync.SyncScheduler
import com.bsaund.musicbox.sync.SyncWorker
import kotlinx.coroutines.Dispatchers
import com.bsaund.musicbox.box.BoxState
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface Screen {
    data object Home : Screen
    data object Binder : Screen
    data object Settings : Screen
    data object MusicBox : Screen
    data object NowPlaying : Screen
    data class AlbumScreen(val id: String) : Screen
}

private val Accent = Color(0xFFE0A050)

@Composable
fun MusicBoxUi(app: MusicApp, player: Player?, activity: Activity) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, secondary = Color(0xFF5FB3A1))) {
        val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
        val screen = stack.last()
        fun go(s: Screen) { stack.add(s) }
        fun tab(s: Screen) { stack.clear(); stack.add(s) }
        BackHandler(enabled = stack.size > 1) { stack.removeAt(stack.lastIndex) }

        val library by app.library.library.collectAsStateWithLifecycle()
        val local by app.localStore.entries.collectAsStateWithLifecycle()
        val keep by app.keepStore.keep.collectAsStateWithLifecycle()
        val now = rememberNowPlaying(player)

        Scaffold(
            bottomBar = {
                Column {
                    if (now.mediaId != null && screen != Screen.NowPlaying) MiniPlayer(now, player) { go(Screen.NowPlaying) }
                    NavigationBar {
                        NavigationBarItem(screen == Screen.Home, { tab(Screen.Home) }, { Icon(Icons.Default.Home, null) }, label = { Text("Home") })
                        NavigationBarItem(screen == Screen.Binder || screen is Screen.AlbumScreen, { tab(Screen.Binder) }, { Icon(Icons.Default.LibraryMusic, null) }, label = { Text("Binder") })
                        NavigationBarItem(screen == Screen.MusicBox, { tab(Screen.MusicBox) }, { Icon(Icons.Default.Speaker, null) }, label = { Text("Music box") })
                        NavigationBarItem(screen == Screen.Settings, { tab(Screen.Settings) }, { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
                    }
                }
            },
        ) { pad ->
            Surface(Modifier.fillMaxSize().padding(pad)) {
                val lib = library
                when {
                    screen == Screen.Settings -> SettingsScreen(app, activity, lib)
                    lib == null -> Setup(app) { tab(Screen.Settings) }
                    screen == Screen.Home -> HomeScreen(app, lib, player) { go(Screen.AlbumScreen(it)) }
                    screen == Screen.Binder -> BinderScreen(app, lib) { go(Screen.AlbumScreen(it)) }
                    screen is Screen.AlbumScreen -> lib.album(screen.id)?.let { AlbumScreen(app, it, player) { go(Screen.NowPlaying) } }
                    screen == Screen.NowPlaying -> NowPlayingScreen(now, player)
                    screen == Screen.MusicBox -> BoxScreen(app, lib) { go(Screen.AlbumScreen(it)) }
                }
            }
        }
        // Reading these here recomposes album badges when files land or choices change.
        check(local.size >= 0 && keep.albums.size >= 0)
    }
}

@Composable
private fun Setup(app: MusicApp, openSettings: () -> Unit) {
    val signedIn by app.dropbox.signedIn.collectAsStateWithLifecycle()
    val refreshing by app.library.refreshing.collectAsStateWithLifecycle()
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Music Box", style = MaterialTheme.typography.headlineMedium)
        Text(
            when {
                !app.dropbox.hasAppKey -> "This build has no Dropbox app key yet. See Settings."
                !signedIn -> "Sign in to Dropbox to see your music."
                refreshing -> "Reading your music folder…"
                else -> "Your library hasn't loaded yet."
            },
        )
        Button(onClick = openSettings) { Text("Open Settings") }
    }
}

// ---------- Home ----------

@Composable
private fun HomeScreen(app: MusicApp, lib: Library, player: Player?, openAlbum: (String) -> Unit) {
    val local by app.localStore.entries.collectAsStateWithLifecycle()
    val saved = remember(player) { app.queueStore.load() }
    val ready = remember(lib, local) { lib.albums.filter { app.localStore.onPhone(it) == OnPhone.ALL } }
    var query by rememberSaveable { mutableStateOf("") }
    val results = remember(lib, local, query) {
        Search.results(lib.albums, query, available = { app.localStore.onPhone(it) == OnPhone.ALL })
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Spacer(Modifier.height(8.dp)) }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search songs, albums, bands") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Clear") } },
                singleLine = true,
            )
        }
        if (query.isNotBlank()) {
            if (results.isEmpty()) item { Text("Nothing matches \"$query\".", style = MaterialTheme.typography.bodySmall) }
            items(results, key = { "${it.album.id}#${it.trackIndex}" }) { r ->
                val i = r.trackIndex
                if (i == null) {
                    AlbumRow(app, r.album) { openAlbum(r.album.id) }
                } else {
                    val t = r.album.tracks[i]
                    val here = local.containsKey(t.path)
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val p = player
                            if (here && p != null) {
                                p.setMediaItems(r.album.tracks.map { MediaItem.Builder().setMediaId(it.path).build() }, i, 0)
                                p.prepare()
                                p.play()
                            } else {
                                openAlbum(r.album.id)
                            }
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (here) Icons.Default.PlayArrow else Icons.Default.MusicNote, null, Modifier.size(20.dp))
                        Column(Modifier.padding(start = 10.dp).weight(1f)) {
                            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${r.album.title} · ${r.album.band}" + if (here) "" else " · not on phone",
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
            return@LazyColumn
        }
        item { SyncCard(app) }
        if (saved != null) {
            val track = lib.track(saved.mediaIds.getOrNull(saved.index) ?: "")
            val album = track?.let { lib.albumOfTrack(it.path) }
            if (track != null && album != null) {
                item { SectionTitle("Continue") }
                item {
                    Card(Modifier.fillMaxWidth().clickable {
                        player?.let { p ->
                            if (p.mediaItemCount == 0) {
                                p.setMediaItems(saved.mediaIds.map { MediaItem.Builder().setMediaId(it).build() }, saved.index, saved.positionMs)
                                p.prepare()
                            }
                            p.play()
                        }
                    }) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Cover(app, album, 52)
                            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                                Text(album.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${track.title} · track ${saved.index + 1}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                            Icon(Icons.Default.PlayArrow, "Resume")
                        }
                    }
                }
            }
        }
        item { SectionTitle("Ready offline (${ready.size})") }
        if (ready.isEmpty()) item { Text("Nothing on the phone yet. Pick albums or a whole category in Binder; they copy on Wi-Fi.", style = MaterialTheme.typography.bodySmall) }
        items(ready, key = { it.id }) { AlbumRow(app, it) { openAlbum(it.id) } }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun SyncCard(app: MusicApp) {
    val infos by remember { WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(SyncScheduler.NOW) }
        .collectAsState(initial = emptyList())
    val info = infos.firstOrNull() ?: return
    val text = when (info.state) {
        WorkInfo.State.RUNNING -> {
            val done = info.progress.getLong(SyncWorker.KEY_DONE, 0)
            val total = info.progress.getLong(SyncWorker.KEY_TOTAL, 0)
            if (total > 0) "Copying music: ${SyncWorker.mb(done)} of ${SyncWorker.mb(total)}" else "Checking Dropbox…"
        }
        WorkInfo.State.ENQUEUED -> "Waiting for Wi-Fi to copy music"
        WorkInfo.State.FAILED -> info.outputData.getString(SyncWorker.KEY_MESSAGE) ?: "Copy failed; will try again"
        else -> return
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (info.state == WorkInfo.State.RUNNING) {
                val total = info.progress.getLong(SyncWorker.KEY_TOTAL, 0)
                if (total > 0) LinearProgressIndicator(
                    progress = { info.progress.getLong(SyncWorker.KEY_DONE, 0).toFloat() / total },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
        }
    }
}

// ---------- Binder ----------

@Composable
private fun BinderScreen(app: MusicApp, lib: Library, openAlbum: (String) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val keep by app.keepStore.keep.collectAsStateWithLifecycle()
    val category = lib.categories.getOrElse(tab) { lib.categories.first() }
    val albums = remember(lib, category) { lib.inCategory(category) }
    Column {
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
            lib.categories.forEachIndexed { i, c -> Tab(selected = i == tab, onClick = { tab = i }, text = { Text(c) }) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Keep all of $category on the phone")
                Text("${albums.size} albums · ${SyncWorker.mb(albums.sumOf { it.size })}", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = category in keep.categories, onCheckedChange = { changeKeep(app) { it.toggleCategory(category, lib) } })
        }
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize()) {
            albums.groupBy { it.band }.forEach { (band, inBand) ->
                item(key = "band:$band") {
                    Text(
                        band.ifEmpty { category }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 2.dp),
                    )
                }
                items(inBand, key = { it.id }) { AlbumRow(app, it) { openAlbum(it.id) } }
            }
        }
    }
}

/** Saves the new choice, removes newly unwanted files right away, and copies new ones on Wi-Fi. */
private fun changeKeep(app: MusicApp, change: (com.bsaund.musicbox.sync.KeepSet) -> com.bsaund.musicbox.sync.KeepSet) {
    app.keepStore.update(change)
    val lib = app.library.library.value ?: return
    app.scope.launch(Dispatchers.IO) {
        val plan = SyncPlanner.plan(lib, app.keepStore.keep.value, app.localStore.entries.value)
        app.localStore.remove(plan.deletes)
    }
    SyncScheduler.syncNow(app)
}

@Composable
private fun AlbumRow(app: MusicApp, album: Album, onClick: () -> Unit) {
    val onPhone = app.localStore.onPhone(album)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(app, album, 44)
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    album.barcodes.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#%04d".format(it) },
                    "${album.tracks.size} tracks", SyncWorker.mb(album.size),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(
            when (onPhone) { OnPhone.ALL -> "●"; OnPhone.SOME -> "◐"; OnPhone.NONE -> "" },
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun Cover(app: MusicApp, album: Album, sizeDp: Int) {
    val cover = album.cover?.path?.takeIf { app.localStore.has(it) }?.let { app.localStore.fileFor(it) }
    Box(
        Modifier.size(sizeDp.dp).background(colorFor(album.title), RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (cover != null) AsyncImage(model = cover, contentDescription = null, modifier = Modifier.fillMaxSize())
        else Text(initials(album.title), color = Color.White, fontWeight = FontWeight.Bold)
    }
}

private fun initials(s: String) = s.split(' ', '-', '_').filter { it.isNotBlank() && it[0].isLetterOrDigit() }.take(2).joinToString("") { it.take(1).uppercase() }
private fun colorFor(s: String): Color {
    val palette = listOf(0xFF6B4A8A, 0xFF2E5E4E, 0xFF7A2E3A, 0xFFA0522D, 0xFF334466, 0xFF555533, 0xFF335544, 0xFF8A6B2E)
    return Color(palette[(s.hashCode() and 0x7fffffff) % palette.size])
}

// ---------- Album ----------

@Composable
private fun AlbumScreen(app: MusicApp, album: Album, player: Player?, openNowPlaying: () -> Unit) {
    val keep by app.keepStore.keep.collectAsStateWithLifecycle()
    val local by app.localStore.entries.collectAsStateWithLifecycle()
    val onPhone = remember(local, album) { album.tracks.map { local.containsKey(it.path) } }
    fun playFrom(index: Int) {
        val p = player ?: return
        p.setMediaItems(album.tracks.map { MediaItem.Builder().setMediaId(it.path).build() }, index, 0)
        p.prepare()
        p.play()
        openNowPlaying()
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(app, album, 96)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(album.title, style = MaterialTheme.typography.titleLarge)
                    Text(listOf(album.band, album.category).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    Text(
                        listOfNotNull(
                            album.barcodes.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#%04d".format(it) },
                            "${album.tracks.size} tracks", SyncWorker.mb(album.size),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        item {
            Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val first = onPhone.indexOfFirst { it }
                Button(onClick = { playFrom(first) }, enabled = first >= 0 && player != null) { Text("Play") }
                Spacer(Modifier.width(16.dp))
                Text("Keep on phone", Modifier.weight(1f))
                Switch(checked = keep.keeps(album), onCheckedChange = { changeKeep(app) { it.toggleAlbum(album) } })
            }
            PlayOnBoxButton(app, album)
            if (onPhone.none { it }) Text(
                if (keep.keeps(album)) "Copies to the phone on Wi-Fi." else "Not on the phone. Switch on Keep on phone; it copies on Wi-Fi.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        items(album.tracks.size) { i ->
            val t = album.tracks[i]
            Row(
                Modifier.fillMaxWidth().clickable(enabled = onPhone[i] && player != null) { playFrom(i) }.padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${i + 1}", Modifier.width(32.dp), style = MaterialTheme.typography.bodySmall)
                Text(
                    t.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (onPhone[i]) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                )
                if (album.tracks.any { it.disc > 1 }) Text("disc ${t.disc}", style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

// ---------- Music box remote ----------

@Composable
private fun PlayOnBoxButton(app: MusicApp, album: Album) {
    val box by app.box.state.collectAsStateWithLifecycle()
    if (box.status != BoxState.Status.CONNECTED) return
    OutlinedButton(onClick = { app.box.playAlbum(album) }, modifier = Modifier.padding(bottom = 8.dp)) {
        Icon(Icons.Default.Speaker, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Play on music box")
    }
}

@Composable
private fun BoxScreen(app: MusicApp, lib: Library, openAlbum: (String) -> Unit) {
    val box by app.box.state.collectAsStateWithLifecycle()
    val byPath = remember(lib) { lib.albums.flatMap { a -> a.tracks.map { it.path to a } }.toMap() }
    val album = box.trackPath?.let { byPath[it] }
    var tick by remember { mutableStateOf(0L) }
    LaunchedEffect(box.playback) { while (box.playback == "playing") { kotlinx.coroutines.delay(500); tick++ } }
    Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            when (box.status) {
                BoxState.Status.SEARCHING -> "Looking for the music box…"
                BoxState.Status.OFFLINE -> "Music box not found. It only works on the home Wi-Fi."
                BoxState.Status.CONNECTED -> "Connected to the music box"
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.fillMaxWidth(0.8f).aspectRatio(1f).background(colorFor(album?.title ?: "box"), RoundedCornerShape(12.dp))
                .clickable(enabled = album != null) { album?.let { openAlbum(it.id) } },
            contentAlignment = Alignment.Center,
        ) {
            val cover = album?.cover?.path?.takeIf { app.localStore.has(it) }?.let { app.localStore.fileFor(it) }
            if (cover != null) AsyncImage(model = cover, contentDescription = null, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Default.Speaker, null, Modifier.size(96.dp), tint = Color.White)
        }
        Spacer(Modifier.height(16.dp))
        val title = box.trackName?.substringBeforeLast('.')?.replace(Regex("^\\d+[ ._-]+"), "")
        Text(if (box.playback == "stopped" || title == null) "Nothing playing" else title, style = MaterialTheme.typography.titleLarge, maxLines = 2)
        if (album != null) Text(listOf(album.title, album.band).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
        if (box.lengthMs > 0 && box.playback != "stopped") {
            check(tick >= 0)
            val pos = box.positionNow().coerceIn(0, box.lengthMs)
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.LinearProgressIndicator(progress = { pos.toFloat() / box.lengthMs }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(time(pos), style = MaterialTheme.typography.bodySmall)
                Text(time(box.lengthMs), style = MaterialTheme.typography.bodySmall)
            }
        }
        val on = box.status == BoxState.Status.CONNECTED
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { app.box.previous() }, enabled = on) { Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(40.dp)) }
            Spacer(Modifier.width(16.dp))
            IconButton(onClick = { app.box.togglePause() }, enabled = on, modifier = Modifier.size(72.dp)) {
                Icon(if (box.playback == "playing") Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", Modifier.size(56.dp))
            }
            Spacer(Modifier.width(16.dp))
            IconButton(onClick = { app.box.next() }, enabled = on) { Icon(Icons.Default.SkipNext, "Next", Modifier.size(40.dp)) }
            Spacer(Modifier.width(16.dp))
            IconButton(onClick = { app.box.stopPlayback() }, enabled = on) { Icon(Icons.Default.Stop, "Stop", Modifier.size(32.dp)) }
        }
        box.volume?.let { v ->
            var dragging by remember { mutableStateOf<Float?>(null) }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, "Volume")
                Slider(
                    value = dragging ?: (v / 100f), onValueChange = { dragging = it },
                    onValueChangeFinished = { dragging?.let { f -> app.box.setVolume((f * 100).toInt()) }; dragging = null },
                    enabled = on, modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
            }
        }
        box.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(12.dp))
        Text("Pick an album in Home or Binder and tap \"Play on music box\".", style = MaterialTheme.typography.bodySmall)
        if (box.status == BoxState.Status.OFFLINE) {
            var addr by remember { mutableStateOf(box.address ?: "") }
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(addr, { addr = it }, label = { Text("Box address (host:6680)") }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { app.box.setAddress(addr) }) { Text("Try") }
            }
        }
    }
}

// ---------- Now playing ----------

@Composable
private fun MiniPlayer(now: NowPlaying, player: Player?, open: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(now.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(now.album, maxLines = 1, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { player?.let { if (it.isPlaying) it.pause() else it.play() } }) {
                Icon(if (now.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause")
            }
        }
    }
}

@Composable
private fun NowPlayingScreen(now: NowPlaying, player: Player?) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(colorFor(now.album), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            if (now.artwork != null) AsyncImage(model = File(now.artwork.path ?: ""), contentDescription = null, modifier = Modifier.fillMaxSize())
            else Text(initials(now.album), style = MaterialTheme.typography.displayMedium, color = Color.White)
        }
        Spacer(Modifier.height(16.dp))
        Text(now.title.ifEmpty { "Nothing playing" }, style = MaterialTheme.typography.titleLarge, maxLines = 2)
        Text(listOf(now.album, now.artist).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
        if (now.count > 0) Text("${now.index + 1} of ${now.count}", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        val duration = now.durationMs.coerceAtLeast(1)
        Slider(
            value = dragging ?: (now.positionMs.toFloat() / duration).coerceIn(0f, 1f),
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { f -> player?.seekTo((f * duration).toLong()) }; dragging = null },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(time(now.positionMs), style = MaterialTheme.typography.bodySmall)
            Text(time(now.durationMs), style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { player?.seekToPrevious() }) { Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(40.dp)) }
            Spacer(Modifier.width(24.dp))
            IconButton(onClick = { player?.let { if (it.isPlaying) it.pause() else it.play() } }, modifier = Modifier.size(72.dp)) {
                Icon(if (now.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", Modifier.size(56.dp))
            }
            Spacer(Modifier.width(24.dp))
            IconButton(onClick = { player?.seekToNext() }) { Icon(Icons.Default.SkipNext, "Next", Modifier.size(40.dp)) }
        }
    }
}

private fun time(ms: Long) = if (ms <= 0) "0:00" else "%d:%02d".format(ms / 60000, (ms / 1000) % 60)

// ---------- Settings ----------

@Composable
private fun SettingsScreen(app: MusicApp, activity: Activity, lib: Library?) {
    val scope = rememberCoroutineScope()
    val signedIn by app.dropbox.signedIn.collectAsStateWithLifecycle()
    val refreshing by app.library.refreshing.collectAsStateWithLifecycle()
    val error by app.library.error.collectAsStateWithLifecycle()
    val keep by app.keepStore.keep.collectAsStateWithLifecycle()
    val local by app.localStore.entries.collectAsStateWithLifecycle()
    var exported by remember { mutableStateOf<String?>(null) }
    val events by produceState(0, exported) { value = withContext(Dispatchers.IO) { app.usage.dao().count() } }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SectionTitle("Dropbox") }
        item {
            when {
                !app.dropbox.hasAppKey -> Text(
                    "This build has no Dropbox app key. Create a Dropbox app (scoped access, Full Dropbox, " +
                        "permissions files.metadata.read and files.content.read), put dropboxAppKey=<key> in " +
                        "phone/local.properties, and rebuild.",
                )
                !signedIn -> Button(onClick = { app.dropbox.startSignIn(activity) }) { Text("Sign in to Dropbox") }
                else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        when {
                            refreshing -> "Reading your music folder…"
                            lib != null -> "${lib.albums.size} albums, ${lib.albums.sumOf { it.tracks.size }} tracks in /Music"
                            else -> "Signed in"
                        },
                    )
                    error?.let { Text("Last refresh failed: $it", color = MaterialTheme.colorScheme.error) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { scope.launch { runCatching { app.library.refresh() } } }, enabled = !refreshing) { Text("Refresh library") }
                        OutlinedButton(onClick = { app.dropbox.signOut() }) { Text("Sign out") }
                    }
                    Text("Refreshing reads the file list (a few MB). Music itself only copies on Wi-Fi.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item { SectionTitle("On this phone") }
        item {
            val wanted = lib?.let { SyncPlanner.keptMusicBytes(it, keep) } ?: 0
            val have = local.values.sumOf { it.size }
            val free = app.localStore.freeBytes()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Chosen to keep: ${SyncWorker.mb(wanted)} · copied: ${SyncWorker.mb(have)} · free: ${SyncWorker.mb(free)}")
                LinearProgressIndicator(progress = { if (have + free > 0) have.toFloat() / (have + free) else 0f }, modifier = Modifier.fillMaxWidth())
                if (wanted - have > free - SyncWorker.RESERVE_BYTES) Text("That's more than fits; copying stops with 1 GB left.", color = MaterialTheme.colorScheme.error)
                Button(onClick = { SyncScheduler.syncNow(app) }, enabled = signedIn) { Text("Copy now (Wi-Fi only)") }
            }
        }
        item { SyncCard(app) }
        item { SectionTitle("Usage log") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$events plays, skips and pauses recorded on this phone.")
                OutlinedButton(onClick = {
                    scope.launch {
                        exported = withContext(Dispatchers.IO) {
                            val dir = app.getExternalFilesDir(null) ?: app.filesDir
                            val f = File(dir, "usage.jsonl")
                            f.writeText(app.usage.dao().all().joinToString("") { it.toJsonLine() + "\n" })
                            f.path
                        }
                    }
                }) { Text("Export as JSON lines") }
                exported?.let { Text("Saved to $it", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.padding(top = 10.dp))
}
