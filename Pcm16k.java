package com.roohu.clipforge;

import android.content.Context;
import android.net.Uri;

import java.io.ByteArrayOutputStream;

/** Decodes only the requested time window and resamples it to 16 kHz mono PCM16. */
final class Pcm16k {
    final byte[] data;
    final double base;   // source-video time (s) of the first output sample
    private Pcm16k(byte[] d, double b) { data = d; base = b; }

    static Pcm16k decode(Context ctx, Uri uri, double startS, double endS, Transcriber.Prog prog) throws Exception {
        final ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 20);
        final double[] base = {-1};
        AudioDecode.run(ctx, uri, startS, endS, new AudioDecode.Sink() {
            double bucketEnd = Double.NaN, sum;
            int samples;
            @Override public void reset() {
                out.reset(); base[0] = -1; bucketEnd = Double.NaN; sum = 0; samples = 0;
            }

            private void flush() {
                if (samples <= 0) return;
                short value = (short) Math.max(-32768, Math.min(32767, Math.round(sum / samples)));
                out.write(value & 0xFF);
                out.write((value >> 8) & 0xFF);
                sum = 0; samples = 0;
            }

            @Override public void finish() { flush(); }

            @Override public void pcm(short[] pcm, int count, int ch, int sr, long ptsUs) {
                if (pcm == null || count <= 0 || ch <= 0 || sr <= 0) return;
                final double chunkStart = ptsUs / 1_000_000.0;
                final double period = 1.0 / sr;
                for (int frame = 0, p = 0; p + ch <= count; frame++, p += ch) {
                    double time = chunkStart + frame * period;
                    if (time < startS) continue;
                    if (time >= endS) break;
                    if (base[0] < 0) {
                        base[0] = time;
                        bucketEnd = time + 1.0 / 16000.0;
                    }
                    while (time >= bucketEnd) {
                        flush();
                        bucketEnd += 1.0 / 16000.0;
                    }
                    long mono = 0;
                    for (int c = 0; c < ch; c++) mono += pcm[p + c];
                    sum += mono / (double) ch;
                    samples++;
                }
            }
        }, p -> { if (prog != null) prog.on(p); });
        return new Pcm16k(out.toByteArray(), Math.max(0, base[0]));
    }
}
