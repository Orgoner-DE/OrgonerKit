package de.h4y.hoerwaechter;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/**
 * Kleine Startmelodie (ca. 0,9 s): drei weiche Töne aufwärts, im Code erzeugt – keine Datei, kein Netz.
 * Spielt nur, wenn das Handy nicht lautlos ist und kein Gespräch läuft.
 */
public final class Chime {
    private Chime() {}

    public static void play(Context ctx) {
        Context c = ctx.getApplicationContext();
        if (!Prefs.startSound(c)) return;
        AudioManager am = c.getSystemService(AudioManager.class);
        if (am == null || am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL || Healer.inCall(c)) return;
        new Thread(() -> {
            try {
                int rate = 44100;
                double[] notes = {659.25, 783.99, 1046.50};   // E5 – G5 – C6
                double[] starts = {0.00, 0.16, 0.32};
                double len = 0.90;
                int n = (int) (rate * len);
                short[] pcm = new short[n];
                for (int k = 0; k < notes.length; k++) {
                    int s0 = (int) (starts[k] * rate);
                    for (int i = s0; i < n; i++) {
                        double t = (i - s0) / (double) rate;
                        double env = Math.min(1.0, t / 0.012) * Math.exp(-t * 5.5);   // weicher Anschlag, sanftes Ausklingen
                        double w = Math.sin(2 * Math.PI * notes[k] * t) + 0.25 * Math.sin(4 * Math.PI * notes[k] * t);
                        pcm[i] += (short) (w * env * 0.18 * Short.MAX_VALUE / 1.25);
                    }
                }
                AudioTrack tr = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .setBufferSizeInBytes(n * 2).build();
                tr.write(pcm, 0, n);
                tr.play();
                Thread.sleep((long) (len * 1000) + 100);
                tr.release();
            } catch (Throwable ignored) {}
        }, "chime").start();
    }
}
