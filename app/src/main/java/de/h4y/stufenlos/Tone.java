package de.h4y.stufenlos;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/** Gleichmäßiger Testton (Endlosschleife), um den Regler zu hören. */
final class Tone {
    private AudioTrack t;

    int session() { return t.getAudioSessionId(); }

    boolean playing() { return t != null; }

    void start() {
        stop();
        int sr = 48000;
        short[] s = new short[sr]; // 1 s, 330 Hz: volle Perioden -> nahtlose Schleife
        for (int i = 0; i < s.length; i++)
            s[i] = (short) (8000 * Math.sin(2 * Math.PI * 330 * i / sr));
        t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(sr)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(s.length * 2)
                .setTransferMode(AudioTrack.MODE_STATIC).build();
        t.write(s, 0, s.length);
        t.setLoopPoints(0, s.length, -1);
        t.play();
    }

    void stop() {
        if (t == null) return;
        try { t.stop(); } catch (Exception ignored) {}
        t.release();
        t = null;
    }
}
