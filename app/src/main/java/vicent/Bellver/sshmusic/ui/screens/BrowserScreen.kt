package vicent.Bellver.sshmusic.ui.screens

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vicent.Bellver.sshmusic.playback.folderDisplayName
import vicent.Bellver.sshmusic.playback.parseTrackMetadata
import vicent.Bellver.sshmusic.ssh.RemoteEntry
import vicent.Bellver.sshmusic.ssh.SshState
import vicent.Bellver.sshmusic.ssh.buildBreadcrumbs
import vicent.Bellver.sshmusic.ssh.filterEntries
import vicent.Bellver.sshmusic.ssh.parentRemotePath
import vicent.Bellver.sshmusic.ui.BrowserUiState
import vicent.Bellver.sshmusic.ui.PlayerUiState
import vicent.Bellver.sshmusic.ui.components.MiniPlayer

@Composable
fun BrowserScreen(
    connected: SshState.Connected,
    browser: BrowserUiState,
    currentPath: String?,
    filter: String,
    playerState: PlayerUiState,
    controllerReady: Boolean,
    randomLoading: Boolean,
    onOpenFolder: (RemoteEntry) -> Unit,
    onPlayTrack: (RemoteEntry) -> Unit,
    onPlayRandom: () -> Unit,
    onNavigate: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onRefresh: () -> Unit,
    onRetryLoad: () -> Unit,
    onDismissError: () -> Unit,
    onFilterChange: (String) -> Unit,
    onClearFilter: () -> Unit,
    onDisconnect: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onStopPlayback: () -> Unit,
    onRetryPlayback: () -> Unit,
    onCheckUpdates: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val entries = browser.entries
    val filtered = remember(entries, filter) { filterEntries(entries, filter) }
    val listState = rememberLazyListState()
    var showDisconnectDialog by remember { mutableStateOf(false) }

    val canGoUp = currentPath != null && parentRemotePath(currentPath) != currentPath
    BackHandler(enabled = filter.isNotEmpty() || canGoUp) {
        if (filter.isNotEmpty()) onClearFilter() else onNavigateUp()
    }

    LaunchedEffect(currentPath, filter, browser.isLoading) {
        if (!browser.isLoading && filtered.isNotEmpty() && listState.firstVisibleItemIndex > 0) {
            listState.scrollToItem(0)
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            BrowserHeader(
                connected = connected,
                isLoading = browser.isLoading,
                randomLoading = randomLoading,
                onPlayRandom = onPlayRandom,
                onRefresh = onRefresh,
                onCheckUpdates = onCheckUpdates,
                onDisconnectRequest = { showDisconnectDialog = true }
            )
        },
        bottomBar = {
            if (playerState.hasMedia) {
                MiniPlayer(
                    state = playerState,
                    controllerReady = controllerReady,
                    onTogglePlayPause = onTogglePlayPause,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onSeek = onSeek,
                    onStop = onStopPlayback,
                    onRetry = onRetryPlayback
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .then(if (!playerState.hasMedia) Modifier.navigationBarsPadding() else Modifier)
        ) {
            if (currentPath != null) {
                PathBar(
                    currentPath = currentPath,
                    enabled = !browser.isLoading,
                    onNavigateUp = onNavigateUp,
                    onNavigate = onNavigate
                )
            }

            if (entries.isNotEmpty() || filter.isNotEmpty()) {
                SearchField(
                    filter = filter,
                    onFilterChange = onFilterChange,
                    onClearFilter = onClearFilter
                )
            }

            when {
                browser.isLoading && entries.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "Llegint la carpeta…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }

                browser.errorMessage != null && entries.isEmpty() -> {
                    FullErrorState(
                        message = browser.errorMessage,
                        onRetry = onRetryLoad
                    )
                }

                entries.isEmpty() -> {
                    EmptyState(
                        icon = Icons.Rounded.LibraryMusic,
                        title = "Aquesta carpeta no té música",
                        subtitle = "Aquí no hi ha cap carpeta ni cap fitxer d'àudio compatible. " +
                            "Prova una altra ubicació o puja de carpeta.",
                        actionLabel = if (canGoUp) "Torna enrere" else null,
                        onAction = if (canGoUp) onNavigateUp else null
                    )
                }

                else -> {
                    if (browser.isLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (browser.errorMessage != null) {
                        InlineErrorBanner(
                            message = browser.errorMessage,
                            onRetry = onRetryLoad,
                            onDismiss = onDismissError
                        )
                    }
                    EntriesCountRow(entries = entries, filtered = filtered, filter = filter)

                    if (filtered.isEmpty()) {
                        NoResultsState(
                            filter = filter,
                            onClearFilter = onClearFilter
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = 2.dp,
                                bottom = 12.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            items(
                                items = filtered,
                                key = { it.path },
                                contentType = { if (it.isDirectory) "folder" else "track" }
                            ) { entry ->
                                val isCurrent = !entry.isDirectory && playerState.currentMediaId == entry.path
                                EntryRow(
                                    entry = entry,
                                    isCurrent = isCurrent,
                                    isPlaying = isCurrent && playerState.isPlaying,
                                    onClick = {
                                        if (entry.isDirectory) {
                                            onOpenFolder(entry)
                                        } else {
                                            onPlayTrack(entry)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { showDisconnectDialog = false },
            icon = { Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null) },
            title = { Text("Desconnectar del servidor?") },
            text = {
                Column {
                    Text("Es tancarà la sessió SSH i s'aturarà la reproducció.")
                    if (connected.hostKeyFingerprint.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Clau del servidor: ${connected.hostKeyFingerprint}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDisconnectDialog = false
                        onDisconnect()
                    }
                ) { Text("Desconnecta") }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectDialog = false }) { Text("Cancel·la") }
            }
        )
    }
}

@Composable
private fun BrowserHeader(
    connected: SshState.Connected,
    isLoading: Boolean,
    randomLoading: Boolean,
    onPlayRandom: () -> Unit,
    onRefresh: () -> Unit,
    onCheckUpdates: () -> Unit,
    onDisconnectRequest: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surface,
        tonalElevation = 1.dp,
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(colors.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = colors.onPrimaryContainer,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "sshMusic",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    maxLines = 1
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF22C55E))
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "${connected.username}@${connected.host}:${connected.port}",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onPlayRandom, enabled = !isLoading && !randomLoading) {
                if (randomLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Shuffle, contentDescription = "Reprodueix aleatòriament")
                }
            }
            IconButton(onClick = onRefresh, enabled = !isLoading) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Actualitza la carpeta")
            }
            IconButton(onClick = onCheckUpdates) {
                Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = "Busca actualitzacions")
            }
            IconButton(onClick = onDisconnectRequest) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Desconnecta")
            }
        }
    }
}

