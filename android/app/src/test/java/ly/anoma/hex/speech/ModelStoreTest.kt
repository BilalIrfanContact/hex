package ly.anoma.hex.speech

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Delete download while a transfer runs: a download asked for at once starts, and the stopped transfer, still unwinding,
 * never touches the new one's part file or state. No network: the transfers are their start, file access and end. */
class ModelStoreTest {
    private val store = ModelStore.english
    private fun part(dir: File) = File(dir, store.fileName.substringBeforeLast('.') + ".part")

    @Test fun aDownloadAskedForRightAfterADeleteStartsAndTheStoppedOneLeavesItsFileAlone() {
        val dir = createTempDirectory().toFile()
        val part = part(dir)
        val old = store.begin()
        store.owned(old) { part.writeBytes(byteArrayOf(9, 9)) }
        assertTrue(store.downloading)
        store.deleteIn(dir)
        assertFalse("a delete frees the store at once", store.downloading)
        assertFalse(part.exists())
        val new = store.begin()
        store.owned(new) { part.writeBytes(byteArrayOf(1, 2, 3)) }
        // The stopped transfer can't delete, truncate or write the new one's part file.
        assertThrows(ModelStore.Deleted::class.java) { store.owned(old) { part.delete() } }
        assertThrows(ModelStore.Deleted::class.java) { store.owned(old) { FileOutputStream(part, false).close() } }
        assertEquals(3L, part.length())
        // Its end leaves the new download's file and state alone; the new one's own end frees the store.
        assertTrue(store.endedStopped(old, dir))
        assertTrue(part.exists())
        assertTrue(store.downloading)
        assertFalse(store.endedStopped(new, dir))
        assertFalse(store.downloading)
        store.deleteIn(dir)
    }

    @Test fun aStoppedTransferWithNothingAfterItClearsWhatItWroteLast() {
        val dir = createTempDirectory().toFile()
        val part = part(dir)
        val old = store.begin()
        store.deleteIn(dir)
        part.writeBytes(byteArrayOf(1)) // a last write already under way when the delete came
        assertTrue(store.endedStopped(old, dir))
        assertFalse(part.exists())
        assertEquals(ModelStore.State.Available, store.state.value)
        assertFalse(store.downloading)
    }

    @Test fun theFirstHinglishModelsFilesAreDeletedAndNoOthers() {
        val dir = createTempDirectory().toFile()
        val old = listOf("whisper-small-hinglish-51b03b72.bin", "whisper-small-hinglish-51b03b72.part").map { File(dir, it) }
        val kept = listOf(ModelStore.small, ModelStore.english, ModelStore.hinglish).map { File(dir, it.fileName) }
        (old + kept).forEach { it.writeBytes(byteArrayOf(1)) }
        ModelStore.deleteRetiredIn(dir)
        assertTrue(old.none(File::exists))
        assertTrue(kept.all(File::exists))
    }

    @Test fun aDownloadIsRedirectedOnlyWithinTheHostsThatServeModels() {
        for (host in listOf("huggingface.co", "us.cdn.hf.co", "github.com", "release-assets.githubusercontent.com"))
            assertTrue(host, hostsModels(host))
        for (host in listOf("github.com.example.org", "raw.githubusercontent.com", "evilcdn.hf.co", "example.org"))
            assertFalse(host, hostsModels(host))
    }

    @Test fun aMatchingVerificationStampSkipsRehashingAndAStaleStampDeletesCorruptedFiles() {
        val dir = createTempDirectory().toFile()
        val model = File(dir, store.fileName)
        RandomAccessFile(model, "rw").use { it.setLength(135373280L) }
        val stamp = store.stampOf(model)
        store.deleteIn(createTempDirectory().toFile()) // clear in-memory `checked`
        // Matching stamp trusts the previously verified file without hashing its contents.
        assertNotNull(store.verifiedIn(dir, storedStamp = stamp))
        // Changing mtime invalidates the stamp, forcing a full SHA-256 check that rejects the zero-filled file.
        store.deleteIn(createTempDirectory().toFile())
        model.setLastModified(model.lastModified() + 5_000L)
        var cleared = false
        assertNull(store.verifiedIn(dir, storedStamp = stamp, clearStamp = { cleared = true }))
        assertTrue(cleared)
        assertFalse(model.exists())
    }
}
