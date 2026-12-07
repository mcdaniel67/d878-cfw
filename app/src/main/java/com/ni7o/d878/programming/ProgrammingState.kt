package com.ni7o.d878.programming

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.AtomicFile
import androidx.compose.runtime.mutableStateOf
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.Executors

internal class ProgrammingState private constructor(private val context: Context) {
    companion object {
        @Volatile private var instance: ProgrammingState? = null
        fun get(context: Context): ProgrammingState = instance ?: synchronized(this) {
            instance ?: ProgrammingState(context.applicationContext).also { instance = it }
        }
    }

    val manager = context.getSystemService(UsbManager::class.java)
    private val journal = AtomicFile(File(context.noBackupFilesDir, "codeplug-recovery.bin"))
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    val snapshot = mutableStateOf<Codeplug?>(null)
    val busy = mutableStateOf(false)
    val notice = mutableStateOf("")
    val recovery = mutableStateOf(runCatching { readBackup()?.phase }.getOrNull())

    fun read(device: UsbDevice) = operation(device, "Opening radio…") {
        lateinit var result: Codeplug
        session {
            val model = codeplugModel(read(0x02fa0010, 8))
            result = Codeplug.read(model, ::report, ::read)
        }
        showSnapshot(result)
    }

    fun openDump(uri: Uri) = task("Opening USB backup…") {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("Could not open the backup")
        val result = ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { stream ->
            val file = stream.channel
            require(file.size() == 0x08000000L) { "Choose a 128 MB logical USB NAND dump made with radio.py" }
            fun read(address: Int, count: Int): ByteArray {
                val buffer = ByteBuffer.allocate(count)
                file.position(address.toLong())
                while (buffer.hasRemaining()) {
                    if (file.read(buffer) <= 0) throw IOException("The backup ended before a codeplug record")
                }
                return buffer.array()
            }
            Codeplug.read(codeplugModel(read(0x02fa0010, 8)), ::report, ::read)
        }
        showSnapshot(result)
    }

    fun apply(device: UsbDevice) {
        val source = snapshot.value ?: return
        val blocks = source.changes()
        if (blocks.isEmpty()) return
        operation(device, "Checking for changes on the radio…") {
            session {
                val model = codeplugModel(read(0x02fa0010, 8))
                if (model != source.model) throw IOException("Radio model changed. Read its codeplug again.")
                if (readBackup()?.phase in setOf(Phase.APPLYING, Phase.RESTORING)) {
                    throw IOException("Verify or restore the pending write before starting another.")
                }
                val identity = read(0x02fa0030, 32)
                if (!identity.contentEquals(source.identity)) {
                    throw IOException("The connected radio differs from the one you read.")
                }
                if (!source.directoryMatches(::read)) {
                    throw IOException("The radio directory has changed. Read it again before writing.")
                }
                for (block in blocks) {
                    if (!read(block.address, 16).contentEquals(block.original)) {
                        throw IOException("The codeplug has changed. Read it again before writing.")
                    }
                }
                saveBackup(Backup(model, identity, Phase.APPLYING, blocks))
                report("Writing changes. Keep the radio connected.")
                for (block in blocks) write(block, block.edited)
            }
            main.post {
                snapshot.value = null
                notice.value = "The radio accepted the write and is restarting. Use Verify write to read it back."
            }
        }
    }

    fun verify(device: UsbDevice) = operation(device, "Reading back the changed blocks…") {
        val backup = readBackup() ?: throw IOException("No programming write is saved on this phone")
        val restoring = backup.phase == Phase.RESTORING || backup.phase == Phase.RESTORED
        session {
            val model = codeplugModel(read(0x02fa0010, 8))
            checkIdentity(model, backup)
            for (block in backup.blocks) {
                val expected = if (restoring) block.original else block.edited
                if (!read(block.address, 16).contentEquals(expected)) {
                    throw IOException("Readback differs. The original bytes are still available under Restore previous values.")
                }
            }
        }
        saveBackup(backup.copy(phase = if (restoring) Phase.RESTORED else Phase.VERIFIED))
        report(if (restoring) "Original values verified on the radio" else "Every changed block verified on the radio")
    }

