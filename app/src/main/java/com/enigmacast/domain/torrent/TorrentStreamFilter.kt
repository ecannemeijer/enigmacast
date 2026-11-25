package com.enigmacast.domain.torrent

import java.util.Locale

/**
 * Filters the playable-stream list by title, quality and size text.
 * A blank query leaves the list unchanged; several words must all match.
 */
object TorrentStreamFilter {
    fun sizeLabel(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "%.1f GB".format(Locale.ROOT, bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> "%.0f MB".format(Locale.ROOT, bytes / (1L shl 20).toDouble())
        else -> "${bytes / 1024} KB"
    }

    fun qualityLabel(resolution: Int): String = when {
        resolution >= 2160 -> "4K 2160p UHD"
        resolution > 0 -> "${resolution}p"
        else -> ""
    }

    fun haystack(stream: TorrentStream): String = buildString {
        append(StremioStreams.release(stream))
        append(' ').append(stream.name)
        append(' ').append(stream.title)
        stream.filename?.let { append(' ').append(it) }
        val quality = qualityLabel(stream.resolution)
        if (quality.isNotEmpty()) append(' ').append(quality)
        stream.sizeBytes?.let { append(' ').append(sizeLabel(it)) }
    }

    fun filter(streams: List<TorrentStream>, query: String): List<TorrentStream> {
        val tokens = tokens(query) ?: return streams
        return streams.filter { stream ->
            val hay = haystack(stream).lowercase(Locale.ROOT)
            tokens.all { it in hay }
        }
    }

    internal fun tokens(query: String): List<String>? {
        val parts = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
        return parts.takeIf { it.isNotEmpty() }
    }
}