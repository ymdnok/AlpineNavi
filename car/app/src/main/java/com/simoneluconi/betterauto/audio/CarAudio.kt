    /**
     * Shizuku stopped working: retry briefly, then leave playback on the phone.
     * There is deliberately no MediaProjection or screen-sharing fallback.
     */
    @Synchronized
    private fun onShizukuFailed(failed: ShizukuCapture) {
        if (shizuku !== failed) return
        val currentSink = sink
        if (shizukuRetries < SHIZUKU_RETRIES) {
            shizukuRetries++
            EventLog.log("Car audio: Shizuku route failed, retrying ($shizukuRetries of $SHIZUKU_RETRIES)")
            failed.stop()
            shizuku = null
            scope.launch {
                delay(SHIZUKU_RETRY_MS)
                synchronized(this@CarAudio) {
                    if (sink === currentSink && currentSink != null && shizuku == null && !shizukuFailed) restart()
                }
            }
            return
        }
        shizukuFailed = true
        failed.stop()
        shizuku = null
        PhoneSpeakerMute.release(appContext)
        EventLog.log("Car audio: optional router unavailable; music stays on the phone")
        onAudioOnPhone?.invoke(true)
    }

    /** Like Android Auto: start the music once per connection, only when it really goes to the car. */
    @Synchronized
    private fun autoPlayOnce() {
        if (autoPlayed) return
        autoPlayed = true
        if (shouldAutoPlay()) {
            EventLog.log("Car audio: auto-play on connect")
            main.post { NowPlaying.resume() }
        }
    }
}
