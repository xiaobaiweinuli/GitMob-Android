package com.gitmob.app.ui.repocode

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SubdirectoryArrowLeft
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gitmob.app.R
import com.gitmob.app.core.permission.RepoPermission
import com.gitmob.app.core.storage.SafSelection
import com.gitmob.app.data.model.RepoContentSource
import com.gitmob.app.data.model.RepoEntryType
import com.gitmob.app.data.model.RepoForkSyncInfo
import com.gitmob.app.data.model.RepoForkSyncStatus
import com.gitmob.app.data.model.RepoLinkTarget
import com.gitmob.app.ui.common.ActionButtonContent
import com.gitmob.app.ui.common.ActionIconButton
import com.gitmob.app.ui.common.ActionProgressIcon
import com.gitmob.app.ui.common.AppDropdownMenu as DropdownMenu
import com.gitmob.app.ui.common.AppDropdownMenuItem as DropdownMenuItem
import com.gitmob.app.ui.common.RepositoryContextTitle
import com.gitmob.app.ui.common.informationItem
import com.gitmob.app.ui.common.pressClickable
import com.gitmob.app.ui.icons.FileIcon
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoCodeScreen(
    owner: String,
    name: String,
    source: RepoContentSource,
    permission: RepoPermission?,
    onBack: () -> Unit,
    onSearch: (RepoLinkTarget, Boolean) -> Unit,
    onOwnerClick: (String) -> Unit,
    onRepositoryClick: (String, String) -> Unit,
    onAdd: (RepoLinkTarget) -> Unit,
    onDirectoryClick: (RepoLinkTarget) -> Unit,
    onFileClick: (RepoLinkTarget) -> Unit,
    onCreateSyncPullRequest: (RepoForkSyncInfo) -> Unit,
    onExistingSyncPullRequest: (Int) -> Unit,
    viewModel: RepoCodeViewModel = hiltViewModel(),
) {
    LaunchedEffect(owner, name, source) { viewModel.init(owner, name, source, permission) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val target = state.target
    val context = LocalContext.current
    val uploadMessage = stringResource(R.string.repo_upload_commit)
    var addMenuExpanded by remember { mutableStateOf(false) }
    var downloadMenuExpanded by remember(owner, name, source) { mutableStateOf(false) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNullOrEmpty()) return@rememberLauncherForActivityResult
        viewModel.uploadFiles(SafSelection.Documents(uris), uploadMessage)
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        viewModel.uploadFiles(SafSelection.Tree(uri), uploadMessage)
    }
    val folderZipPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        viewModel.exportCurrentFolder { bytes ->
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri, "w")?.use { output ->
                    output.write(bytes)
                } ?: throw IOException("Unable to open the selected document")
            }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    RepositoryContextTitle(
                        owner = owner,
                        repository = name,
                        pageTitle = stringResource(R.string.repo_code),
                        onOwnerClick = onOwnerClick,
                        onRepositoryClick = onRepositoryClick,
                    )
                },
                navigationIcon = { ActionIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.common_back)) } },
                actions = {
                    ActionIconButton(onClick = { state.tree?.let { onSearch(RepoLinkTarget(it.ref, it.path), it.isFork) } }, enabled = state.tree != null) {
                        Icon(Icons.Default.Search, stringResource(R.string.repo_code_search))
                    }
                    if (state.tree?.isFork == true && state.tree?.isCommitSnapshot == false) {
                        ActionIconButton(onClick = viewModel::openSync, enabled = !state.isSyncBusy) {
                            ActionProgressIcon(state.isSyncBusy, busyDescription = stringResource(R.string.repo_sync_title)) { Icon(Icons.Default.Sync, stringResource(R.string.repo_sync_title)) }
                        }
                    }
                    if (target != null) Box {
                        ActionIconButton(
                            onClick = {
                                if (target.path.isBlank()) viewModel.downloadArchive() else downloadMenuExpanded = true
                            },
                            enabled = !state.openingDownload && !state.isFolderExporting,
                        ) {
                            ActionProgressIcon(busy = state.openingDownload || state.isFolderExporting, busyDescription = stringResource(if (target.path.isBlank()) R.string.repo_download_archive else R.string.common_download)) { Icon(Icons.Default.Download, stringResource(if (target.path.isBlank()) R.string.repo_download_archive else R.string.common_download)) }
                        }
                        DropdownMenu(expanded = downloadMenuExpanded, onDismissRequest = { downloadMenuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.repo_download_archive)) },
                                leadingIcon = { Icon(Icons.Default.Archive, null) },
                                onClick = { downloadMenuExpanded = false; viewModel.downloadArchive() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.repo_download_folder)) },
                                leadingIcon = { Icon(Icons.Default.Folder, null) },
                                onClick = { downloadMenuExpanded = false; folderZipPicker.launch(folderZipFileName(name, target.ref, target.path)) },
                            )
                        }
                    }
                    if (state.tree?.isCommitSnapshot == false && state.capabilities.canPush && state.capabilities.canPushToProtectedBranch && state.tree?.isArchived == false) {
                        androidx.compose.foundation.layout.Box {
                            ActionIconButton(onClick = { addMenuExpanded = true }, enabled = !state.isUploading) {
                                ActionProgressIcon(busy = state.isUploading, busyDescription = stringResource(R.string.repo_add_file)) { Icon(Icons.Default.Add, stringResource(R.string.repo_add_file)) }
                            }
                            DropdownMenu(expanded = addMenuExpanded, onDismissRequest = { addMenuExpanded = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.repo_add_file)) }, onClick = { addMenuExpanded = false; target?.let(onAdd) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.repo_upload_files)) }, onClick = { addMenuExpanded = false; filePicker.launch(arrayOf("*/*")) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.repo_upload_folder)) }, onClick = { addMenuExpanded = false; folderPicker.launch(null) })
                            }
                        }
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (target != null) RepoCodeLocation(target.ref, target.path) { onDirectoryClick(target.copy(path = it)) }
            HorizontalDivider()
            when {
                state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.loadFailed || state.tree == null -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(stringResource(R.string.common_load_failed))
                    TextButton(onClick = viewModel::retry, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.TextButtonContentPadding) { Text(stringResource(R.string.common_retry)) }
                }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val location = requireNotNull(target)
                    if (location.path.isNotBlank()) item(key = "parent") {
                        RepoCodeRow(
                            name = stringResource(R.string.repo_code_parent),
                            icon = {
                                Icon(
                                    Icons.Default.SubdirectoryArrowLeft,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            onClick = { onDirectoryClick(location.copy(path = location.path.trimEnd('/').substringBeforeLast('/', ""))) },
                        )
                    }
                    items(state.tree!!.entries, key = { it.path }) { entry ->
                        val directory = entry.type == RepoEntryType.DIRECTORY
                        RepoCodeRow(
                            name = entry.name,
                            icon = { FileIcon(path = entry.path, type = entry.type, languageName = entry.languageName) },
                            size = entry.size?.takeIf { it >= 0 && !directory }?.let { Formatter.formatShortFileSize(context, it) },
                            showChevron = directory,
                            onClick = { if (directory) onDirectoryClick(location.copy(path = entry.path)) else onFileClick(location.copy(path = entry.path)) },
                        )
                    }
                    if (state.tree!!.entries.isEmpty()) item {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.common_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    if (state.isFolderExporting) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.repo_downloading_folder)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.folderExportTotal > 0) {
                        LinearProgressIndicator(
                            progress = { state.folderExportCompleted.toFloat() / state.folderExportTotal },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            pluralStringResource(
                                R.plurals.repo_folder_download_progress,
                                state.folderExportTotal,
                                state.folderExportCompleted,
                                state.folderExportTotal,
                            ),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(stringResource(R.string.repo_collecting_folder_files))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::cancelFolderExport, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.TextButtonContentPadding) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
    if (state.isSyncDialogOpen) {
        ForkSyncDialog(
            owner = owner,
            name = name,
            state = state,
            dismiss = viewModel::dismissSync,
            retry = viewModel::openSync,
            merge = viewModel::mergeUpstream,
            showDiscard = { viewModel.showDiscardConfirmation(true) },
            hideDiscard = { viewModel.showDiscardConfirmation(false) },
            discard = viewModel::discardAndAlign,
            showPullRequest = { viewModel.showSyncPullRequestConfirmation(true) },
            hidePullRequest = { viewModel.showSyncPullRequestConfirmation(false) },
            pullRequest = { viewModel.openSyncPullRequest(onExistingSyncPullRequest, onCreateSyncPullRequest) },
        )
    }
}

@Composable
private fun RepoCodeLocation(ref: String, path: String, onDirectoryClick: (String) -> Unit) {
    val segments = remember(path) { path.split('/').filter(String::isNotBlank) }
    val pathScroll = rememberScrollState()
    LaunchedEffect(path, pathScroll.maxValue) { pathScroll.scrollTo(pathScroll.maxValue) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Filled.AltRoute, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(ref, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(pathScroll),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (segments.isEmpty()) {
                Text(stringResource(R.string.repo_code_root), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 16.dp))
            } else {
                TextButton(onClick = { onDirectoryClick("") }, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.TextButtonContentPadding) { Text(stringResource(R.string.repo_code_root), maxLines = 1) }
                segments.forEachIndexed { index, segment ->
                    Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (index == segments.lastIndex) {
                        Text(segment, style = MaterialTheme.typography.bodyMedium, maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp))
                    } else {
                        TextButton(onClick = { onDirectoryClick(segments.take(index + 1).joinToString("/")) }, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.TextButtonContentPadding) { Text(segment, maxLines = 1) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RepoCodeRow(
    name: String,
    icon: @Composable () -> Unit,
    size: String? = null,
    showChevron: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().informationItem().pressClickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        icon()
        Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (showChevron) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (size != null) {
            Text(size, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun ForkSyncDialog(
    owner: String,
    name: String,
    state: RepoCodeUiState,
    dismiss: () -> Unit,
    retry: () -> Unit,
    merge: () -> Unit,
    showDiscard: () -> Unit,
    hideDiscard: () -> Unit,
    discard: (String) -> Unit,
    showPullRequest: () -> Unit,
    hidePullRequest: () -> Unit,
    pullRequest: () -> Unit,
) {
    val info = state.syncInfo
    val direction = if (info?.upstreamOwner != null && info.upstreamName != null) {
        stringResource(R.string.repo_sync_direction, info.upstreamOwner, info.upstreamName, info.branch, owner, name)
    } else null
    if (state.showDiscardConfirmation && info != null && state.canDiscardAndAlign) {
        val discardCount = requireNotNull(info.discardCount)
        var confirmation by remember(info.branch, info.currentOid, info.upstreamOid) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = hideDiscard,
            modifier = Modifier.padding(horizontal = 24.dp),
            properties = DialogProperties(usePlatformDefaultWidth = false),
            title = { Text(stringResource(R.string.repo_sync_discard_title)) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    direction?.let { Text(it) }
                    Text(pluralStringResource(R.plurals.repo_sync_discard_warning, discardCount, discardCount), color = MaterialTheme.colorScheme.error)
                    info.currentOid?.let { Text(stringResource(R.string.repo_sync_current_head, it.take(12))) }
                    info.upstreamOid?.let { Text(stringResource(R.string.repo_sync_upstream_head, it.take(12))) }
                    OutlinedTextField(
                        value = confirmation,
                        onValueChange = { confirmation = it },
                        label = { Text(stringResource(R.string.repo_sync_confirm_branch)) },
                        singleLine = true,
                        enabled = !state.isSyncBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                    )
                }
            },
            dismissButton = { TextButton(onClick = hideDiscard, enabled = !state.isSyncBusy, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.TextButtonContentPadding) { Text(stringResource(R.string.common_cancel)) } },
            confirmButton = {
                Button(
                    onClick = { discard(confirmation) },
                    enabled = confirmation == info.branch && !state.isSyncBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                    shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.ContentPadding,
                ) {
                    ActionButtonContent(busy = state.isSyncing, label = stringResource(R.string.repo_sync_discard))
                }
            },
        )
        return
    }
    if (state.showSyncPullRequestConfirmation && info?.upstreamOwner != null && info.upstreamName != null) {
        AlertDialog(
            onDismissRequest = hidePullRequest,
            title = { Text(stringResource(R.string.repo_sync_pr_title)) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.repo_sync_pr_base, owner, name, info.branch))
                    Text(stringResource(R.string.repo_sync_pr_head, info.upstreamOwner, info.upstreamName, info.branch))
                    Text(stringResource(R.string.repo_sync_pr_hint))
                }
            },
            dismissButton = { TextButton(onClick = hidePullRequest, enabled = !state.isSyncBusy, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.TextButtonContentPadding) { Text(stringResource(R.string.common_cancel)) } },
            confirmButton = {
                Button(onClick = pullRequest, enabled = !state.isSyncBusy, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.ContentPadding) {
                    ActionButtonContent(busy = state.isCheckingSyncPullRequest, label = stringResource(R.string.common_continue))
                }
            },
        )
        return
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.repo_sync_title)) },
        text = {
            when {
                state.isLoadingSync -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                info == null -> Text(stringResource(R.string.common_load_failed))
                else -> ForkSyncContent(info, state, direction, showDiscard, showPullRequest)
            }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !state.isSyncBusy, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.TextButtonContentPadding) { Text(stringResource(R.string.common_cancel)) } },
        confirmButton = {
            if (info?.status == RepoForkSyncStatus.READY && info.behindBy > 0 && state.capabilities.canPush) {
                Button(onClick = merge, enabled = !state.isSyncBusy, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.ContentPadding) {
                    ActionButtonContent(busy = state.isSyncing, label = stringResource(R.string.repo_sync_merge))
                }
            } else if (info == null && !state.isLoadingSync) {
                Button(onClick = retry, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.ContentPadding) { Text(stringResource(R.string.common_retry)) }
            }
        },
    )
}

