package `in`.cricbid.offline

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

@Suppress("MissingPermission")
class Transport(
    val adapter: BluetoothAdapter,
    val onMessage: (Peer, String) -> Unit,
    val onStatus: (String) -> Unit
) {
    private val secureUuid = UUID.fromString("e312d2f8-45d1-4cc2-a2a8-70bc820a8911")
    private val insecureUuid = UUID.fromString("e312d2f8-45d1-4cc2-a2a8-70bc820a8912")
    private val pool = Executors.newCachedThreadPool()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var serverSecure: BluetoothServerSocket? = null
    private var serverInsecure: BluetoothServerSocket? = null
    private var keepAliveTask: ScheduledFuture<*>? = null

    @Volatile
    private var closed = false
    val peers = CopyOnWriteArrayList<Peer>()

    inner class Peer(val socket: BluetoothSocket) {
        @Volatile
        var id = ""
        private val writer = Executors.newSingleThreadExecutor()
        private val out = DataOutputStream(socket.outputStream)

        fun send(s: String) {
            if (closed || writer.isShutdown) return
            runCatching {
                writer.execute {
                    try {
                        val b = s.toByteArray(Charsets.UTF_8)
                        out.writeInt(b.size)
                        out.write(b)
                        out.flush()
                    } catch (_: Exception) {
                        close()
                    }
                }
            }
        }

        fun close() {
            runCatching { socket.close() }
            writer.shutdownNow()
            peers.remove(this)
        }

        fun read() {
            try {
                val input = DataInputStream(socket.inputStream)
                while (!closed) {
                    val n = input.readInt()
                    require(n in 1..2_000_000)
                    val b = ByteArray(n)
                    input.readFully(b)
                    val raw = b.toString(Charsets.UTF_8)
                    if (raw == "{\"type\":\"ping\"}") continue
                    onMessage(this, raw)
                }
            } catch (_: Exception) {
            } finally {
                val wasJoined = id.isNotEmpty()
                close()
                if (!closed && wasJoined) {
                    onStatus("Peer disconnected (${peers.count { it.id.isNotEmpty() }} connected)")
                }
            }
        }
    }

    private fun startKeepAlive() {
        keepAliveTask?.cancel(false)
        keepAliveTask = scheduler.scheduleAtFixedRate({
            if (!closed) {
                peers.forEach { it.send("{\"type\":\"ping\"}") }
            }
        }, 6, 6, TimeUnit.SECONDS)
    }

    private fun attach(s: BluetoothSocket): Peer {
        val p = Peer(s)
        peers.add(p)
        pool.execute { p.read() }
        return p
    }

    private fun acceptLoop(server: BluetoothServerSocket?) {
        if (server == null) return
        while (!closed) {
            try {
                val s = server.accept()
                if (peers.size >= 9) s.close() else attach(s)
            } catch (e: Exception) {
                if (!closed) onStatus("Host listener notice: ${e.message}")
                break
            }
        }
    }

    fun host() {
        startKeepAlive()
        pool.execute {
            try {
                serverSecure = adapter.listenUsingRfcommWithServiceRecord("CricBid", secureUuid)
                serverInsecure = runCatching {
                    adapter.listenUsingInsecureRfcommWithServiceRecord("CricBidOpen", insecureUuid)
                }.getOrNull()
                onStatus("Room listening (Bluetooth Ready)")
                pool.execute { acceptLoop(serverInsecure) }
                acceptLoop(serverSecure)
            } catch (e: Exception) {
                if (!closed) onStatus("Host error: ${e.message}")
            }
        }
    }

    fun connect(device: BluetoothDevice, hello: String) {
        startKeepAlive()
        pool.execute {
            try {
                adapter.cancelDiscovery()
            } catch (_: Exception) {
            }

            val attempts: List<Pair<String, () -> BluetoothSocket>> = listOf(
                "Connecting via Bluetooth..." to { device.createRfcommSocketToServiceRecord(secureUuid) },
                "Retrying fast Bluetooth channel..." to { device.createInsecureRfcommSocketToServiceRecord(insecureUuid) },
                "Retrying compatibility channel..." to { device.createInsecureRfcommSocketToServiceRecord(secureUuid) }
            )

            var connectedSocket: BluetoothSocket? = null
            var lastErr: Exception? = null

            for ((idx, attempt) in attempts.withIndex()) {
                if (closed) return@execute
                onStatus(attempt.first)
                var sock: BluetoothSocket? = null
                try {
                    sock = attempt.second()
                    sock.connect()
                    connectedSocket = sock
                    break
                } catch (e: Exception) {
                    lastErr = e
                    runCatching { sock?.close() }
                    if (idx < attempts.lastIndex) {
                        runCatching { Thread.sleep(500L) }
                    }
                }
            }

            val finalSocket = connectedSocket
            if (finalSocket == null) {
                if (!closed) {
                    onStatus("Connection failed: ${lastErr?.message ?: "Make sure Host room is open"}")
                }
                return@execute
            }

            if (closed) {
                runCatching { finalSocket.close() }
            } else {
                val p = attach(finalSocket)
                p.id = "host" // Mark client peer active so unexpected drop reports cleanly
                p.send(hello)
                onStatus("Connected • Joining room...")
            }
        }
    }

    fun broadcast(s: String) {
        peers.filter { it.id.isNotEmpty() }.forEach { it.send(s) }
    }

    fun connectedCount(): Int = peers.count { it.id.isNotEmpty() }

    fun close() {
        closed = true
        keepAliveTask?.cancel(true)
        runCatching { serverSecure?.close() }
        runCatching { serverInsecure?.close() }
        peers.forEach { it.close() }
        pool.shutdownNow()
        scheduler.shutdownNow()
    }
}
