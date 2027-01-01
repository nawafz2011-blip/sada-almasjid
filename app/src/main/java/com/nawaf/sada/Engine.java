package com.nawaf.sada;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;

/** محرك الصوت: يشتغل داخل خدمة أمامية عشان يكمل حتى لو فتحت الكاميرا. */
public class Engine {
    static final int FS = 48000;
    private static Dsp dsp;
    static volatile boolean running;
    static volatile boolean cameraMode;
    static volatile String deviceName = "";
    static volatile String error = null;
    private static Thread worker;

    static synchronized Dsp dsp() {
        if (dsp == null) dsp = new Dsp(FS);
        return dsp;
    }

    static synchronized void start(Context ctx) {
        if (running) return;
        running = true;
        error = null;
        final Context app = ctx.getApplicationContext();
        worker = new Thread(() -> loop(app), "sada-audio");
        worker.setPriority(Thread.MAX_PRIORITY);
        worker.start();
    }

    static synchronized void stop() {
        running = false;
        if (worker != null) {
            try { worker.join(800); } catch (InterruptedException ignored) {}
            worker = null;
        }
    }

    static AudioDeviceInfo pickUsbMic(AudioManager am) {
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            int t = d.getType();
            if (t == AudioDeviceInfo.TYPE_USB_DEVICE || t == AudioDeviceInfo.TYPE_USB_HEADSET) return d;
        }
        return null;
    }

    private static AudioRecord open(int src, int size) {
        try {
            AudioRecord r = new AudioRecord(src, FS, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size);
            if (r.getState() == AudioRecord.STATE_INITIALIZED) return r;
            r.release();
        } catch (Exception ignored) {}
        return null;
    }

    private static void loop(Context ctx) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        int minIn = Math.max(AudioRecord.getMinBufferSize(FS, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 4096);
        int minOut = AudioTrack.getMinBufferSize(FS, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec = null;
        AudioTrack trk = null;
        Dsp d = dsp();
        try {
            // وضع الكاميرا: مصدر "مكالمة" — أندرويد يخليه يشتغل حتى لو تطبيق ثاني (الكاميرا) يستخدم المايك
            if (cameraMode) rec = open(MediaRecorder.AudioSource.VOICE_COMMUNICATION, minIn);
            if (rec == null && Build.VERSION.SDK_INT >= 29) rec = open(MediaRecorder.AudioSource.VOICE_PERFORMANCE, minIn);
            if (rec == null) rec = open(MediaRecorder.AudioSource.MIC, minIn);
            if (rec == null) throw new IllegalStateException("mic");

            AudioDeviceInfo usb = pickUsbMic(am);
            if (usb != null) {
                rec.setPreferredDevice(usb);
                deviceName = "مايك USB (" + usb.getProductName() + ")";
            } else {
                deviceName = "مايك الجوال";
            }
            if (cameraMode) deviceName += " — وضع الكاميرا";

            AudioFormat fmt = new AudioFormat.Builder().setSampleRate(FS)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
            android.media.AudioAttributes attr = new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build();
            AudioTrack.Builder tb = new AudioTrack.Builder().setAudioAttributes(attr).setAudioFormat(fmt)
                    .setBufferSizeInBytes(minOut).setTransferMode(AudioTrack.MODE_STREAM);
            if (Build.VERSION.SDK_INT >= 26) tb.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
            trk = tb.build();

            final int N = 192; // 4ms
            short[] in = new short[N];
            float[] f = new float[N];
            rec.startRecording();
            trk.play();
            while (running) {
                int n = rec.read(in, 0, N);
                if (n <= 0) continue;
                for (int i = 0; i < n; i++) f[i] = in[i] / 32768f;
                d.process(f, n);
                for (int i = 0; i < n; i++) in[i] = (short) (f[i] * 32767f);
                trk.write(in, 0, n);
            }
        } catch (Exception e) {
            error = "ما قدرت أشغّل الصوت: " + e.getClass().getSimpleName();
            running = false;
        } finally {
            if (rec != null) { try { rec.stop(); } catch (Exception ignored) {} rec.release(); }
            if (trk != null) { try { trk.stop(); } catch (Exception ignored) {} trk.release(); }
        }
    }
}
