package de.kairos.mobile.cast

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.common.images.WebImage
import de.kairos.tv.PlaybackSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val KAIROS_CAST_SERVICE_TYPE = "_kairos-cast._tcp."

enum class CastDeviceKind {
    KAIROS_TV,
    GOOGLE_CAST
}

data class CastTargetDevice(
    val id: String,
    val name: String,
    val subtitle: String,
    val kind: CastDeviceKind,
    val host: String? = null,
    val port: Int? = null
)

data class CastMediaPayload(
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    val sources: List<PlaybackSource>,
    val activeSourceIndex: Int,
    val positionMs: Long
)

data class ActiveCastSession(
    val deviceName: String,
    val title: String,
    val subtitle: String,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

data class CastUiState(
    val devices: List<CastTargetDevice> = emptyList(),
    val isScanning: Boolean = false,
    val isConnecting: Boolean = false,
    val activeSession: ActiveCastSession? = null,
    val statusMessage: String? = null,
    val googleCastAvailable: Boolean = true
)

/**
 * Einheitlicher Cast-Manager für Kairos Mobile:
 * 1. Findet laufende **Kairos TV**-Instanzen per mDNS/NSD (`_kairos-cast._tcp.`) für direkte,
 *    verlustfreie Übergabe an den nativen TV-Player (inkl. Header & Failover-Quellen).
 * 2. Findet **Google Cast / Chromecast / Google TV**-Geräte über `MediaRouter` + `CastContext`
 *    und streamt geschützte xStream-Quellen über den integrierten `MobileCastProxyServer`
 *    (DoH + Referer/User-Agent + Range-Seeking + HLS-Rewriting).
 */
class KairosCastManager(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(CastUiState())
    val state: StateFlow<CastUiState> = _state.asStateFlow()

    private val proxyServer = MobileCastProxyServer()
    private val lanClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .build()

    private var castContext: CastContext? = null
    private var mediaRouter: MediaRouter? = null
    private val routeSelector = MediaRouteSelector.Builder()
        .addControlCategory(
            CastMediaControlIntent.categoryForCast(
                CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
            )
        )
        .build()

    private val googleRoutes = linkedMapOf<String, MediaRouter.RouteInfo>()
    private val kairosTvDevices = linkedMapOf<String, CastTargetDevice>()
    private val nsdResolveMutex = Mutex()
    private var nsdManager: NsdManager? = null
    private var nsdDiscoveryListener: NsdManager.DiscoveryListener? = null
    private var pendingPayload: CastMediaPayload? = null
    private var pollJob: Job? = null
    private var scanning = false

    private val routeCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) {
            recordRoute(route)
        }

        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
            recordRoute(route)
        }

        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) {
            googleRoutes.remove(route.id)
            publishDevices()
        }
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {
            _state.update {
                it.copy(
                    isConnecting = true,
                    statusMessage = "Verbinde mit ${session.castDevice?.friendlyName ?: "Chromecast"} …"
                )
            }
        }

        override fun onSessionStarted(session: CastSession, sessionId: String) {
            handleGoogleCastConnected(session)
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            _state.update {
                it.copy(
                    isConnecting = false,
                    statusMessage = "Google Cast Verbindung fehlgeschlagen (Code $error)."
                )
            }
        }

        override fun onSessionEnding(session: CastSession) = Unit

        override fun onSessionEnded(session: CastSession, error: Int) {
            pollJob?.cancel()
            pollJob = null
            proxyServer.stop()
            _state.update {
                it.copy(
                    isConnecting = false,
                    activeSession = null,
                    statusMessage = "Cast-Verbindung getrennt."
                )
            }
        }

        override fun onSessionResuming(session: CastSession, sessionId: String) {
            _state.update { it.copy(isConnecting = true) }
        }

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            handleGoogleCastConnected(session)
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            _state.update { it.copy(isConnecting = false, activeSession = null) }
        }

        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
    }

    init {
        mainHandler.post {
            initGoogleCast()
        }
    }

    private fun initGoogleCast() {
        runCatching {
            mediaRouter = MediaRouter.getInstance(appContext)
            CastContext.getSharedInstance(appContext, ContextCompat.getMainExecutor(appContext))
                .addOnSuccessListener { ctx ->
                    castContext = ctx
                    ctx.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
                    ctx.sessionManager.currentCastSession?.let { active ->
                        if (active.isConnected) {
                            startPollingSession(active)
                        }
                    }
                    if (scanning) {
                        attachMediaRouterCallback()
                    }
                }
                .addOnFailureListener {
                    _state.update { it.copy(googleCastAvailable = false) }
                }
        }.onFailure {
            _state.update { it.copy(googleCastAvailable = false) }
        }
    }

    fun startDiscovery() {
        mainHandler.post {
            if (scanning) return@post
            scanning = true
            _state.update { it.copy(isScanning = true, statusMessage = null) }
            attachMediaRouterCallback()
            startNsdDiscovery()
        }
    }

    fun stopDiscovery() {
        mainHandler.post {
            if (!scanning) return@post
            scanning = false
            _state.update { it.copy(isScanning = false) }
            runCatching { mediaRouter?.removeCallback(routeCallback) }
            stopNsdDiscovery()
        }
    }

    fun clearStatusMessage() {
        _state.update { it.copy(statusMessage = null) }
    }

    fun castToDevice(
        device: CastTargetDevice,
        payload: CastMediaPayload,
        onHandoffSuccess: () -> Unit = {}
    ) {
        if (payload.sources.isEmpty()) {
            _state.update { it.copy(statusMessage = "Noch keine Stream-Quelle geladen.") }
            return
        }
        when (device.kind) {
            CastDeviceKind.KAIROS_TV -> castToKairosTv(device, payload, onHandoffSuccess)
            CastDeviceKind.GOOGLE_CAST -> castToGoogleCast(device, payload, onHandoffSuccess)
        }
    }

    private fun castToKairosTv(
        device: CastTargetDevice,
        payload: CastMediaPayload,
        onHandoffSuccess: () -> Unit
    ) {
        val host = device.host ?: return
        val port = device.port ?: return
        _state.update {
            it.copy(
                isConnecting = true,
                statusMessage = "Sende Stream an ${device.name} …"
            )
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val ordered = buildList {
                        payload.sources.getOrNull(payload.activeSourceIndex)?.let(::add)
                        payload.sources.forEachIndexed { idx, src ->
                            if (idx != payload.activeSourceIndex) add(src)
                        }
                    }
                    val arr = JSONArray()
                    ordered.forEach { src ->
                        val headersObj = JSONObject()
                        src.headers.forEach { (k, v) -> headersObj.put(k, v) }
                        arr.put(
                            JSONObject().apply {
                                put("id", src.id)
                                put("label", src.label)
                                put("url", src.url)
                                put("mimeType", src.mimeType.orEmpty())
                                put("headers", headersObj)
                            }
                        )
                    }
                    val body = JSONObject().apply {
                        put("title", payload.title)
                        put("subtitle", payload.subtitle)
                        put("positionMs", payload.positionMs.coerceAtLeast(0L))
                        put("sources", arr)
                    }.toString()
                    val req = Request.Builder()
                        .url("http://$host:$port/cast/play")
                        .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                    lanClient.newCall(req).execute().use { resp -> resp.isSuccessful }
                }.getOrDefault(false)
            }
            if (result) {
                _state.update {
                    it.copy(
                        isConnecting = false,
                        statusMessage = "Wird jetzt auf ${device.name} abgespielt."
                    )
                }
                onHandoffSuccess()
            } else {
                _state.update {
                    it.copy(
                        isConnecting = false,
                        statusMessage = "${device.name} konnte nicht erreicht werden. Läuft Kairos TV im selben WLAN?"
                    )
                }
            }
        }
    }

    private fun castToGoogleCast(
        device: CastTargetDevice,
        payload: CastMediaPayload,
        onHandoffSuccess: () -> Unit
    ) {
        mainHandler.post {
            val route = googleRoutes[device.id]
            val router = mediaRouter
            if (route == null || router == null) {
                _state.update { it.copy(statusMessage = "Google Cast Gerät nicht mehr verfügbar.") }
                return@post
            }
            pendingPayload = payload
            val currentSession = castContext?.sessionManager?.currentCastSession
            if (currentSession != null && currentSession.isConnected && route.isSelected) {
                loadPendingMediaOnSession(currentSession)
                onHandoffSuccess()
            } else {
                _state.update {
                    it.copy(
                        isConnecting = true,
                        statusMessage = "Verbinde mit ${device.name} …"
                    )
                }
                router.selectRoute(route)
                onHandoffSuccess()
            }
        }
    }

    private fun handleGoogleCastConnected(session: CastSession) {
        if (pendingPayload != null) {
            loadPendingMediaOnSession(session)
        } else {
            startPollingSession(session)
        }
    }

    private fun loadPendingMediaOnSession(session: CastSession) {
        val payload = pendingPayload ?: return
        pendingPayload = null
        val source = payload.sources.getOrNull(payload.activeSourceIndex) ?: payload.sources.firstOrNull() ?: return
        val deviceName = session.castDevice?.friendlyName ?: "Chromecast"

        scope.launch {
            _state.update {
                it.copy(
                    isConnecting = true,
                    statusMessage = "Starte Stream-Relay für $deviceName …"
                )
            }
            val proxied = withContext(Dispatchers.IO) {
                proxyServer.startFor(source)
            }
            if (proxied == null) {
                _state.update {
                    it.copy(
                        isConnecting = false,
                        statusMessage = "Keine WLAN-IPv4 gefunden – Smartphone und TV müssen im selben WLAN sein."
                    )
                }
                return@launch
            }

            val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
                putString(MediaMetadata.KEY_TITLE, payload.title)
                if (payload.subtitle.isNotBlank()) {
                    putString(MediaMetadata.KEY_SUBTITLE, payload.subtitle)
                }
                payload.artworkUrl?.takeIf(String::isNotBlank)?.let { art ->
                    runCatching { addImage(WebImage(Uri.parse(art))) }
                }
            }
            val mediaInfo = MediaInfo.Builder(proxied.url)
                .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                .setContentType(proxied.contentType)
                .setMetadata(metadata)
                .build()
            val loadReq = MediaLoadRequestData.Builder()
                .setMediaInfo(mediaInfo)
                .setAutoplay(true)
                .setCurrentTime(payload.positionMs.coerceAtLeast(0L))
                .build()

            val remote = session.remoteMediaClient
            if (remote == null) {
                _state.update {
                    it.copy(
                        isConnecting = false,
                        statusMessage = "Cast-Medienclient nicht bereit."
                    )
                }
                return@launch
            }
            remote.load(loadReq)
            _state.update {
                it.copy(
                    isConnecting = false,
                    statusMessage = "Wird an $deviceName übertragen.",
                    activeSession = ActiveCastSession(
                        deviceName = deviceName,
                        title = payload.title,
                        subtitle = payload.subtitle,
                        isPlaying = true,
                        isBuffering = true,
                        positionMs = payload.positionMs
                    )
                )
            }
            startPollingSession(session)
        }
    }

    private fun startPollingSession(session: CastSession) {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive && session.isConnected) {
                val remote = session.remoteMediaClient
                val status = remote?.mediaStatus
                val info = status?.mediaInfo
                val meta = info?.metadata
                val playerState = status?.playerState ?: MediaStatus.PLAYER_STATE_UNKNOWN
                val deviceName = session.castDevice?.friendlyName ?: "Chromecast"
                _state.update { current ->
                    val prev = current.activeSession
                    current.copy(
                        isConnecting = false,
                        activeSession = ActiveCastSession(
                            deviceName = deviceName,
                            title = meta?.getString(MediaMetadata.KEY_TITLE) ?: prev?.title.orEmpty(),
                            subtitle = meta?.getString(MediaMetadata.KEY_SUBTITLE) ?: prev?.subtitle.orEmpty(),
                            isPlaying = playerState == MediaStatus.PLAYER_STATE_PLAYING,
                            isBuffering = playerState == MediaStatus.PLAYER_STATE_BUFFERING ||
                                playerState == MediaStatus.PLAYER_STATE_LOADING,
                            positionMs = remote?.approximateStreamPosition?.coerceAtLeast(0L) ?: prev?.positionMs ?: 0L,
                            durationMs = info?.streamDuration?.coerceAtLeast(0L) ?: prev?.durationMs ?: 0L
                        )
                    )
                }
                delay(1_000L)
            }
        }
    }

    fun togglePlayPauseCast() {
        mainHandler.post {
            val remote = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return@post
            if (remote.isPlaying) remote.pause() else remote.play()
        }
    }

    fun seekCastBy(deltaMs: Long) {
        mainHandler.post {
            val remote = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return@post
            val current = remote.approximateStreamPosition.coerceAtLeast(0L)
            val duration = remote.streamDuration.coerceAtLeast(0L)
            val target = (current + deltaMs).coerceAtLeast(0L).let {
                if (duration > 0L) it.coerceAtMost(duration) else it
            }
            remote.seek(MediaSeekOptions.Builder().setPosition(target).build())
        }
    }

    fun seekCastTo(positionMs: Long) {
        mainHandler.post {
            val remote = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return@post
            remote.seek(MediaSeekOptions.Builder().setPosition(positionMs.coerceAtLeast(0L)).build())
        }
    }

    fun disconnectCast() {
        mainHandler.post {
            pollJob?.cancel()
            pollJob = null
            proxyServer.stop()
            runCatching { castContext?.sessionManager?.endCurrentSession(true) }
            _state.update {
                it.copy(
                    isConnecting = false,
                    activeSession = null,
                    statusMessage = "Cast beendet."
                )
            }
        }
    }

    fun release() {
        stopDiscovery()
        mainHandler.post {
            pollJob?.cancel()
            runCatching {
                castContext?.sessionManager?.removeSessionManagerListener(sessionListener, CastSession::class.java)
            }
            proxyServer.stop()
            scope.cancel()
        }
    }

    private fun attachMediaRouterCallback() {
        val router = mediaRouter ?: return
        runCatching {
            router.removeCallback(routeCallback)
            router.addCallback(
                routeSelector,
                routeCallback,
                MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN
            )
            router.routes.forEach(::recordRoute)
        }
    }

    private fun recordRoute(route: MediaRouter.RouteInfo) {
        if (route.isDefaultOrBluetooth || !route.matchesSelector(routeSelector)) return
        googleRoutes[route.id] = route
        publishDevices()
    }

    private fun startNsdDiscovery() {
        stopNsdDiscovery()
        val mgr = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsdManager = mgr
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.contains("_kairos-cast")) return
                scope.launch(Dispatchers.IO) {
                    nsdResolveMutex.withLock {
                        resolveNsdService(mgr, service)
                    }
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                mainHandler.post {
                    kairosTvDevices.remove("ktv:${service.serviceName}")
                    publishDevices()
                }
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        nsdDiscoveryListener = listener
        runCatching {
            mgr.discoverServices(KAIROS_CAST_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolveNsdService(mgr: NsdManager, service: NsdServiceInfo) {
        val done = kotlinx.coroutines.CompletableDeferred<Unit>()
        runCatching {
            mgr.resolveService(
                service,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        done.complete(Unit)
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        val ip = serviceInfo.host?.hostAddress
                        val port = serviceInfo.port
                        if (!ip.isNullOrBlank() && port > 0) {
                            val id = "ktv:${serviceInfo.serviceName}"
                            val dev = CastTargetDevice(
                                id = id,
                                name = serviceInfo.serviceName,
                                subtitle = "Kairos TV Direkt-Übergabe · $ip",
                                kind = CastDeviceKind.KAIROS_TV,
                                host = ip,
                                port = port
                            )
                            mainHandler.post {
                                kairosTvDevices[id] = dev
                                publishDevices()
                            }
                        }
                        done.complete(Unit)
                    }
                }
            )
        }.onFailure {
            done.complete(Unit)
        }
        runCatching { kotlinx.coroutines.withTimeout(3_000L) { done.await() } }
    }

    private fun stopNsdDiscovery() {
        val mgr = nsdManager
        val listener = nsdDiscoveryListener
        nsdDiscoveryListener = null
        if (mgr != null && listener != null) {
            runCatching { mgr.stopServiceDiscovery(listener) }
        }
    }

    private fun publishDevices() {
        val tvList = kairosTvDevices.values.sortedBy { it.name.lowercase() }
        val castList = googleRoutes.values.map { route ->
            CastTargetDevice(
                id = route.id,
                name = route.name.orEmpty().ifBlank { "Google Cast" },
                subtitle = route.description?.takeIf(String::isNotBlank) ?: "Google Cast / Chromecast",
                kind = CastDeviceKind.GOOGLE_CAST
            )
        }.sortedBy { it.name.lowercase() }
        _state.update { it.copy(devices = tvList + castList) }
    }
}
