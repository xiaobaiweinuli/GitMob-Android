package com.gitmob.app.data.model

import com.gitmob.app.core.permission.RepoCapabilities
import com.gitmob.app.core.permission.RepoPermission

data class RepoGitActor(
    val login: String?,
    val displayName: String?,
    val email: String?,
    val avatarUrl: String?,
    val date: String?,
)

data class RepoCommitSummary(
    val oid: String,
    val abbreviatedOid: String,
    val headline: String,
    val body: String,
    val authoredDate: String?,
    val committedDate: String?,
    val author: RepoGitActor?,
    val committer: RepoGitActor?,
    val additions: Int,
    val deletions: Int,
    val changedFiles: Int?,
    val parentOids: List<String> = emptyList(),
    val url: String? = null,
) {
    val isMergeCommit: Boolean get() = parentOids.size > 1
}

enum class RepoEntryType { FILE, DIRECTORY, SUBMODULE, SYMLINK, UNKNOWN }

data class RepoTreeEntry(
    val name: String,
    val path: String,
    val type: RepoEntryType,
    val oid: String,
    val size: Long?,
    val extension: String?,
    val languageName: String?,
)

data class RepoCodeTree(
    val repositoryId: String,
    val permission: RepoPermission,
    val capabilities: RepoCapabilities,
    val isArchived: Boolean,
    val isFork: Boolean = false,
    val ref: String,
    val headOid: String,
    val path: String,
    val entries: List<RepoTreeEntry>,
    val isCommitSnapshot: Boolean = false,
)

sealed interface RepoPathContent {
    data object Directory : RepoPathContent
}

data class RepoFileContent(
    val repositoryId: String,
    val permission: RepoPermission,
    val capabilities: RepoCapabilities,
    val isArchived: Boolean,
    val ref: String,
    val headOid: String,
    val path: String,
    val oid: String,
    val byteSize: Long,
    val isBinary: Boolean,
    val isTruncated: Boolean,
    val text: String?,
    val isCommitSnapshot: Boolean = false,
) : RepoPathContent

enum class RepoChangedFileStatus { ADDED, MODIFIED, DELETED, RENAMED, COPIED, UNKNOWN }

data class RepoChangedFile(
    val filename: String,
    val previousFilename: String?,
    val status: RepoChangedFileStatus,
    val additions: Int,
    val deletions: Int,
    val changes: Int,
    val patch: String?,
    val blobUrl: String?,
    val rawUrl: String?,
    val contentsUrl: String?,
    val oid: String?,
)

data class RepoCommitDetail(
    val repositoryId: String,
    val permission: RepoPermission,
    val capabilities: RepoCapabilities,
    val isArchived: Boolean,
    val commit: RepoCommitSummary,
    val changedFiles: List<RepoChangedFile>,
    val changedFilesTruncated: Boolean,
)

data class RepoComparisonRefs(
    val baseOwner: String,
    val baseRepository: String,
    val baseRef: String,
    val headOwner: String,
    val headRepository: String,
    val headRef: String,
)

data class RepoComparison(
    val refs: RepoComparisonRefs,
    val status: String,
    val aheadBy: Int,
    val behindBy: Int,
    val totalCommits: Int,
    val commits: List<RepoCommitSummary>,
    val files: List<RepoChangedFile>,
    val additions: Int,
    val deletions: Int,
    val filesTruncated: Boolean,
    val commitsPage: Int,
    val commitsHasNextPage: Boolean,
)

sealed interface RepoComparisonResult {
    data class Available(val comparison: RepoComparison) : RepoComparisonResult
    data object NoCommonAncestor : RepoComparisonResult
}

enum class RepoForkSyncStatus {
    READY,
    NOT_FORK,
    MISSING_UPSTREAM,
    MISSING_UPSTREAM_BRANCH,
    EMPTY_BRANCH,
    NO_COMMON_ANCESTOR,
}

data class RepoForkSyncInfo(
    val repositoryId: String,
    val branch: String,
    val currentOid: String?,
    val upstreamRepositoryId: String?,
    val upstreamOwner: String?,
    val upstreamName: String?,
    val upstreamOid: String?,
    val status: RepoForkSyncStatus,
    val aheadBy: Int = 0,
    val behindBy: Int = 0,
    val currentHistoryCount: Int? = null,
) {
    val discardCount: Int?
        get() = when (status) {
            RepoForkSyncStatus.READY -> aheadBy
            RepoForkSyncStatus.NO_COMMON_ANCESTOR -> currentHistoryCount
            else -> null
        }
}

data class PagedRepoCommits(
    val repositoryId: String,
    val permission: RepoPermission,
    val capabilities: RepoCapabilities,
    val isArchived: Boolean,
    val ref: String,
    val headOid: String,
    val totalCount: Int,
    val items: List<RepoCommitSummary>,
    val hasNextPage: Boolean,
    val endCursor: String?,
)

sealed interface RepoPendingFileChange {
    val path: String

    data class Addition(
        override val path: String,
        val contentBase64: String,
    ) : RepoPendingFileChange

    data class Deletion(
        override val path: String,
    ) : RepoPendingFileChange
}
