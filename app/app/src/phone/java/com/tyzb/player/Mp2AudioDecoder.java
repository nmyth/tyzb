package com.tyzb.player;

import android.util.Log;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.SimpleDecoder;
import androidx.media3.decoder.SimpleDecoderOutputBuffer;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;

/**
 * Software MPEG-1/2 Layer II decoder for phones, which rarely expose an MP2
 * MediaCodec. TV builds do not compile this class and keep using hardware.
 *
 * <p>JLayer's {@link Decoder} caches the {@link Bitstream} and {@link Header} it
 * was first created with, so a fresh Bitstream per frame silently keeps decoding
 * stale data. Input is therefore fed through one continuous stream instead.
 */
final class Mp2AudioDecoder
        extends SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, DecoderException> {

    private Decoder decoder;
    private SampleBuffer sampleBuffer;
    private Bitstream bitstream;
    private final FeedInputStream feed = new FeedInputStream();
    private int sampleRate;
    private int channelCount;
    private boolean logged;
    private boolean loggedError;
    private int chunkCount;

    Mp2AudioDecoder(Format format) {
        super(new DecoderInputBuffer[1], new SimpleDecoderOutputBuffer[1]);
        sampleRate = format.sampleRate > 0 ? format.sampleRate : 48_000;
        channelCount = format.channelCount > 0 ? format.channelCount : 2;
        rebuildPipeline();
        setInitialInputBufferSize(4 * 1024);
        Log.d("tyzb", "mp2 decoder created mime=" + format.sampleMimeType
                + " ch=" + channelCount + " rate=" + sampleRate);
    }

    int getSampleRate() {
        return sampleRate;
    }

    int getChannelCount() {
        return channelCount;
    }

    @Override
    public String getName() {
        return "Mp2AudioDecoder";
    }

    @Override
    protected DecoderInputBuffer createInputBuffer() {
        return new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL);
    }

    @Override
    protected SimpleDecoderOutputBuffer createOutputBuffer() {
        return new SimpleDecoderOutputBuffer(this::releaseOutputBuffer);
    }

    @Override
    protected DecoderException createUnexpectedDecodeException(Throwable error) {
        return new DecoderException("MP2 decode failed", error);
    }

    @Override
    protected DecoderException decode(DecoderInputBuffer input, SimpleDecoderOutputBuffer output,
                                      boolean reset) {
        if (reset) {
            // Timestamps restarted; drop partial frames and filter history.
            feed.clear();
            rebuildPipeline();
        }
        ByteBuffer data = input.data;
        if (data == null || !data.hasRemaining()) {
            output.shouldBeSkipped = true;
            return null;
        }
        byte[] chunk = new byte[data.remaining()];
        data.get(chunk);
        feed.feed(chunk);
        chunkCount++;

        short[] pcm = new short[8 * 1024];
        int pcmLen = 0;

        while (true) {
            feed.dropToSync();
            int available = feed.size();
            if (available < 4) {
                break;
            }
            Header probe = probeHeader(feed.buffer(), feed.start(), available);
            if (probe == null) {
                feed.consume(1);
                continue;
            }
            // JLayer's calculate_framesize() excludes the 4-byte frame header.
            int frameSize = probe.calculate_framesize() + 4;
            if (frameSize < 5 || frameSize > 8 * 1024) {
                feed.consume(1);
                continue;
            }
            if (available < frameSize) {
                break;
            }
            int channels = probe.mode() == Header.SINGLE_CHANNEL ? 1 : 2;
            if (channels != channelCount || probe.frequency() != sampleRate) {
                channelCount = channels;
                sampleRate = probe.frequency();
                rebuildPipeline();
            }
            try {
                Header header = bitstream.readFrame();
                if (header == null) {
                    feed.consume(frameSize);
                    continue;
                }
                decoder.decodeFrame(header, bitstream);
                bitstream.closeFrame();
            } catch (Exception e) {
                if (!loggedError) {
                    loggedError = true;
                    Log.w("tyzb", "mp2 frame error", e);
                }
                feed.consume(frameSize);
                continue;
            }
            feed.consume(frameSize);
            int length = sampleBuffer.getBufferLength();
            short[] samples = sampleBuffer.getBuffer();
            if (length <= 0 || samples == null) {
                continue;
            }
            if (pcmLen + length > pcm.length) {
                pcm = Arrays.copyOf(pcm, Math.max(pcmLen + length, pcm.length * 2));
            }
            System.arraycopy(samples, 0, pcm, pcmLen, Math.min(length, samples.length));
            pcmLen += Math.min(length, samples.length);
        }

        if (pcmLen == 0) {
            // SimpleDecoder always queues the output buffer after a null return, so a
            // buffer that was never init()ed would reach the sink with a null data field.
            output.shouldBeSkipped = true;
            return null;
        }

        ByteBuffer out = output.init(input.timeUs, pcmLen * 2);
        out.order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < pcmLen; i++) {
            out.putShort(pcm[i]);
        }
        out.flip();
        if (!logged) {
            logged = true;
            int peak = 0;
            for (int i = 0; i < pcmLen; i++) {
                int v = Math.abs(pcm[i]);
                if (v > peak) {
                    peak = v;
                }
            }
            Log.d("tyzb", "mp2 pcm=" + pcmLen + " rate=" + sampleRate + " ch=" + channelCount
                    + " peak=" + peak + " chunk=" + chunkCount);
        }
        return null;
    }

    private void rebuildPipeline() {
        // Bitstream first, so the cached Layer II decoder inside Decoder points at
        // the stream we keep reading from.
        bitstream = new Bitstream(feed);
        decoder = new Decoder();
        sampleBuffer = new SampleBuffer(sampleRate, channelCount);
        decoder.setOutputBuffer(sampleBuffer);
    }

    private Header probeHeader(byte[] data, int offset, int available) {
        Bitstream stream = null;
        try {
            stream = new Bitstream(new ByteArrayInputStream(data, offset, available));
            return stream.readFrame();
        } catch (Exception e) {
            return null;
        } finally {
            if (stream != null) {
                try {
                    stream.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** Single-producer stream fed from decoder input buffers; all on the decode thread. */
    private static final class FeedInputStream extends InputStream {
        private byte[] buf = new byte[16 * 1024];
        private int start;
        private int end;

        void feed(byte[] data) {
            int live = end - start;
            if (live + data.length > buf.length) {
                byte[] grown = new byte[Math.max(buf.length * 2, live + data.length)];
                System.arraycopy(buf, start, grown, 0, live);
                buf = grown;
                start = 0;
                end = live;
            }
            System.arraycopy(data, 0, buf, end, data.length);
            end += data.length;
        }

        int size() {
            return end - start;
        }

        byte[] buffer() {
            return buf;
        }

        int start() {
            return start;
        }

        void consume(int count) {
            start = Math.min(end, start + count);
            if (start == end) {
                start = 0;
                end = 0;
            }
        }

        void clear() {
            start = 0;
            end = 0;
        }

        /** Drops leading bytes until a plausible MP2 frame sync, keeping a split 0xFF. */
        void dropToSync() {
            for (int i = start; i + 1 < end; i++) {
                if ((buf[i] & 0xFF) == 0xFF && (buf[i + 1] & 0xE0) == 0xE0) {
                    start = i;
                    return;
                }
            }
            start = end > start && (buf[end - 1] & 0xFF) == 0xFF ? end - 1 : end;
            if (start == end) {
                start = 0;
                end = 0;
            }
        }

        @Override
        public int read() {
            return start < end ? buf[start++] & 0xFF : -1;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            int count = Math.min(len, end - start);
            if (count <= 0) {
                return -1;
            }
            System.arraycopy(buf, start, b, off, count);
            start += count;
            return count;
        }
    }
}
