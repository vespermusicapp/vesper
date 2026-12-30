package `in`.nishantapps.vesper.sandbox

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import `in`.nishantapps.vesper.VesperApplication
import vesper.core.SdkEndpoint
import vesper.core.SessionHost
import vesper.sdk.*
import vesper.sdk.StandaloneUiProtocol as Protocol

/** Official standalone UI apps only. No documents, layout or platform objects cross this service. */
class StandaloneUiService : Service() {
    private val handler = Handler(Looper.getMainLooper(), ::receive)
    private val inbox = Messenger(handler)
    private data class Client(
        val uid: Int, val peer: Messenger, val death: IBinder.DeathRecipient,
        val session: SessionHost.Session, val channel: HostSdkChannel, var visible: Boolean = false
    )
    private val clients = mutableMapOf<IBinder, Client>()
    private val grants = setOf(
        Capability.PLAYER_READ, Capability.PLAYER_CONTROL, Capability.QUEUE_READ, Capability.QUEUE_EDIT,
        Capability.DISCOVERY_READ, Capability.SEARCH_ONLINE, Capability.LIBRARY_READ, Capability.LIBRARY_EDIT,
        Capability.DOWNLOAD_READ, Capability.DOWNLOAD_CONTROL, Capability.LYRICS_READ, Capability.ACCOUNT_STATUS,
        Capability.SETTINGS_READ, Capability.SETTINGS_EDIT, Capability.AUDIO_SETTINGS_READ, Capability.AUDIO_SETTINGS_EDIT,
        Capability.ARTWORK_READ
    )
    override fun onBind(intent: Intent): IBinder = inbox.binder

    private fun trusted(uid: Int): Boolean =
        uid >= 0 && packageManager.getPackagesForUid(uid)?.any { Protocol.isOfficialUiPackage(it) } == true &&
            packageManager.checkSignatures(android.os.Process.myUid(), uid) == PackageManager.SIGNATURE_MATCH

    private fun receive(message: Message): Boolean {
        if (!trusted(message.sendingUid)) return true
        val peer = message.replyTo ?: return true
        val binder = peer.binder
        if (message.what == Protocol.HELLO) {
            if (message.arg1 != SDK_VERSION || message.arg2 != Protocol.VERSION) {
                runCatching { peer.send(sdkMessage(SDK_CLOSE)) }
                return true
            }
            // One bounded session per signed UI UID; Original and Material may coexist.
            clients.values.filter { it.uid == message.sendingUid }.map { it.peer.binder }.forEach(::closeClient)
            val death = IBinder.DeathRecipient { handler.post { closeClient(binder) } }
            var opened: SessionHost.Session? = null
            try {
                binder.linkToDeath(death, 0)
                val room = (application as VesperApplication).playbackRoom
                room.connectPlayback()
                room.startSecondaryInitialization()
                val session = room.openSdkSession(grants)
                opened = session
                val channel = HostSdkChannel(SdkEndpoint(session.api), { send(binder, it) }, { closeClient(binder) })
                clients[binder] = Client(message.sendingUid, peer, death, session, channel)
                send(binder, Message.obtain(null, Protocol.READY, SDK_VERSION, Protocol.VERSION).apply {
                    data = Bundle().apply { putStringArrayList("grants", ArrayList(grants.map { it.name })) }
                })
            } catch (_: Exception) {
                if (binder in clients) closeClient(binder) else {
                    opened?.close()
                    runCatching { binder.unlinkToDeath(death, 0) }
                    runCatching { peer.send(sdkMessage(SDK_CLOSE)) }
                }
            }
        } else {
            val client = clients[binder] ?: return true
            if (client.uid != message.sendingUid) return true
            when (message.what) {
                SDK_CALL, SDK_WATCH, SDK_CANCEL, SDK_ACK -> client.channel.receive(message)
                Protocol.VISIBILITY -> { client.visible = message.arg1 == 1; updateVisibility() }
                SDK_CLOSE -> closeClient(binder)
            }
        }
        return true
    }
    private fun updateVisibility() {
        (application as VesperApplication).setStandaloneUiVisible(clients.values.any { it.visible })
    }
    private fun send(binder: IBinder, message: Message) {
        try { clients[binder]?.peer?.send(message) } catch (_: RemoteException) { closeClient(binder) }
    }
    private fun closeClient(binder: IBinder) {
        val client = clients.remove(binder) ?: return
        runCatching { binder.unlinkToDeath(client.death, 0) }
        client.channel.close()
        client.session.close()
        runCatching { client.peer.send(sdkMessage(SDK_CLOSE)) }
        updateVisibility()
    }
    private fun closeAll() { clients.keys.toList().forEach(::closeClient) }
    override fun onUnbind(intent: Intent): Boolean { closeAll(); return super.onUnbind(intent) }
    override fun onDestroy() { closeAll(); super.onDestroy() }
}
