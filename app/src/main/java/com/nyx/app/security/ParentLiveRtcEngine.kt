package com.nyx.app.security

import android.content.Context
import android.os.SystemClock
import android.os.Build
import com.nyx.app.net.ApiException
import com.nyx.app.net.ServerApi
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.Camera1Enumerator
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Consent-based WebRTC session. Only the child role captures camera/microphone, and only after
 * the child accepted the request and Android runtime permissions were granted in the foreground.
 * The peer connection is relay-only: direct peer-to-peer ICE is disabled to avoid exposing the
 * child's public IP address to the other participant.
 */
class ParentLiveRtcEngine(
    context: Context,
    private val api: ServerApi,
    private val sessionId: String,
    private val childSide: Boolean,
    private val audioVideo: Boolean,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val closed = AtomicBoolean(false)
    private val resourcesReleased = AtomicBoolean(false)
    private val _localVideo = MutableStateFlow<VideoTrack?>(null)
    val localVideo: StateFlow<VideoTrack?> = _localVideo
    private val _remoteVideo = MutableStateFlow<VideoTrack?>(null)
    val remoteVideo: StateFlow<VideoTrack?> = _remoteVideo
    private val _status = MutableStateFlow("جارٍ الاتصال")
    val status: StateFlow<String> = _status

    private var egl: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var peer: PeerConnection? = null
    private var capturer: VideoCapturer? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var localTrack: VideoTrack? = null
    private var lastSignalId = 0L
    private val pendingCandidates = CopyOnWriteArrayList<IceCandidate>()
    private val remoteDescriptionReady = AtomicBoolean(false)

    suspend fun start() {
        check(!closed.get()) { "انتهت جلسة الإشراف" }
        if (childSide) {
            check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                "البث المباشر يتطلب Android 12 أو أحدث لإظهار مؤشرات الخصوصية الأصلية للكاميرا والمايك"
            }
        }
        initializeFactory()
        val servers = fetchTurnIceServers()
        peer = factory?.createPeerConnection(rtcConfiguration(servers), observer())
            ?: error("تعذر إنشاء اتصال آمن")

        if (childSide) {
            addChildMedia()
            val offer = createDescription(offer = true)
            setLocal(offer)
            sendSignal("offer", offer.description)
        } else {
            peer?.addTransceiver(
                org.webrtc.MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY),
            )
            if (audioVideo) {
                peer?.addTransceiver(
                    org.webrtc.MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                    RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY),
                )
            }
        }
        // No fixed session-duration cap. A per-participant server heartbeat expires a session
        // only after a device disconnects; the local watchdog also stops capture after prolonged
        // signalling loss so the camera/microphone are never left running without a live peer.
        scope.launch { pollSignals() }
        scope.launch { refreshTurnCredentials() }
    }

    private suspend fun fetchTurnIceServers(): List<PeerConnection.IceServer> {
        val response = api.call("GET", "/v1/parent-live/ice-config")
        val serversJson = response.optJSONArray("ice_servers") ?: JSONArray()
        val servers = mutableListOf<PeerConnection.IceServer>()
        for (i in 0 until serversJson.length()) {
            val item = serversJson.getJSONObject(i)
            val urls = item.optJSONArray("urls") ?: JSONArray()
            for (j in 0 until urls.length()) {
                val builder = PeerConnection.IceServer.builder(urls.getString(j))
                builder.setUsername(item.optString("username"))
                builder.setPassword(item.optString("credential"))
                servers.add(builder.createIceServer())
            }
        }
        if (servers.isEmpty()) error("البث المباشر غير متاح حاليًا.")
        return servers
    }

    private fun rtcConfiguration(
        servers: List<PeerConnection.IceServer>,
    ): PeerConnection.RTCConfiguration =
        PeerConnection.RTCConfiguration(servers).apply {
            iceTransportsType = PeerConnection.IceTransportsType.RELAY
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

    /**
     * Credentials are deliberately short-lived. Refreshing them keeps long sessions available
     * while forcing every active session to re-check the monthly free-tier guard. If usage is
     * stopped or usage cannot be verified, the local camera/microphone are ended immediately.
     */
    private suspend fun refreshTurnCredentials() {
        while (scope.coroutineContext.isActive && !closed.get()) {
            delay(TURN_CREDENTIAL_REFRESH_INTERVAL_MS)
            if (closed.get()) return
            try {
                val servers = fetchTurnIceServers()
                val connection = peer ?: return
                val updated = connection.setConfiguration(rtcConfiguration(servers))
                if (!updated) error("تعذر تجديد إعدادات الاتصال")
            } catch (_: Exception) {
                if (!closed.get()) {
                    _status.value = "تم إيقاف الجلسة لحماية حد الاستخدام أو تعذر تجديد الاتصال الآمن."
                    end()
                }
                return
            }
        }
    }

    private fun initializeFactory() {
        if (factory != null) return
        synchronized(FACTORY_LOCK) {
            if (!initialized.get()) {
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions.builder(appContext).createInitializationOptions(),
                )
                initialized.set(true)
            }
            egl = EglBase.create()
            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl!!.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl!!.eglBaseContext))
                .createPeerConnectionFactory()
        }
    }

    fun eglContext(): EglBase.Context? = egl?.eglBaseContext

    fun attachRemoteRenderer(renderer: org.webrtc.SurfaceViewRenderer) {
        _remoteVideo.value?.addSink(renderer)
    }

    fun attachLocalRenderer(renderer: org.webrtc.SurfaceViewRenderer) {
        _localVideo.value?.addSink(renderer)
    }

    private fun addChildMedia() {
        val pc = peer ?: error("WebRTC connection not ready")
        val f = factory ?: error("WebRTC factory not ready")
        val audioConstraints = MediaConstraints()
        val createdAudioSource = f.createAudioSource(audioConstraints)
        audioSource = createdAudioSource
        val createdAudioTrack = f.createAudioTrack("nyx-parent-live-audio", createdAudioSource)
        audioTrack = createdAudioTrack
        pc.addTrack(createdAudioTrack, listOf("nyx-parent-live"))

        if (audioVideo) {
            val enumerator = Camera2Enumerator(appContext)
            val cameraName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
                ?: enumerator.deviceNames.firstOrNull()
                ?: error("لا توجد كاميرا متاحة")
            capturer = enumerator.createCapturer(cameraName, null)
                ?: Camera1Enumerator(true).let { fallback ->
                    fallback.deviceNames.firstNotNullOfOrNull { fallback.createCapturer(it, null) }
                }
                ?: error("تعذر تشغيل الكاميرا")
            textureHelper = SurfaceTextureHelper.create("NyxParentLiveCamera", egl!!.eglBaseContext)
            val createdVideoSource = f.createVideoSource(false)
            videoSource = createdVideoSource
            val createdTextureHelper = textureHelper ?: error("تعذر تهيئة مسار الكاميرا")
            capturer!!.initialize(createdTextureHelper, appContext, createdVideoSource.capturerObserver)
            capturer!!.startCapture(640, 480, 20)
            val createdVideoTrack = f.createVideoTrack("nyx-parent-live-video", createdVideoSource)
            localTrack = createdVideoTrack
            _localVideo.value = createdVideoTrack
            pc.addTrack(createdVideoTrack, listOf("nyx-parent-live"))
        }
    }

    private fun observer() = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
            _status.value = when (state) {
                PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> "البث مباشر ومشفّر"
                PeerConnection.IceConnectionState.CHECKING -> "جارٍ إنشاء اتصال آمن"
                PeerConnection.IceConnectionState.DISCONNECTED -> "الاتصال انقطع مؤقتًا"
                PeerConnection.IceConnectionState.FAILED -> "فشل الاتصال؛ يجري إيقاف الكاميرا والمايك"
                PeerConnection.IceConnectionState.CLOSED -> "انتهت الجلسة"
                else -> "جارٍ الاتصال"
            }
            if (state == PeerConnection.IceConnectionState.FAILED) {
                scope.launch { end() }
            } else if (state == PeerConnection.IceConnectionState.DISCONNECTED) {
                scope.launch {
                    delay(10_000)
                    if (_status.value == "الاتصال انقطع مؤقتًا" && !closed.get()) end()
                }
            }
        }
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidate(candidate: IceCandidate) {
            val payload = JSONObject()
                .put("sdp_mid", candidate.sdpMid)
                .put("sdp_m_line_index", candidate.sdpMLineIndex)
                .put("candidate", candidate.sdp)
            scope.launch { runCatching { sendSignal("candidate", payload.toString()) } }
        }
        override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) = Unit
        override fun onAddStream(stream: org.webrtc.MediaStream) {
            stream.videoTracks.firstOrNull()?.let { _remoteVideo.value = it }
        }
        override fun onRemoveStream(stream: org.webrtc.MediaStream) {
            _remoteVideo.value = null
        }
        override fun onDataChannel(channel: org.webrtc.DataChannel) { channel.close() }
        override fun onRenegotiationNeeded() = Unit
        override fun onAddTrack(receiver: org.webrtc.RtpReceiver, streams: Array<out org.webrtc.MediaStream>) {
            (receiver.track() as? VideoTrack)?.let { _remoteVideo.value = it }
        }
        override fun onTrack(transceiver: RtpTransceiver) {
            (transceiver.receiver.track() as? VideoTrack)?.let { _remoteVideo.value = it }
        }
    }

    private suspend fun pollSignals() {
        var lastSuccessfulPollAt = SystemClock.elapsedRealtime()
        while (scope.coroutineContext.isActive && !closed.get()) {
            try {
                val response = api.call("GET", "/v1/parent-live/$sessionId/signals?after_id=$lastSignalId")
                lastSuccessfulPollAt = SystemClock.elapsedRealtime()
                val signals = response.optJSONArray("signals") ?: JSONArray()
                for (i in 0 until signals.length()) {
                    val item = signals.getJSONObject(i)
                    lastSignalId = maxOf(lastSignalId, item.optLong("id"))
                    handleSignal(item.optString("signal_type"), item.optString("payload"))
                }
            } catch (e: Exception) {
                if (closed.get()) break
                if (e is ApiException && (e.code == 404 || e.code == 410)) {
                    _status.value = "أنهى الطرف الآخر الجلسة أو انقطع الاتصال"
                    closeLocalResources()
                    break
                }
                if (SystemClock.elapsedRealtime() - lastSuccessfulPollAt >= 75_000L) {
                    _status.value = "انقطع الاتصال؛ تم إيقاف الكاميرا والمايك"
                    closeLocalResources()
                    break
                }
                _status.value = "تعذر تحديث الاتصال"
            }
            delay(800)
        }
    }

    private suspend fun handleSignal(type: String, payload: String) {
        val pc = peer ?: return
        when (type) {
            "offer" -> if (!childSide) {
                setRemote(SessionDescription(SessionDescription.Type.OFFER, payload))
                flushPendingCandidates()
                val answer = createDescription(offer = false)
                setLocal(answer)
                sendSignal("answer", answer.description)
            }
            "answer" -> if (childSide) {
                setRemote(SessionDescription(SessionDescription.Type.ANSWER, payload))
                flushPendingCandidates()
            }
            "candidate" -> {
                val candidate = JSONObject(payload)
                val ice = IceCandidate(
                    candidate.optString("sdp_mid"),
                    candidate.optInt("sdp_m_line_index"),
                    candidate.optString("candidate"),
                )
                if (remoteDescriptionReady.get()) pc.addIceCandidate(ice) else pendingCandidates.add(ice)
            }
        }
    }

    private suspend fun createDescription(offer: Boolean): SessionDescription = suspendCancellableCoroutine { cont ->
        val pc = peer ?: run { cont.resumeWithException(IllegalStateException("WebRTC connection not ready")); return@suspendCancellableCoroutine }
        val callback = object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) { if (cont.isActive) cont.resume(description) }
            override fun onSetSuccess() = Unit
            override fun onCreateFailure(error: String) { if (cont.isActive) cont.resumeWithException(IllegalStateException(error)) }
            override fun onSetFailure(error: String) = Unit
        }
        if (offer) pc.createOffer(callback, MediaConstraints()) else pc.createAnswer(callback, MediaConstraints())
    }

    private suspend fun setLocal(description: SessionDescription) = setDescription(description, local = true)
    private suspend fun setRemote(description: SessionDescription) = setDescription(description, local = false)

    private suspend fun setDescription(description: SessionDescription, local: Boolean) = suspendCancellableCoroutine { cont ->
        val pc = peer ?: run { cont.resumeWithException(IllegalStateException("WebRTC connection not ready")); return@suspendCancellableCoroutine }
        val callback = object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) = Unit
            override fun onSetSuccess() {
                if (!local) remoteDescriptionReady.set(true)
                if (cont.isActive) cont.resume(Unit)
            }
            override fun onCreateFailure(error: String) = Unit
            override fun onSetFailure(error: String) { if (cont.isActive) cont.resumeWithException(IllegalStateException(error)) }
        }
        if (local) pc.setLocalDescription(callback, description) else pc.setRemoteDescription(callback, description)
    }

    private fun flushPendingCandidates() {
        val pc = peer ?: return
        pendingCandidates.forEach { pc.addIceCandidate(it) }
        pendingCandidates.clear()
    }

    private suspend fun sendSignal(type: String, payload: String) {
        api.call("POST", "/v1/parent-live/$sessionId/signals", JSONObject().put("signal_type", type).put("payload", payload))
    }

    suspend fun end() {
        if (!closed.compareAndSet(false, true)) {
            disposeMediaResources()
            scope.cancel()
            return
        }
        // Stop camera/microphone synchronously before any network request can stall.
        disposeMediaResources()
        withContext(NonCancellable) {
            runCatching { api.call("POST", "/v1/parent-live/$sessionId/end", JSONObject()) }
        }
        scope.cancel()
    }

    fun closeLocalResources() {
        closed.set(true)
        disposeMediaResources()
        scope.cancel()
    }

    private fun disposeMediaResources() {
        if (!resourcesReleased.compareAndSet(false, true)) return
        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }
        runCatching { _localVideo.value?.dispose() }
        runCatching { _remoteVideo.value?.dispose() }
        runCatching { audioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { textureHelper?.dispose() }
        runCatching { peer?.close() }
        runCatching { peer?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { egl?.release() }
        peer = null
        factory = null
        _localVideo.value = null
        _remoteVideo.value = null
        _status.value = "انتهت الجلسة"
    }

    companion object {
        private const val TURN_CREDENTIAL_REFRESH_INTERVAL_MS = 5L * 60L * 1000L
        private val FACTORY_LOCK = Any()
        private val initialized = AtomicBoolean(false)
    }
}