    fun restore(device: UsbDevice) = operation(device, "Checking the radio against the recovery copy…") {
        val backup = readBackup() ?: throw IOException("No programming write is saved on this phone")
        session {
            val model = codeplugModel(read(0x02fa0010, 8))
            checkIdentity(model, backup)
            val restore = backup.blocks.filter { block ->
                val current = read(block.address, 16)
                if (!current.contentEquals(block.original) && !current.contentEquals(block.edited)) {
                    throw IOException("This codeplug changed after the backup. Restore would overwrite newer data.")
                }
                !current.contentEquals(block.original)
            }
            saveBackup(backup.copy(phase = Phase.RESTORING))
            for (block in restore.asReversed()) write(block, block.original)
        }
        main.post {
            snapshot.value = null
            notice.value = "The radio is restarting. Use Verify write to confirm the original values."
        }
    }

    private fun ProgrammingLink.checkIdentity(model: String, backup: Backup) {
        if (model != backup.model || !read(0x02fa0030, 32).contentEquals(backup.identity)) {
            throw IOException("The connected radio does not match the recovery copy")
        }
    }

    private fun operation(
        device: UsbDevice,
        status: String,
        action: ProgrammingLink.() -> Unit,
    ) = task(status) {
        openProgrammingUsb(manager, device).use { wire -> ProgrammingLink(wire).action() }
    }

    private fun task(status: String, action: () -> Unit) {
        if (busy.value) return
        busy.value = true
        notice.value = status
        worker.execute {
            try {
                action()
            } catch (error: Exception) {
                report(error.message ?: "Programming failed")
            } finally {
                val phase = runCatching { readBackup()?.phase }.getOrNull()
                main.post {
                    recovery.value = phase
                    busy.value = false
                }
            }
        }
    }

    private fun report(message: String) {
        main.post { notice.value = message }
    }

    private fun showSnapshot(codeplug: Codeplug) {
        main.post {
            snapshot.value = codeplug
            notice.value = "Read ${codeplug.model}. Edits stay on your phone until you write them."
        }
    }

    private data class Backup(
        val model: String, val identity: ByteArray, val phase: Phase, val blocks: List<CodeplugBlock>,
    )

    enum class Phase { APPLYING, VERIFIED, RESTORING, RESTORED }

    private fun saveBackup(backup: Backup) {
        val stream = journal.startWrite()
        try {
            val output = DataOutputStream(stream)
            output.writeInt(0x44383738)
            output.writeUTF(backup.model)
            output.write(backup.identity)
            output.writeUTF(backup.phase.name)
            output.writeInt(backup.blocks.size)
            for (block in backup.blocks) {
                output.writeInt(block.address)
                output.write(block.original)
                output.write(block.edited)
            }
            output.flush()
            journal.finishWrite(stream)
        } catch (failure: Exception) {
            journal.failWrite(stream)
            throw failure
        }
    }

    private fun readBackup(): Backup? {
        val file = try {
            journal.openRead()
        } catch (_: FileNotFoundException) {
            return null
        }
        return DataInputStream(file).use { input ->
            check(input.readInt() == 0x44383738) { "The programming recovery copy is invalid" }
            val model = input.readUTF()
            val identity = ByteArray(32).also(input::readFully)
            val phase = Phase.valueOf(input.readUTF())
            val count = input.readInt()
            check(count in 1..150_000) { "The programming recovery copy has an invalid block count" }
            val blocks = List(count) {
                val address = input.readInt()
                check(CodeplugLayout.writable(address)) { "The recovery copy contains an invalid address" }
                CodeplugBlock(address, ByteArray(16).also(input::readFully), ByteArray(16).also(input::readFully))
            }
            Backup(model, identity, phase, blocks)
        }
    }
}
