package io.github.joshi903.subdroid

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingSeekMap
import androidx.media3.extractor.SeekMap

/**
 * A song the server is still transcoding has no known size, so ExoPlayer would treat it as a live
 * stream: no position on the lock screen. The song's metadata does have its length, so use that.
 */
class SongSourceFactory(private val data: DataSource.Factory) : MediaSource.Factory by ProgressiveMediaSource.Factory(data) {
    // Such streams have no seek table either, so seek by constant bitrate.
    private val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingAlwaysEnabled(true)

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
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
