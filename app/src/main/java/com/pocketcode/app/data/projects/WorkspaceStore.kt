package com.pocketcode.app.data.projects

import java.io.File

/**
 * Storage contract used by `WorkspaceSyncer` for the app-private mirror, SAF
 * project tree and sync base snapshot. [ProjectRepository] is the production
 * implementation; unit tests use an in-memory fake.
 */
interface WorkspaceStore {
    fun sanitizeRelative(path: String): String
    fun mirrorFile(projectId: String, path: String): File

    suspend fun writeLocalText(projectId: String, path: String, text: String): Boolean
    suspend fun writeLocalBytes(projectId: String, path: String, bytes: ByteArray): Boolean
    suspend fun createLocalDir(projectId: String, path: String): Boolean
    suspend fun readMirrorBytes(projectId: String, path: String): ByteArray?

    suspend fun pushBytes(projectId: String, treeUri: String, path: String, bytes: ByteArray): Boolean
    suspend fun pushText(projectId: String, treeUri: String, path: String, text: String): Boolean
    suspend fun pullRemote(projectId: String, treeUri: String, path: String): ProjectRepository.RemoteContent?
    suspend fun listRemote(treeUri: String): List<FileMeta>?
    suspend fun readRemoteBytes(treeUri: String, path: String): ByteArray?
    suspend fun createRemoteDir(treeUri: String, path: String): Boolean
    suspend fun deleteRemote(projectId: String, treeUri: String, path: String): Boolean
    suspend fun renameRemote(projectId: String, treeUri: String, oldPath: String, newName: String): Boolean

    suspend fun loadSnapshot(projectId: String): ProjectSnapshot
    suspend fun saveSnapshot(projectId: String, snapshot: ProjectSnapshot)
    suspend fun rebuildSnapshot(projectId: String, treeUri: String): ProjectSnapshot?
}
