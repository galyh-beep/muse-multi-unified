package com.museai.container

/**
 * Keputusan izin mikrofon WebView (v2.5.0) — murni, tanpa Android.
 *
 * Tombol mic chat muse.ai meminta RESOURCE_AUDIO_CAPTURE lewat
 * onPermissionRequest. Hanya origin muse.ai yang boleh; kamera dan
 * resource lain tidak pernah digrant. Bila izin runtime Android
 * RECORD_AUDIO belum diberikan, keputusan = minta izin runtime dulu
 * (grant hanya sesudah user menyetujui, deny jujur bila ditolak).
 */
object MicPermissionLogic {

    // Nilai PermissionRequest.RESOURCE_* (string stabil WebKit).
    const val RESOURCE_AUDIO_CAPTURE = "android.webkit.resource.AUDIO_CAPTURE"
    const val RESOURCE_VIDEO_CAPTURE = "android.webkit.resource.VIDEO_CAPTURE"
    const val RESOURCE_PROTECTED_MEDIA_ID =
        "android.webkit.resource.PROTECTED_MEDIA_ID"

    enum class Decision { GRANT, REQUEST_RUNTIME, DENY }

    fun isMuseOrigin(host: String?): Boolean {
        val h = host?.trim()?.lowercase().orEmpty()
        return h == "muse.ai" || h.endsWith(".muse.ai")
    }

    /**
     * Resource yang boleh digrant untuk origin ini: audio capture
     * (hanya bila izin runtime sudah ada) + protected media.
     * Kamera tidak pernah termasuk.
     */
    fun grantableResources(
        host: String?,
        requested: List<String>,
        runtimeAudioGranted: Boolean
    ): List<String> {
        if (!isMuseOrigin(host)) return emptyList()
        return requested.filter { resource ->
            resource == RESOURCE_PROTECTED_MEDIA_ID ||
                (resource == RESOURCE_AUDIO_CAPTURE && runtimeAudioGranted)
        }.distinct()
    }

    fun decide(
        host: String?,
        requested: List<String>,
        runtimeAudioGranted: Boolean
    ): Decision {
        if (!isMuseOrigin(host)) return Decision.DENY
        val wantsAudio = RESOURCE_AUDIO_CAPTURE in requested
        if (wantsAudio && !runtimeAudioGranted) {
            return Decision.REQUEST_RUNTIME
        }
        return if (
            grantableResources(host, requested, runtimeAudioGranted)
                .isNotEmpty()
        ) {
            Decision.GRANT
        } else {
            Decision.DENY
        }
    }
}
