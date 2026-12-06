package com.enigmacast.ui.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.Color
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.enigmacast.data.tmdb.TmdbJson
import com.enigmacast.domain.films.PosterAccent

object PosterAccentLoader {
    suspend fun edgeColor(context: Context, backdropPath: String?): Color? {
        if (backdropPath.isNullOrBlank()) return null
        val request = ImageRequest.Builder(context)
            .data(TmdbJson.image(backdropPath, "w342"))
            .build()
        val result = SingletonImageLoader.get(context).execute(request)
        val source = when (val image = result.image) {
            is BitmapDrawable -> image.bitmap
            else -> return null
        } ?: return null
        val small = Bitmap.createScaledBitmap(source, 12, 12, true)
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        val rgb = PosterAccent.averageRgb(pixels)
        return Color(PosterAccent.softened(rgb))
    }
}