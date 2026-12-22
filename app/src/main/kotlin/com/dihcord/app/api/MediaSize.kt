package com.dihcord.app.api

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Small copies of pictures and stills of videos, which Discord's media proxy makes on request. Pictures are loaded as
 * their originals, except in lite mode ([fit]): a watch shows a photo about 250 pixels wide, and the original is often
 * several megabytes from a phone camera.
 */
object MediaSize {
    /** Long side, in pixels, of the copy lite mode loads when a picture is opened full screen: some room to zoom in. */
    const val VIEWER_PX = 960

    /** Only these hosts make copies; anywhere else the extra query would be ignored or break a signed link. */
    private fun resizes(url: String): Boolean {
        val host = url.substringAfter("://", "").substringBefore('/').lowercase()
        return host == "media.discordapp.net" || (host.startsWith("images-ext-") && host.endsWith(".discordapp.net"))
    }

    private fun with(url: String, query: String) = url + (if ('?' in url) "&" else "?") + query

    /**
     * [proxyUrl] asking for a still copy at most [maxPx] on its longer side (lite mode doesn't play GIFs anyway).
     * Unchanged when the picture is already that small, its size isn't known, or the host doesn't make copies.
     */
    fun fit(proxyUrl: String, width: Int?, height: Int?, maxPx: Int): String {
        if (width == null || height == null || width <= 0 || height <= 0 || max(width, height) <= maxPx) return proxyUrl
        return poster(proxyUrl, width, height, maxPx) ?: proxyUrl
    }

    /**
     * A still picture of a video attachment, at most [maxPx] on its longer side; null when the host can't make one.
     * Without it, drawing a video's thumbnail means downloading the video.
     */
    fun poster(proxyUrl: String, width: Int?, height: Int?, maxPx: Int): String? {
        if (!resizes(proxyUrl)) return null
        if (width == null || height == null || width <= 0 || height <= 0 || maxPx <= 0) return with(proxyUrl, "format=webp")
        val scale = minOf(1f, maxPx.toFloat() / max(width, height))
        return with(proxyUrl, "format=webp&width=${max(1, (width * scale).roundToInt())}&height=${max(1, (height * scale).roundToInt())}")
    }
}
