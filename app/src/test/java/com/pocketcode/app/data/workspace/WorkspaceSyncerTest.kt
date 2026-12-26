package com.pocketcode.app.data.workspace

import com.pocketcode.app.data.projects.FileMeta
import com.pocketcode.app.data.projects.ProjectRepository
import com.pocketcode.app.data.projects.ProjectSnapshot
import com.pocketcode.app.data.projects.SnapshotEntry
import com.pocketcode.app.data.projects.WorkspaceStore
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WorkspaceSyncerTest {

    private val project = WorkspaceSyncer.ProjectRef("project-1", "content://tree/project", "Pocket")

    @Test
    fun pollDoesNotTreatConcurrentOwnPushAsExternalChange() = runTest {
        val store = FakeStore()
        val syncer = WorkspaceSyncer(store, StandardTestDispatcher(testScheduler))
        syncer.attach(project)

        val path = "FIRSTPHY/second.py"
        store.seedRemoteAndSnapshot(path, "x = 1\n")
        syncer.saveMirror(path, "x = 1\n")
        val gate = CompletableDeferred<Unit>()
        store.listGate = gate

        var outcome: WorkspaceSyncer.PollOutcome? = null
        val pollJob = launch { outcome = syncer.poll(mapOf(path to LocalState.CLEAN)) }
        runCurrent()
        assertTrue("poll should be inside listRemote", store.listRemoteCalls == 1)

        // Autosave updates the mirror and queues its SAF push while the poll
        // has already captured the old remote listing.
        assertTrue(syncer.saveMirror(path, "x = 2\n"))
        syncer.enqueuePush(this, path)
        runCurrent()

        // The push must wait for the in-flight poll instead of updating the
        // remote and snapshot halfway through the comparison.
        assertEquals(0, store.pushCalls)

        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(pollJob.isCompleted)
        val result = outcome as WorkspaceSyncer.PollOutcome.Ok
        assertTrue("own push must not surface as a remote delta", result.deltas.isEmpty())
        assertEquals(1, store.pushCalls)
        val entry = store.snapshot.files[path]
        assertNotNull(entry)
        assertEquals("x = 2\n".toByteArray().size.toLong(), entry!!.size)

        // The next poll with the new remote state and a dirty buffer is quiet.
        store.listGate = null
        val next = syncer.poll(mapOf(path to LocalState.DIRTY)) as WorkspaceSyncer.PollOutcome.Ok
        assertTrue(next.deltas.isEmpty())
    }

    @Test
    fun remoteContentMatchingLocalMirrorIsAdoptedAsOwnSave() = runTest {
        val store = FakeStore()
        val syncer = WorkspaceSyncer(store, StandardTestDispatcher(testScheduler))
        syncer.attach(project)

        val path = "FIRSTPHY/second.py"
        store.seedRemoteAndSnapshot(path, "x = 1\n")
        // Simulate an own push whose remote write landed but whose snapshot
        // update was not visible yet: remote and mirror hold the new content,
        // base snapshot still holds the old version.
        store.setRemote(path, "x = 22\n")
        syncer.saveMirror(path, "x = 22\n")

        val outcome = syncer.poll(mapOf(path to LocalState.DIRTY)) as WorkspaceSyncer.PollOutcome.Ok
        assertTrue("matching local bytes must not prompt", outcome.deltas.isEmpty())
        assertEquals("x = 22\n".toByteArray().size.toLong(), store.snapshot.files[path]?.size)

        // A genuinely different remote edit still reports a conflict.
        store.setRemote(path, "x = 999\n")
        val conflict = syncer.poll(mapOf(path to LocalState.DIRTY)) as WorkspaceSyncer.PollOutcome.Ok
        assertEquals(1, conflict.deltas.size)
        assertEquals(RemoteState.MODIFIED, conflict.deltas.single().remote)
        assertTrue(conflict.deltas.single().decision is ConflictDecision.Conflict)
    }

    @Test
    fun metadataOnlyDriftNormalizesSnapshotAndStopsRehashing() = runTest {
        val store = FakeStore()
        val syncer = WorkspaceSyncer(store, StandardTestDispatcher(testScheduler))
        syncer.attach(project)

        val path = "FIRSTPHY/second.py"
        store.seedRemoteAndSnapshot(path, "print('hi')\n")
        // Provider reports a different mtime for unchanged content.
        store.remoteMtime[path] = 9999L

        val first = syncer.poll(emptyMap()) as WorkspaceSyncer.PollOutcome.Ok
        assertTrue(first.deltas.isEmpty())
        assertEquals(1, store.remoteReadCalls)
        assertEquals(9999L, store.snapshot.files[path]?.mtime)

        val second = syncer.poll(emptyMap()) as WorkspaceSyncer.PollOutcome.Ok
        assertTrue(second.deltas.isEmpty())
        assertEquals("normalized snapshot should skip remote hashing", 1, store.remoteReadCalls)
    }

    private class FakeStore : WorkspaceStore {
        val remote = LinkedHashMap<String, ByteArray>()
        val remoteMtime = HashMap<String, Long>()
        val mirror = HashMap<String, ByteArray>()
        var snapshot = ProjectSnapshot()
        var listGate: CompletableDeferred<Unit>? = null
        var listRemoteCalls = 0
        var pushCalls = 0
        var remoteReadCalls = 0
        private var clock = 1000L

        fun seedRemoteAndSnapshot(path: String, text: String) {
            val bytes = text.toByteArray()
            val mtime = ++clock
            remote[path] = bytes
            remoteMtime[path] = mtime
            snapshot = ProjectSnapshot(
                files = mapOf(
                    path to SnapshotEntry(
                        size = bytes.size.toLong(),
                        mtime = mtime,
                        sha256 = ProjectRepository.sha256Hex(bytes),
                    ),
                ),
            )
        }

        fun setRemote(path: String, text: String) {
            val bytes = text.toByteArray()
            remote[path] = bytes
            remoteMtime[path] = ++clock
        }

        override fun sanitizeRelative(path: String): String =
            path.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }.joinToString("/")

        override fun mirrorFile(projectId: String, path: String): File = File(path)

        override suspend fun writeLocalText(projectId: String, path: String, text: String): Boolean {
            mirror[path] = text.toByteArray()
            return true
        }

        override suspend fun writeLocalBytes(projectId: String, path: String, bytes: ByteArray): Boolean {
            mirror[path] = bytes.copyOf()
            return true
        }

        override suspend fun createLocalDir(projectId: String, path: String): Boolean = true

        override suspend fun readMirrorBytes(projectId: String, path: String): ByteArray? = mirror[path]?.copyOf()

        override suspend fun pushBytes(
            projectId: String,
            treeUri: String,
            path: String,
            bytes: ByteArray,
        ): Boolean {
            pushCalls++
            val copy = bytes.copyOf()
            remote[path] = copy
            remoteMtime[path] = ++clock
            snapshot = snapshot.copy(
                files = snapshot.files + (
                    path to SnapshotEntry(
                        size = copy.size.toLong(),
                        mtime = remoteMtime[path]!!,
                        sha256 = ProjectRepository.sha256Hex(copy),
                    )
                ),
            )
            return true
        }

        override suspend fun pushText(
            projectId: String,
            treeUri: String,
            path: String,
            text: String,
        ): Boolean {
            val bytes = text.toByteArray()
            remote[path] = bytes
            remoteMtime[path] = ++clock
            snapshot = snapshot.copy(
                files = snapshot.files + (
                    path to SnapshotEntry(
                        size = bytes.size.toLong(),
                        mtime = remoteMtime[path]!!,
                        sha256 = ProjectRepository.sha256Hex(bytes),
                    )
                ),
            )
            return true
        }

        override suspend fun pullRemote(
            projectId: String,
            treeUri: String,
            path: String,
        ): ProjectRepository.RemoteContent? {
            val bytes = remote[path] ?: return null
            mirror[path] = bytes.copyOf()
            val mtime = remoteMtime[path] ?: 0L
            snapshot = snapshot.copy(
                files = snapshot.files + (
                    path to SnapshotEntry(
                        size = bytes.size.toLong(),
                        mtime = mtime,
                        sha256 = ProjectRepository.sha256Hex(bytes),
                    )
                ),
            )
            return ProjectRepository.RemoteContent(bytes.copyOf(), bytes.size.toLong(), mtime)
        }

        override suspend fun listRemote(treeUri: String): List<FileMeta>? {
            listRemoteCalls++
            val listing = remote.map { (path, bytes) ->
                FileMeta(path, bytes.size.toLong(), remoteMtime[path] ?: 0L)
            }
            listGate?.await()
            return listing
        }

        override suspend fun readRemoteBytes(treeUri: String, path: String): ByteArray? {
            remoteReadCalls++
            return remote[path]?.copyOf()
        }

        override suspend fun createRemoteDir(treeUri: String, path: String): Boolean = true

        override suspend fun deleteRemote(projectId: String, treeUri: String, path: String): Boolean {
            remote.remove(path)
            snapshot = snapshot.copy(files = snapshot.files - path)
            return true
        }

        override suspend fun renameRemote(
            projectId: String,
            treeUri: String,
            oldPath: String,
            newName: String,
        ): Boolean = false

        override suspend fun loadSnapshot(projectId: String): ProjectSnapshot = snapshot.copy()

        override suspend fun saveSnapshot(projectId: String, snapshot: ProjectSnapshot) {
            this.snapshot = snapshot.copy()
        }

        override suspend fun rebuildSnapshot(projectId: String, treeUri: String): ProjectSnapshot = snapshot.copy()
    }
}
