package com.kushalarvindo.dinoscreener

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.CopyOnWriteArrayList

/** Receives system notification-listener binding so MediaSessionManager can read active media. */
class MediaListener : NotificationListenerService() {
    override fun onListenerConnected() {
        NowPlaying.invalidate(applicationContext, resetListener = true)
    }

    override fun onListenerDisconnected() {
        NowPlaying.invalidate(applicationContext, resetListener = true)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = Unit
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit
}

/** Lightweight, allocation-safe reader for currently playing media (Pixel Now Playing style). */
object NowPlaying {
    data class Track(
        val title: String,
        val artist: String,
        val isPlaying: Boolean
    ) {
        val displayLine: String =
            if (artist.isNotBlank() && !title.equals(artist, ignoreCase = true)) {
                "$title  •  $artist"
            } else {
                title
            }
    }

    @Volatile
    private var cachedTrack: Track? = null

    @Volatile
    private var lastPollMs = 0L

    @Volatile
    private var listenerAttached = false

    private var observedControllers: List<MediaController> = emptyList()
    private var observedManager: MediaSessionManager? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val uiListeners = CopyOnWriteArrayList<Runnable>()

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refreshFromCallbacks()
        override fun onMetadataChanged(metadata: MediaMetadata?) = refreshFromCallbacks()
        override fun onSessionDestroyed() = refreshFromCallbacks()
    }

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            updateControllers(controllers)
            lastPollMs = SystemClock.uptimeMillis()
            notifyListeners()
        }

    fun addListener(listener: Runnable) {
        if (!uiListeners.contains(listener)) uiListeners.add(listener)
    }

    fun removeListener(listener: Runnable) {
        uiListeners.remove(listener)
        if (uiListeners.isEmpty()) {
            detachSessionCallbacks()
        }
    }

    private fun detachSessionCallbacks() {
        if (listenerAttached) {
            runCatching { observedManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener) }
            listenerAttached = false
        }
        observedManager = null
        updateControllers(emptyList())
        cachedTrack = null
        lastPollMs = 0L
    }

    private fun notifyListeners() {
        for (listener in uiListeners) {
            mainHandler.post(listener)
        }
    }

    private fun refreshFromCallbacks() {
        lastPollMs = 0L
        cachedTrack = extractActiveTrack(observedControllers)
        notifyListeners()
    }

    private fun updateControllers(controllers: List<MediaController>?) {
        val next = controllers.orEmpty()
        val nextTokens = next.map { it.sessionToken }
        val prevTokens = observedControllers.map { it.sessionToken }
        if (nextTokens != prevTokens) {
            for (old in observedControllers) {
                runCatching { old.unregisterCallback(controllerCallback) }
            }
            observedControllers = next
            for (ctrl in next) {
                runCatching { ctrl.registerCallback(controllerCallback, mainHandler) }
            }
        }
        cachedTrack = extractActiveTrack(next)
    }

    fun hasAccess(context: Context): Boolean {
        val component = ComponentName(context, MediaListener::class.java)
        if (Build.VERSION.SDK_INT >= 27) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (nm != null) {
                return runCatching { nm.isNotificationListenerAccessGranted(component) }
                    .getOrDefault(false)
            }
        }
        val flat = component.flattenToString()
        val shortFlat = component.flattenToShortString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return enabled.split(':').any {
            it.equals(flat, ignoreCase = true) || it.equals(shortFlat, ignoreCase = true)
        }
    }

    fun openAccessSettings(context: Context) {
        val component = ComponentName(context, MediaListener::class.java)
        if (Build.VERSION.SDK_INT >= 30) {
            val detailIntent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    component.flattenToString()
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(detailIntent) }.isSuccess) return
        }
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun invalidate(context: Context? = null, resetListener: Boolean = false) {
        lastPollMs = 0L
        if (resetListener) {
            detachSessionCallbacks()
        }
        if (context != null) {
            query(context, force = true)
        } else {
            cachedTrack = null
        }
        notifyListeners()
    }

    fun query(context: Context, force: Boolean = false): Track? {
        val now = SystemClock.uptimeMillis()
        if (!force && lastPollMs != 0L && now - lastPollMs < 1000L) {
            return cachedTrack
        }
        if (!hasAccess(context)) {
            if (cachedTrack != null || listenerAttached || observedControllers.isNotEmpty()) {
                detachSessionCallbacks()
            }
            cachedTrack = null
            lastPollMs = now
            return null
        }
        lastPollMs = now
        val appContext = context.applicationContext
        val msm = appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return null
        val component = ComponentName(appContext, MediaListener::class.java)
        val hasUiObservers = uiListeners.isNotEmpty()
        if (!listenerAttached && hasUiObservers) {
            observedManager = msm
            runCatching {
                msm.addOnActiveSessionsChangedListener(
                    sessionsChangedListener,
                    component,
                    mainHandler
                )
                listenerAttached = true
            }
        }
        val controllers = runCatching { msm.getActiveSessions(component) }.getOrNull()
        if (hasUiObservers) {
            updateControllers(controllers)
        } else {
            updateControllers(emptyList())
            cachedTrack = extractActiveTrack(controllers)
        }
        return cachedTrack
    }

    private fun extractActiveTrack(controllers: List<MediaController>?): Track? {
        if (controllers.isNullOrEmpty()) return null
        var bufferingCandidate: Track? = null
        for (controller in controllers) {
            val state = controller.playbackState?.state ?: continue
            if (state != PlaybackState.STATE_PLAYING && state != PlaybackState.STATE_BUFFERING) {
                continue
            }
            val meta = controller.metadata ?: continue
            val rawTitle = meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                ?: meta.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: continue
            val title = rawTitle.trim()
            if (title.isEmpty()) continue
            val artist = (
                meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
                    ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                    ?: ""
                ).trim()
            val track = Track(title = title, artist = artist, isPlaying = state == PlaybackState.STATE_PLAYING)
            if (state == PlaybackState.STATE_PLAYING) return track
            if (bufferingCandidate == null) bufferingCandidate = track
        }
        return bufferingCandidate
    }
}
