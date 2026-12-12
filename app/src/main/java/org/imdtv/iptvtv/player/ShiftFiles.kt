package org.imdtv.iptvtv.player

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import org.imdtv.iptvtv.recording.Connected
import org.imdtv.iptvtv.recording.SmbSettings
import org.imdtv.iptvtv.recording.connectShare
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Where live pause (#79) keeps one channel's files: a folder on the box or a USB drive, or a network share (#131).
 * [Timeshift] and [HlsShift] write each file from one thread and read it back from the player's while it grows.
 */
interface ShiftFiles {
    fun writer(name: String): Writer
    fun reader(name: String): Reader
    fun delete(name: String)
    /** Everything this channel kept, when it closes. */
    fun deleteAll()

    interface Writer : Closeable { fun write(pos: Long, b: ByteArray, off: Int, len: Int) }
    /** [read] fills [len] bytes, which the caller knows are written. */
    interface Reader : Closeable { fun read(pos: Long, into: ByteArray, at: Int, len: Int) }
}

class LocalShiftFiles(private val dir: File) : ShiftFiles {
    override fun writer(name: String): ShiftFiles.Writer {
        dir.mkdirs()
        val f = RandomAccessFile(File(dir, name), "rw")
        return object : ShiftFiles.Writer {
            override fun write(pos: Long, b: ByteArray, off: Int, len: Int) { f.seek(pos); f.write(b, off, len) }
            override fun close() = f.close()
        }
    }

    override fun reader(name: String): ShiftFiles.Reader {
        val f = RandomAccessFile(File(dir, name), "r")
        return object : ShiftFiles.Reader {
            override fun read(pos: Long, into: ByteArray, at: Int, len: Int) { f.seek(pos); f.readFully(into, at, len) }
            override fun close() = f.close()
        }
    }

    override fun delete(name: String) { File(dir, name).delete() }
    override fun deleteAll() { dir.deleteRecursively() }
}

/**
 * One channel's folder on the Recording network share: <its folder>\IMD TV live pause\<[box]>\<[session]>. One connection for
 * the channel, opened by the first file (the saving thread, not the main one), which also clears what this box left there
 * (the app was stopped before it could). Reads come [READ_AHEAD] at a time: the player asks ~9 KB a read, one round trip each was too many.
 */
class SmbShiftFiles(private val s: SmbSettings, box: String, private val session: String) : ShiftFiles {
    private val boxPath = (s.folder.split('/', '\\') + listOf(FOLDER, box)).filter { it.isNotBlank() }
    private val base = boxPath + session
    private val path = base.joinToString("\\")
    private var connected: Connected? = null
    @Volatile private var gone = false

    @Synchronized private fun share() = connected?.share ?: run {
        if (gone) throw IOException("closed")
        val c = connectShare(s)
        try {
            var p = ""
            // folderExists throws, not false, on servers that answer STATUS_NO_SUCH_FILE (impacket's test share).
            base.forEach { part -> p = if (p.isEmpty()) part else "$p\\$part"; if (runCatching { c.share.folderExists(p) }.getOrDefault(false) != true) c.share.mkdir(p) }
            val mine = boxPath.joinToString("\\")
            c.share.list(mine).map { it.fileName }.filter { it != "." && it != ".." && it != session }
                .forEach { runCatching { c.share.rmdir("$mine\\$it", true) } }
        } catch (e: Exception) { c.close(); throw e as? IOException ?: IOException(e) }
        connected = c
        c.share
    }

    private fun of(name: String) = "$path\\$name"

    override fun writer(name: String): ShiftFiles.Writer {
        val f = try {
            share().openFile(of(name), setOf(AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN_IF, setOf(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)) // as "rw": a retry carries on in the same file
        } catch (e: IOException) { throw e } catch (e: Exception) { throw IOException(e) }
        return object : ShiftFiles.Writer {
            override fun write(pos: Long, b: ByteArray, off: Int, len: Int) = smb { f.write(b, pos, off, len); Unit }
            override fun close() { runCatching { f.close() } }
        }
    }

    override fun reader(name: String): ShiftFiles.Reader {
        val f = smb { share().openFile(of(name), setOf(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN, setOf(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)) }
        return object : ShiftFiles.Reader {
            private val ahead = ByteArray(READ_AHEAD)
            private var start = 0L
            private var size = 0

            override fun read(pos: Long, into: ByteArray, at: Int, len: Int) {
                var done = 0
                while (done < len) {
                    val p = pos + done
                    if (p < start || p >= start + size) {
                        start = p; size = 0
                        val n = smb { f.read(ahead, p, 0, ahead.size) }
                        if (n <= 0) throw IOException("live pause file ended early")
                        size = n
                    }
                    val take = minOf(len - done, (start + size - p).toInt())
                    System.arraycopy(ahead, (p - start).toInt(), into, at + done, take)
                    done += take
                }
            }

            override fun close() { runCatching { f.close() } }
        }
    }

    override fun delete(name: String) { runCatching { share().rm(of(name)) } }

    override fun deleteAll() {
        val c = synchronized(this) { gone = true; connected.also { connected = null } } ?: return
        runCatching { c.share.rmdir(path, true) }
        c.close()
    }

    /** smbj's own errors (SMBApiException, its transport ones) as IOException: the buffers treat those as storage failures. */
    private inline fun <T> smb(block: () -> T): T = try { block() } catch (e: IOException) { throw e } catch (e: RuntimeException) { throw IOException(e) }

    private companion object {
        const val READ_AHEAD = 512 shl 10
        const val FOLDER = "IMD TV live pause"
    }
}
