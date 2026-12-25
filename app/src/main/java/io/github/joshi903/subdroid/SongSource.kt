package io.github.joshi903.subdroid

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingSeekMap
import androidx.media3.extractor.SeekMap
import java.io.IOException

/** Internal addresses, so login tokens never end up in media metadata that other apps can read. */
fun internalUri(kind: String, id: String, quality: Quality? = null): Uri =
    Uri.Builder().scheme("subdroid").authority(kind).appendPath(id)
        .apply { if (quality != null) appendQueryParameter("quality", quality.name) }.build()

/** Loads internal addresses. Downloads bring their own quality, everything else gets [quality]. */
fun serverSource(context: Context, quality: Quality): DataSource.Factory {
    val http = OkHttpDataSource.Factory(app.http)
        // Errors come back as HTTP 200 with JSON. Refuse them, or they'd be cached as audio.
        .setContentTypePredicate { it == null || "json" !in it }
    return ResolvingDataSource.Factory(DefaultDataSource.Factory(context, http)) { spec ->
        val id = spec.uri.lastPathSegment!!
        val cover = if (spec.uri.host == "cover") app.downloads.cover(id) else null
        if (cover != null) return@Factory spec.withUri(cover.toUri())
        val session = app.api?.session ?: throw IOException("Signed out")
        val wanted = spec.uri.getQueryParameter("quality")?.let(Quality::valueOf) ?: quality
        spec.withUri((if (spec.uri.host == "cover") session.cover(id, 600) else session.stream(id, wanted)).toUri())
    }
}

/**
 * Plays downloaded songs from the phone and everything else from [streaming].
 *
 * A song the server is still transcoding has no known size, so ExoPlayer would treat it as a live
 * stream: no position on the lock screen. The song's metadata does have its length, so use that.
 */
class SongSourceFactory(private val streaming: DataSource.Factory) : MediaSource.Factory by ProgressiveMediaSource.Factory(streaming) {
    // Such streams have no seek table either, so seek by constant bitrate.
    private val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingAlwaysEnabled(true)

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        // Asked again each time the song starts, because it may be downloaded or removed while it's in the queue.
        val data = DataSource.Factory {
            (if (app.downloads.has(mediaItem.mediaId)) app.downloads.source else streaming).createDataSource()
        }
        val durationUs = (mediaItem.mediaMetadata.durationMs ?: 0) * 1000
        val factory = if (durationUs <= 0) extractors else object : ExtractorsFactory {
            override fun createExtractors() = extractors.createExtractors().withDuration(durationUs)
            override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>) =
                extractors.createExtractors(uri, responseHeaders).withDuration(durationUs)
        }
        return ProgressiveMediaSource.Factory(data, factory).createMediaSource(mediaItem)
    }
}

private fun Array<Extractor>.withDuration(durationUs: Long): Array<Extractor> =
    Array(size) { WithDuration(this[it], durationUs) }

private class WithDuration(private val extractor: Extractor, private val durationUs: Long) : Extractor by extractor {
    override fun getUnderlyingImplementation(): Extractor = extractor.underlyingImplementation

    override fun init(output: ExtractorOutput) = extractor.init(
        object : ExtractorOutput by output {
            override fun seekMap(seekMap: SeekMap) = output.seekMap(
                if (seekMap.durationUs != C.TIME_UNSET) seekMap else object : ForwardingSeekMap(seekMap) {
                    override fun getDurationUs() = this@WithDuration.durationUs
                },
            )
        },
    )
}