@Composable
private fun PathBar(
    currentPath: String,
    enabled: Boolean,
    onNavigateUp: () -> Unit,
    onNavigate: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val crumbs = remember(currentPath) { buildBreadcrumbs(currentPath) }
    val rowState = rememberLazyListState()
    LaunchedEffect(crumbs) {
        if (crumbs.isNotEmpty()) rowState.animateScrollToItem(crumbs.lastIndex)
    }
    val canGoUp = parentRemotePath(currentPath) != currentPath

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 6.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onNavigateUp, enabled = enabled && canGoUp) {
            Icon(Icons.Rounded.ArrowUpward, contentDescription = "Carpeta superior")
        }
        LazyRow(
            state = rowState,
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(crumbs, key = { _, crumb -> crumb.path }) { index, crumb ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (index > 0) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = colors.outline,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Surface(
                        onClick = { onNavigate(crumb.path) },
                        enabled = enabled && !crumb.isCurrent,
                        shape = RoundedCornerShape(8.dp),
                        color = if (crumb.isCurrent) {
                            colors.primaryContainer
                        } else {
                            Color.Transparent
                        }
                    ) {
                        Text(
                            text = crumb.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (crumb.isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (crumb.isCurrent) {
                                colors.onPrimaryContainer
                            } else {
                                colors.onSurfaceVariant
                            },
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    filter: String,
    onFilterChange: (String) -> Unit,
    onClearFilter: () -> Unit
) {
    OutlinedTextField(
        value = filter,
        onValueChange = onFilterChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp),
        placeholder = { Text("Cerca carpetes o cançons…") },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (filter.isNotEmpty()) {
            {
                IconButton(onClick = onClearFilter) {
                    Icon(Icons.Rounded.Close, contentDescription = "Esborra la cerca")
                }
            }
        } else {
            null
        },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
    )
}

@Composable
private fun EntriesCountRow(
    entries: List<RemoteEntry>,
    filtered: List<RemoteEntry>,
    filter: String
) {
    val folders = entries.count { it.isDirectory }
    val tracks = entries.size - folders
    val text = if (filter.isBlank()) {
        "${pluralize(folders, "carpeta", "carpetes")} · ${pluralize(tracks, "cançó", "cançons")}"
    } else {
        "${filtered.size} de ${entries.size} elements"
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 4.dp)
    )
}

@Composable
private fun EntryRow(
    entry: RemoteEntry,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val info = remember(entry.name) { parseTrackMetadata(entry.name) }
    val sizeText = remember(entry.sizeBytes) {
        Formatter.formatShortFileSize(context, entry.sizeBytes)
    }

    val title = if (entry.isDirectory) entry.name else info.title
    val subtitle = if (entry.isDirectory) {
        "Carpeta"
    } else {
        val base = listOfNotNull(info.artist, sizeText).joinToString(" · ")
        if (isCurrent) {
            if (isPlaying) "Reproduint ara · " else "En pausa · "
        } else {
            base
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (isCurrent) colors.primaryContainer.copy(alpha = 0.65f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(
                    if (entry.isDirectory) {
                        colors.secondaryContainer
                    } else {
                        colors.tertiaryContainer.copy(alpha = 0.8f)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (entry.isDirectory) {
                    Icons.Rounded.Folder
                } else {
                    Icons.Rounded.Audiotrack
                },
                contentDescription = null,
                tint = if (entry.isDirectory) {
                    colors.onSecondaryContainer
                } else {
                    colors.onTertiaryContainer
                },
                modifier = Modifier.size(25.dp)
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (isCurrent) colors.primary else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        when {
            entry.isDirectory -> Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.outline,
                modifier = Modifier.size(22.dp)
            )

            isCurrent -> Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = if (isPlaying) "En reproducció" else "Pista actual",
                tint = colors.primary,
                modifier = Modifier.size(22.dp)
            )

            else -> Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Reprodueix",
                tint = colors.outline,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun InlineErrorBanner(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.errorContainer,
        contentColor = colors.onErrorContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onRetry,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Text("Reintenta")
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Tanca l'avís",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun FullErrorState(
    message: String,
    onRetry: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = colors.errorContainer,
            modifier = Modifier.size(84.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = colors.onErrorContainer,
                    modifier = Modifier.size(40.dp)
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = "No s'ha pogut obrir la carpeta",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            color = colors.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onRetry, shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Torna-ho a provar")
        }
    }
}

@Composable
private fun EmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = colors.surfaceVariant,
            modifier = Modifier.size(84.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(40.dp)
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            color = colors.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(14.dp))
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
private fun NoResultsState(
    filter: String,
    onClearFilter: () -> Unit
) {
    EmptyState(
        icon = Icons.Rounded.SearchOff,
        title = "Cap coincidència",
        subtitle = "No hi ha cap carpeta ni cap cançó que coincideixi amb «$filter».",
        actionLabel = "Esborra la cerca",
        onAction = onClearFilter
    )
}

private fun pluralize(count: Int, singular: String, plural: String): String =
    "$count ${if (count == 1) singular else plural}"
