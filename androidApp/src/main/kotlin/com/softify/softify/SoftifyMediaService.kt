package com.softify.softify

import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.softify.shared.audio.AndroidSharedPlayerHolder
import com.softify.shared.db.AndroidDatabaseContext

class SoftifyMediaService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        AndroidDatabaseContext.appContext = applicationContext
        val player = AndroidSharedPlayerHolder.getOrCreate(this)
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            release()
            mediaSession = null
        }
        AndroidSharedPlayerHolder.releaseShared()
        super.onDestroy()
    }
}
