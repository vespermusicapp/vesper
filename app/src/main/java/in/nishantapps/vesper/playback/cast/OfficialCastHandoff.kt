package `in`.nishantapps.vesper.playback.cast

/** Only use the catalog's validated YouTube identifier, never a resolved stream or token. */
internal fun youtubeVideoIdForCast(mediaId: String?): String? =
    mediaId?.takeIf { it.startsWith("yt-track-") }
        ?.removePrefix("yt-track-")
        ?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
