package com.nawaf.sada;

/** معالجة الصوت: فلاتر ضد الصفير، صدى، تردد (ريفيرب)، ومنع الصفير التلقائي. */
public class Dsp {
    private final int fs;

    // الإعدادات (تتغير من الواجهة)
    public volatile float micGain = 0.7f;   // 0..3
    public volatile float revWet = 0.35f;   // 0..1
    public volatile float roomSize = 0.5f;  // 0..1
    public volatile float echoWet = 0.2f;   // 0..1
    public volatile float echoMs = 250f;    // 80..600
    public volatile float outVol = 0.8f;    // 0..1.5
    public volatile boolean antiFeedback = true;

    public volatile float level = 0f;       // لمؤشر الصوت
    public volatile boolean ducking = false;

    // فلاتر
    private final Biquad hp, lp, hp2, lp2;
    // صدى
    private final float[] dBuf;
    private int dIdx = 0;
    // ريفيرب (Schroeder/Freeverb مبسط)
    private final float[][] comb;
    private final int[] combIdx;
    private final float[] combStore;
    private final float[][] ap;
    private final int[] apIdx;
    // منع الصفير
    private float env = 0f, guard = 1f;
    private int loudCount = 0;

    public Dsp(int fs) {
        this.fs = fs;
        hp = Biquad.highPass(fs, 160, 0.707);
        hp2 = Biquad.highPass(fs, 160, 0.707);
        lp = Biquad.lowPass(fs, 5500, 0.707);
        lp2 = Biquad.lowPass(fs, 5500, 0.707);
        dBuf = new float[fs]; // ثانية كاملة
        double k = fs / 44100.0;
        int[] cl = {1557, 1617, 1491, 1422, 1277, 1356};
        comb = new float[cl.length][];
        for (int i = 0; i < cl.length; i++) comb[i] = new float[(int) (cl[i] * k * 1.6)];
        combIdx = new int[cl.length];
        combStore = new float[cl.length];
        int[] al = {556, 441, 341, 225};
        ap = new float[al.length][];
        for (int i = 0; i < al.length; i++) ap[i] = new float[(int) (al[i] * k)];
        apIdx = new int[al.length];
    }

    public void process(float[] x, int n) {
        float g = micGain, rw = revWet, ew = echoWet, vol = outVol;
        boolean af = antiFeedback;
        int dLen = Math.max(1, Math.min(dBuf.length - 1, (int) (echoMs * fs / 1000f)));
        float eFb = Math.min(0.7f, ew * 0.75f);
        float cFb = 0.70f + roomSize * 0.18f;
        float damp = 0.35f;
        float peak = 0f;
        for (int i = 0; i < n; i++) {
            float s = x[i] * g;
            if (af) { s = lp2.run(lp.run(hp2.run(hp.run(s)))); }
            else { s = hp.run(s); }

            // صدى
            int r = dIdx - dLen; if (r < 0) r += dBuf.length;
            float echo = dBuf[r];
            dBuf[dIdx] = s + echo * eFb;
            if (++dIdx >= dBuf.length) dIdx = 0;

            // ريفيرب
            float rin = s * 0.12f, rsum = 0f;
            for (int c = 0; c < comb.length; c++) {
                float[] b = comb[c];
                int len = (int) (b.length * (0.62f + roomSize * 0.38f));
                int idx = combIdx[c]; if (idx >= len) idx = 0;
                float o = b[idx];
                combStore[c] = o * (1 - damp) + combStore[c] * damp;
                b[idx] = rin + combStore[c] * cFb;
                combIdx[c] = idx + 1;
                rsum += o;
            }
            for (int a = 0; a < ap.length; a++) {
                float[] b = ap[a];
                int idx = apIdx[a];
                float bo = b[idx];
                float o = -rsum + bo;
                b[idx] = rsum + bo * 0.5f;
                apIdx[a] = idx + 1 >= b.length ? 0 : idx + 1;
                rsum = o;
            }

            float y = s + echo * ew + rsum * rw * 1.6f;

            // منع الصفير: إذا الصوت عالي ومستمر، نخفّض تلقائيًا
            float a2 = Math.abs(y);
            env = a2 > env ? env + (a2 - env) * 0.02f : env + (a2 - env) * 0.0005f;
            if (af) {
                if (env > 0.45f) loudCount++; else loudCount = Math.max(0, loudCount - 2);
                if (loudCount > fs / 4) guard += (0.15f - guard) * 0.002f;
                else guard += (1f - guard) * 0.00003f;
            } else guard = 1f;
            y *= guard * vol;

            // محدد ناعم
            if (y > 1f || y < -1f) y = y > 0 ? 1f : -1f;
            else y = y * (1.5f - 0.5f * y * y);
            x[i] = y;
            if (a2 > peak) peak = a2;
        }
        level = peak;
        ducking = guard < 0.7f;
    }

    static class Biquad {
        double b0, b1, b2, a1, a2, z1, z2;
        float run(float in) {
            double out = in * b0 + z1;
            z1 = in * b1 + z2 - a1 * out;
            z2 = in * b2 - a2 * out;
            return (float) out;
        }
        static Biquad make(double b0, double b1, double b2, double a0, double a1, double a2) {
            Biquad q = new Biquad();
            q.b0 = b0 / a0; q.b1 = b1 / a0; q.b2 = b2 / a0; q.a1 = a1 / a0; q.a2 = a2 / a0;
            return q;
        }
        static Biquad highPass(int fs, double f, double Q) {
            double w = 2 * Math.PI * f / fs, c = Math.cos(w), al = Math.sin(w) / (2 * Q);
            return make((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al);
        }
        static Biquad lowPass(int fs, double f, double Q) {
            double w = 2 * Math.PI * f / fs, c = Math.cos(w), al = Math.sin(w) / (2 * Q);
            return make((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + al, -2 * c, 1 - al);
        }
    }
}
