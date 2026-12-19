package org.imdtv.iptvtv.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.extractor.ts.TsPayloadReader

/**
 * Some channels send video packets with no timestamp. Media3 before 1.9 throws IllegalArgumentException on them, so the channel
 * never played though VLC plays it (email 17 Dec; androidx/media #2764). shortcut: delete this file once Media3 is 1.9 or newer.
 */
@OptIn(UnstableApi::class)
internal class GuardedExtractors(private val captions: List<androidx.media3.common.Format>) : ExtractorsFactory {
    private val real = DefaultExtractorsFactory().setTsSubtitleFormats(captions)
    private var subtitles: SubtitleParser.Factory = DefaultSubtitleParserFactory()
    private var transcode = true

    override fun setSubtitleParserFactory(f: SubtitleParser.Factory): ExtractorsFactory { subtitles = f; real.setSubtitleParserFactory(f); return this }
    @Deprecated("Media3's own") @Suppress("DEPRECATION")
    override fun experimentalSetTextTrackTranscodingEnabled(on: Boolean): ExtractorsFactory { transcode = on; real.experimentalSetTextTrackTranscodingEnabled(on); return this }
    override fun createExtractors(): Array<Extractor> = guard(real.createExtractors())
    override fun createExtractors(uri: Uri, headers: Map<String, List<String>>): Array<Extractor> = guard(real.createExtractors(uri, headers))

    private fun guard(all: Array<Extractor>) = Array(all.size) { i -> all[i].let { if (it is TsExtractor) ts() else it } }

    private fun ts(): Extractor {
        val readers = DefaultTsPayloadReaderFactory(0, captions)
        return TsExtractor(TsExtractor.MODE_SINGLE_PMT, if (transcode) 0 else TsExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA, subtitles, TimestampAdjuster(0), object : TsPayloadReader.Factory by readers {
            override fun createPayloadReader(streamType: Int, esInfo: TsPayloadReader.EsInfo) = readers.createPayloadReader(streamType, esInfo)
                ?.let { if (streamType == TsExtractor.TS_STREAM_TYPE_H264 || streamType == TsExtractor.TS_STREAM_TYPE_H265) TimestampGuard(it) else it }
        }, TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES)
    }
}

/** A PES packet with no timestamp goes on from the one before it (its header dropped); before the first timestamp nothing can be shown, so it's left out. */
@OptIn(UnstableApi::class)
internal class TimestampGuard(private val real: TsPayloadReader) : TsPayloadReader {
    private var timed = false

    override fun init(adjuster: TimestampAdjuster, output: ExtractorOutput, ids: TsPayloadReader.TrackIdGenerator) = real.init(adjuster, output, ids)
    override fun seek() { timed = false; real.seek() }
    override fun consume(data: ParsableByteArray, flags: Int) {
        val p = data.position; val b = data.data
        val start = flags and TsPayloadReader.FLAG_PAYLOAD_UNIT_START_INDICATOR != 0
        val untimed = start && data.bytesLeft() >= PES_HEADER && b[p].toInt() == 0 && b[p + 1].toInt() == 0 && b[p + 2].toInt() == 1 && b[p + 7].toInt() and 0x80 == 0
        if (start && !untimed) timed = true
        if (!timed) return
        if (untimed) data.position = minOf(data.limit(), p + PES_HEADER + (b[p + 8].toInt() and 0xFF))
        real.consume(data, if (untimed) flags and TsPayloadReader.FLAG_PAYLOAD_UNIT_START_INDICATOR.inv() else flags)
    }

    private companion object { const val PES_HEADER = 9 }
}
