package com.metrolist.android.playback

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.shared.settings.Settings

internal fun playbackAudioQuality(): AudioQuality = Settings.shared.effectiveAudioQuality()
