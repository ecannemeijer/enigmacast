package com.enigmacast.domain.torrent

/**
 * Which addon manifest Settings › Torrent is using.
 * [TORRENTIO] and [LITE] are public addresses that load without typing.
 * [CUSTOM] is an address the user entered and then chose as the source.
 */
enum class TorrentAddon {
    NONE,
    TORRENTIO,
    LITE,
    CUSTOM;

    companion object {
        const val TORRENTIO_MANIFEST = "https://torrentio.strem.fun/manifest.json"
        const val LITE_MANIFEST = "https://torrentio.strem.fun/lite/manifest.json"

        /** The public address for a built-in choice, or null for [NONE] and [CUSTOM]. */
        fun manifest(addon: TorrentAddon): String? = when (addon) {
            TORRENTIO -> TORRENTIO_MANIFEST
            LITE -> LITE_MANIFEST
            NONE, CUSTOM -> null
        }

        /** Which choice a saved manifest URL is. Blank is [NONE]; anything else unknown is [CUSTOM]. */
        fun of(manifest: String?): TorrentAddon {
            val url = manifest?.let(StremioManifest::normalize)?.manifest ?: return NONE
            return when (url) {
                TORRENTIO_MANIFEST -> TORRENTIO
                LITE_MANIFEST -> LITE
                else -> CUSTOM
            }
        }
    }
}
