package `in`.cricbid.offline
import android.bluetooth.*
import java.io.*
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

@Suppress("MissingPermission")
class Transport(val adapter:BluetoothAdapter, val onMessage:(Peer, String)->Unit, val onStatus:(String)->Unit) {
    private val uuid=UUID.fromString("e312d2f8-45d1-4cc2-a2a8-70bc820a8911")
    private val pool=Executors.newCachedThreadPool()
    private var server:BluetoothServerSocket?=null
    @Volatile private var closed=false
    val peers=CopyOnWriteArrayList<Peer>()
    inner class Peer(val socket:BluetoothSocket) {
        @Volatile var id=""
        private val writer=Executors.newSingleThreadExecutor()
        private val out=DataOutputStream(socket.outputStream)
        fun send(s:String) { if(!writer.isShutdown) runCatching {writer.execute { try {val b=s.toByteArray(Charsets.UTF_8); out.writeInt(b.size);out.write(b);out.flush()} catch(e:Exception){close()} }} }
        fun close(){runCatching{socket.close()};writer.shutdownNow();peers.remove(this)}
        fun read(){try {val input=DataInputStream(socket.inputStream);while(!closed){val n=input.readInt();require(n in 1..2_000_000);val b=ByteArray(n);input.readFully(b);onMessage(this,b.toString(Charsets.UTF_8))}}catch(e:Exception){ }finally{close();if(!closed)onStatus("Bluetooth peer disconnected")}}
    }
    private fun attach(s:BluetoothSocket):Peer {val p=Peer(s);peers.add(p);pool.execute{p.read()};return p}
    fun host(){pool.execute{try{server=adapter.listenUsingRfcommWithServiceRecord("CricBid",uuid);onStatus("Room listening");while(!closed){val s=server!!.accept();if(peers.size>=9)s.close() else attach(s)}}catch(e:Exception){if(!closed)onStatus("Host error: ${e.message}")}}}
    fun connect(device:BluetoothDevice, hello:String){pool.execute{try{adapter.cancelDiscovery();val s=device.createRfcommSocketToServiceRecord(uuid);s.connect();if(closed)s.close() else {attach(s).send(hello);onStatus("Connected; joining room")}}catch(e:Exception){if(!closed)onStatus("Connection failed: ${e.message}")}}}
    fun broadcast(s:String){peers.filter{it.id.isNotEmpty()}.forEach{it.send(s)}}
    fun close(){closed=true;runCatching{server?.close()};peers.forEach{it.close()};pool.shutdownNow()}
}
