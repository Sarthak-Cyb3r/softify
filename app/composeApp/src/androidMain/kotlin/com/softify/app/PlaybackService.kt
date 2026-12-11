package com.softify.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Binder
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import uniffi.softify_core.CoreConfig
import uniffi.softify_core.CoreEventListener
import uniffi.softify_core.FfiStateSnapshot
import uniffi.softify_core.FfiTrack
import uniffi.softify_core.SoftifyCore

class AndroidCoreBridge(context: Context) : CoreBridge {
    private val core = SoftifyCore(
        CoreConfig(
            dataDir = context.filesDir.absolutePath,
            cacheDir = context.cacheDir.absolutePath,
            ytmCookie = null,
            pipedInstances = emptyList()
        )
    )

    override fun subscribe(onState: (UiState) -> Unit, onError: (String) -> Unit) {
        core.setListener(object : CoreEventListener {
            override fun onStateChanged(snapshot: FfiStateSnapshot) {
                onState(snapshot.toUiState())
            }
            override fun onError(message: String) = onError(message)
        })
    }

    override fun search(query: String, limit: Int): List<UiTrack> =
        core.search(query, limit.toUInt()).map { it.toUiTrack() }

    override fun playTrack(track: UiTrack) = core.playTrack(track.toFfiTrack())
    override fun enqueue(track: UiTrack) = core.enqueue(track.toFfiTrack())
    override fun playNext(track: UiTrack) = core.playNext(track.toFfiTrack())
    override fun clearQueue() = core.clearQueue()
    override fun pause() = core.pause()
    override fun resume() = core.resume()
    override fun seek(positionMs: Long) = core.seek(positionMs.toULong())
    override fun next() = core.next()
    override fun prev() = core.prev()
    override fun setQualityMode(mode: String) = core.setQualityMode(mode)
    override fun toggleFavorite(track: UiTrack): Boolean = core.toggleFavorite(track.toFfiTrack())
    override fun createPlaylist(name: String): String = core.createPlaylist(name)
    override fun addToPlaylist(playlistId: String, track: UiTrack) = core.addToPlaylist(playlistId, track.toFfiTrack())
    override fun playlistTracks(playlistId: String): List<UiTrack> = core.playlistTracks(playlistId).map { it.toUiTrack() }
    override fun toggleShuffle() = core.toggleShuffle()
    override fun cycleRepeat() = core.cycleRepeat()
    override fun setReduceEffects(enabled: Boolean) = core.setReduceEffects(enabled)
    override fun adjustLyricsOffset(deltaMs: Long) = core.adjustLyricsOffset(deltaMs)
    override fun saveUserLyrics(syncedLrc: String?, plainText: String?) = core.saveUserLyrics(syncedLrc, plainText)
}

private fun FfiTrack.toUiTrack() = UiTrack(provider, id, title, artist, album, durationMs?.toLong(), artworkUrl)
private fun UiTrack.toFfiTrack() = FfiTrack(provider, id, title, artist, album, durationMs?.toULong(), artworkUrl)
private fun FfiStateSnapshot.toUiState() = UiState(
    status = status,
    positionMs = positionMs.toLong(),
    durationMs = durationMs?.toLong(),
    currentTrack = currentTrack?.toUiTrack(),
    activeProvider = activeProvider,
    format = format?.let {
        UiFormatInfo(it.codec, it.bitrateKbps?.toInt(), it.bitrateSource, it.sourceSampleRateHz.toInt(), it.outputSampleRateHz.toInt(), it.outputDevice, it.resampled)
    },
    lastError = lastError,
    providerDiagnostics = providerDiagnostics.map { UiProviderDiag(it.providerId, it.status, it.resultCount.toInt(), it.error) },
    logs = logs,
    restoredFromBackup = restoredFromBackup,
    repeatMode = repeatMode,
    shuffle = shuffle,
    reduceEffects = reduceEffects,
    queue = queue.map { it.toUiTrack() },
    queueIndex = queueIndex?.toInt(),
    favorites = favorites.map { it.toUiTrack() },
    history = history.map { it.toUiTrack() },
    playlists = playlists.map { UiPlaylistSummary(it.id, it.name, it.trackCount.toInt()) },
    lyrics = lyrics?.let { l ->
        UiLyrics(
            source = l.source,
            isSynced = l.isSynced,
            offsetMs = l.offsetMs,
            userCorrected = l.userCorrected,
            lines = l.lines.map { UiLyricsLine(it.startMs.toLong(), it.endMs?.toLong(), it.text) },
            plainText = l.plainText,
        )
    },
)

