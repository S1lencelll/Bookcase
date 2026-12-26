package com.starreader.app.data.starbeat

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.io.File
import java.nio.ByteOrder

internal fun analyzeAudio(id: String, file: File, fallback: String): Song {
    val analyzer = AutoChartGenerator()
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.absolutePath)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: error("未找到音轨")
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try {
            decoder.configure(format, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var floating = false
            var phase = 0
            var idle = 0
            while (true) {
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(1000)
                    if (index >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                        inputDone = size < 0
                        if (inputDone) decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val index = decoder.dequeueOutputBuffer(info, if (inputDone) 10000 else 1000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val output = decoder.outputFormat
                    channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    floating = output.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        output.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                if (index < 0) {
                    check(++idle < 1000) { "解码超时" }
                    continue
                }
                idle = 0
                require(rate > 0 && channels in 1..32)
                val bytes = decoder.getOutputBuffer(index)?.order(ByteOrder.nativeOrder())
                if (bytes != null && info.size > 0) {
                    bytes.position(info.offset)
                    bytes.limit(info.offset + info.size)
                    val stride = channels * (if (floating) 4 else 2)
                    while (bytes.remaining() >= stride) {
                        var mono = 0f
                        repeat(channels) { mono += if (floating) bytes.float else bytes.short / 32768f }
                        phase += AutoChartGenerator.RATE
                        while (phase >= rate) {
                            analyzer.push(mono / channels)
                            phase -= rate
                        }
                    }
                }
                decoder.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        } finally { decoder.release() }
    } finally { extractor.release() }

    var title = fallback
    var artist = "本地音频"
    var cover: String? = null
    val meta = MediaMetadataRetriever()
    try {
        runCatching {
            meta.setDataSource(file.absolutePath)
            meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
            meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
            meta.embeddedPicture?.takeIf { it.size <= 8 * MB }?.let {
                File(file.parentFile, "cover.jpg").writeBytes(it)
                cover = "cover.jpg"
            }
        }
    } finally { meta.release() }
    return Song(id, title.take(120), artist.take(120), analyzer.generate(file.name, cover))
}