@Composable
private fun ForkSyncContent(
    info: RepoForkSyncInfo,
    state: RepoCodeUiState,
    direction: String?,
    showDiscard: () -> Unit,
    pullRequest: () -> Unit,
) {
    Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        direction?.let { Text(it) }
        when (info.status) {
            RepoForkSyncStatus.NOT_FORK -> Text(stringResource(R.string.repo_sync_not_fork))
            RepoForkSyncStatus.MISSING_UPSTREAM -> Text(stringResource(R.string.repo_sync_missing_upstream))
            RepoForkSyncStatus.MISSING_UPSTREAM_BRANCH -> Text(stringResource(R.string.repo_sync_missing_branch))
            RepoForkSyncStatus.EMPTY_BRANCH -> Text(stringResource(R.string.repo_sync_empty_branch))
            RepoForkSyncStatus.NO_COMMON_ANCESTOR -> Text(stringResource(R.string.repo_sync_no_common_ancestor))
            RepoForkSyncStatus.READY -> {
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(
                        stringResource(
                            R.string.repo_sync_counts,
                            pluralStringResource(R.plurals.repo_sync_ahead, info.aheadBy, info.aheadBy),
                            pluralStringResource(R.plurals.repo_sync_behind, info.behindBy, info.behindBy),
                        ),
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
                if (info.behindBy == 0) Text(stringResource(R.string.repo_sync_up_to_date))
                if (state.syncHasConflict) Text(stringResource(R.string.repo_sync_conflict), color = MaterialTheme.colorScheme.error)
                if (info.behindBy > 0) Text(stringResource(R.string.repo_sync_merge_hint), style = MaterialTheme.typography.bodySmall)
                if (info.behindBy > 0 && state.tree?.isArchived == false) {
                    TextButton(onClick = pullRequest, enabled = !state.isSyncBusy, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.TextButtonContentPadding) { ActionButtonContent(busy = state.isCheckingSyncPullRequest, label = stringResource(R.string.repo_sync_pr)) }
                }
            }
        }
        if (info.status == RepoForkSyncStatus.READY || info.status == RepoForkSyncStatus.NO_COMMON_ANCESTOR) {
            if (!state.capabilities.canPush) Text(stringResource(R.string.repo_sync_no_permission))
            if (state.canDiscardAndAlign) {
                val discardCount = requireNotNull(info.discardCount)
                TextButton(
                    onClick = showDiscard,
                    enabled = !state.isSyncBusy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.TextButtonContentPadding,
                ) { Text(pluralStringResource(R.plurals.repo_sync_discard_count, discardCount, discardCount)) }
            }
        }
    }
}

internal fun folderZipFileName(repositoryName: String, ref: String, path: String): String {
    val folderName = path.trim('/').substringAfterLast('/').ifBlank { repositoryName }
    val safeRef = ref.removePrefix("refs/heads/").replace('/', '-')
    return "$repositoryName-$folderName-$safeRef.zip"
}
