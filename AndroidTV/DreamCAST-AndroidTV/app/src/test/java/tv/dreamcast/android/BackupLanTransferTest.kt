package tv.dreamcast.android

import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupLanTransferTest {
    @Test
    fun servesDownloadAndStagesExactlyOneUpload() = runBlocking {
        val upload = AtomicReference<ByteArray?>()
        val encrypted = "encrypted archive".toByteArray()
        val incoming = "incoming archive".toByteArray()
        val transfer = BackupLanTransfer(InetAddress.getByName("127.0.0.1"), encrypted) {
            upload.compareAndSet(null, it)
        }
        val serving = launch(Dispatchers.IO) { transfer.serve() }
        try {
            val page = URL(transfer.url).readText()
            assertTrue(page.contains("Download encrypted backup"))
            assertArrayEquals(encrypted, URL("${transfer.url}/download").openStream().use { it.readBytes() })

            fun uploadFile(): Int {
                val connection = URL("${transfer.url}/restore").openConnection() as HttpURLConnection
                return try {
                    connection.requestMethod = "POST"
                    connection.setRequestProperty("X-DreamCAST-Transfer", "restore")
                    connection.setFixedLengthStreamingMode(incoming.size)
                    connection.doOutput = true
                    connection.outputStream.use { it.write(incoming) }
                    connection.responseCode
                } finally {
                    connection.disconnect()
                }
            }
            assertEquals(202, uploadFile())
            assertArrayEquals(incoming, upload.get())
            assertEquals(409, uploadFile())
        } finally {
            transfer.close()
            serving.join()
        }
    }
}
