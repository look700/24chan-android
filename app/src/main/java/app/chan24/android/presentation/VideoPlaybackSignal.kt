package app.chan24.android.presentation

/** Set by the full-screen video page while a video is actually playing; MainActivity uses it to enter Picture-in-Picture. */
object VideoPlaybackSignal {
    @Volatile var fullScreenPlaying: Boolean = false
}