class PlaybackService : Service() {
    companion object {
        private const val CHANNEL_ID = "softify_playback"
        private const val NOTIF_ID = 1001
        private const val ACTION_PLAY_PAUSE = "com.softify.app.PLAY_PAUSE"
        private const val ACTION_NEXT = "com.softify.app.NEXT"
        private const val ACTION_PREV = "com.softify.app.PREV"
    }

    inner class LocalBinder : Binder() {
        fun client(): CoreClient = coreClient
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    lateinit var coreClient: CoreClient
        private set
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var audioManager: AudioManager
    private lateinit var focusRequest: AudioFocusRequest

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                serviceScope.launch(Dispatchers.IO) { coreClient.pause() }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        coreClient = CoreClient(AndroidCoreBridge(applicationContext))
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    serviceScope.launch(Dispatchers.IO) { coreClient.pause() }
                }
            }
            .build()

        mediaSession = MediaSessionCompat(this, "SoftifySession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { requestFocusAndResume() }
                override fun onPause() { serviceScope.launch(Dispatchers.IO) { coreClient.pause() } }
                override fun onSkipToNext() { serviceScope.launch(Dispatchers.IO) { coreClient.next() } }
                override fun onSkipToPrevious() { serviceScope.launch(Dispatchers.IO) { coreClient.prev() } }
                override fun onSeekTo(pos: Long) { serviceScope.launch(Dispatchers.IO) { coreClient.seek(pos) } }
            })
            isActive = true
        }
        registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED)
        startForeground(NOTIF_ID, buildNotification(UiState()))

        serviceScope.launch {
            coreClient.state.collect { st ->
                if (st.status == "Playing") {
                    audioManager.requestAudioFocus(focusRequest)
                }
                updateMediaSession(st)
                val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIF_ID, buildNotification(st))
            }
        }
    }

    private fun requestFocusAndResume() {
        if (audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            serviceScope.launch(Dispatchers.IO) { coreClient.resume() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> serviceScope.launch(Dispatchers.IO) {
                if (coreClient.state.value.status == "Playing") coreClient.pause() else coreClient.resume()
            }
            ACTION_NEXT -> serviceScope.launch(Dispatchers.IO) { coreClient.next() }
            ACTION_PREV -> serviceScope.launch(Dispatchers.IO) { coreClient.prev() }
        }
        return START_STICKY
    }

    private fun updateMediaSession(st: UiState) {
        val pbState = when (st.status) {
            "Playing" -> PlaybackStateCompat.STATE_PLAYING
            "Paused" -> PlaybackStateCompat.STATE_PAUSED
            "Buffering" -> PlaybackStateCompat.STATE_BUFFERING
            else -> PlaybackStateCompat.STATE_STOPPED
        }
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SEEK_TO
                )
                .setState(pbState, st.positionMs, 1f)
                .build()
        )
        st.currentTrack?.let { t ->
            mediaSession.setMetadata(
                MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, t.title)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, t.artist)
                    .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, st.durationMs ?: t.durationMs ?: 0L)
                    .build()
            )
        }
    }

    private fun buildNotification(st: UiState): Notification {
        val prevPi = PendingIntent.getService(this, 1, Intent(this, PlaybackService::class.java).setAction(ACTION_PREV), PendingIntent.FLAG_IMMUTABLE)
        val ppPi = PendingIntent.getService(this, 2, Intent(this, PlaybackService::class.java).setAction(ACTION_PLAY_PAUSE), PendingIntent.FLAG_IMMUTABLE)
        val nextPi = PendingIntent.getService(this, 3, Intent(this, PlaybackService::class.java).setAction(ACTION_NEXT), PendingIntent.FLAG_IMMUTABLE)
        val openPi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(st.currentTrack?.title ?: "Softify")
            .setContentText(st.currentTrack?.artist ?: st.status)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_media_previous, "Previous", prevPi)
            .addAction(
                if (st.status == "Playing") android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (st.status == "Playing") "Pause" else "Play",
                ppPi
            )
            .addAction(android.R.drawable.ic_media_next, "Next", nextPi)
            .setStyle(MediaStyle().setMediaSession(mediaSession.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .setOngoing(st.status == "Playing")
            .build()
    }

    private fun createChannel() {
        val mgr = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Playback", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        unregisterReceiver(noisyReceiver)
        audioManager.abandonAudioFocusRequest(focusRequest)
        mediaSession.release()
        serviceScope.cancel()
        super.onDestroy()
    }
}
