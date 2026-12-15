package com.wreck.wallpaper;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.WallpaperManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Editor extends Activity {
    static final int BG = 0xFF0F1115;
    static final int ACCENT = 0xFF6C5CE7;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final String[] NAMES = {"Saturation", "Cool / Warm", "Vintage", "Blur", "Vignette"};

    final int[] val = new int[5];
    final TextView[] labels = new TextView[5];
    final SeekBar[] bars = new SeekBar[5];
    final ExecutorService pool = Executors.newSingleThreadExecutor();
    final Handler ui = new Handler(Looper.getMainLooper());
    volatile int version = 0;
    Bitmap srcSmall;
    ImageView iv;
    String name;
    boolean own;

    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        name = getIntent().getStringExtra("name");
        own = getIntent().getBooleanExtra("own", false);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setPadding(dp(12), dp(12), dp(12), dp(4));
        root.addView(iv, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(4), dp(20), dp(4));
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            TextView lab = new TextView(this);
            lab.setTextColor(0xFFC9CDD6);
            lab.setTextSize(12);
            lab.setPadding(0, dp(6), 0, 0);
            labels[i] = lab;
            panel.addView(lab);
            SeekBar sb = new SeekBar(this);
            sb.setMax(i < 2 ? 200 : 100);
            sb.setProgress(i < 2 ? 100 : 0);
            sb.setProgressTintList(ColorStateList.valueOf(ACCENT));
            sb.setThumbTintList(ColorStateList.valueOf(ACCENT));
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar s, int p, boolean user) {
                    val[idx] = idx < 2 ? p - 100 : p;
                    label(idx);
                    schedule();
                }
                @Override public void onStartTrackingTouch(SeekBar s) { }
                @Override public void onStopTrackingTouch(SeekBar s) { }
            });
            bars[i] = sb;
            panel.addView(sb);
            label(i);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(panel);
        root.addView(sv, new LinearLayout.LayoutParams(MATCH, dp(270)));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setPadding(dp(12), dp(8), dp(12), dp(16));
        bar.addView(btn("Reset", v -> {
            for (int i = 0; i < 5; i++) bars[i].setProgress(i < 2 ? 100 : 0);
        }));
        bar.addView(btn("Save", v -> output(0)));
        bar.addView(btn("Set", v -> chooseTarget()));
        root.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));

        setContentView(root);

        pool.execute(() -> {
            final Bitmap bm = decode(720);
            ui.post(() -> {
                if (bm == null) { toast("Could not open image"); finish(); return; }
                srcSmall = bm;
                schedule();
            });
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pool.shutdownNow();
    }

    void label(int i) { labels[i].setText(NAMES[i] + ": " + val[i]); }

    TextView btn(String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(15);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(8), dp(14), dp(8), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setColor(ACCENT);
        g.setCornerRadius(dp(24));
        t.setBackground(g);
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        lp.setMargins(dp(6), 0, dp(6), 0);
        t.setLayoutParams(lp);
        return t;
    }

    void schedule() {
        if (srcSmall == null) return;
        final int ver = ++version;
        final int[] snap = val.clone();
        pool.execute(() -> {
            if (ver != version) return;
            final Bitmap out = render(srcSmall, snap);
            ui.post(() -> { if (ver == version) iv.setImageBitmap(out); });
        });
    }

    void chooseTarget() {
        new AlertDialog.Builder(this)
            .setItems(new String[]{"Home screen", "Lock screen", "Both"}, (d, which) -> {
                int f = which == 0 ? WallpaperManager.FLAG_SYSTEM
                      : which == 1 ? WallpaperManager.FLAG_LOCK
                      : (WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK);
                output(f);
            })
            .show();
    }

    // flags == 0 means save to My wallpapers
    void output(final int flags) {
        final int[] snap = val.clone();
        toast("Working...");
        pool.execute(() -> {
            String msg;
            try {
                DisplayMetrics dm = getResources().getDisplayMetrics();
                Bitmap full = decode(Math.max(dm.widthPixels, dm.heightPixels));
                if (full == null) throw new Exception("decode");
                Bitmap res = render(full, snap);
                if (flags == 0) {
                    File dir = new File(getFilesDir(), "mine");
                    dir.mkdirs();
                    File f = new File(dir, System.currentTimeMillis() + "_edit.jpg");
                    try (FileOutputStream os = new FileOutputStream(f)) {
                        res.compress(Bitmap.CompressFormat.JPEG, 92, os);
                    }
                    msg = "Saved to your wallpapers";
                } else {
                    WallpaperManager.getInstance(this).setBitmap(res, null, true, flags);
                    msg = "Wallpaper set";
                }
            } catch (Throwable e) {
                msg = "Could not finish";
            }
            final String m = msg;
            ui.post(() -> toast(m));
        });
    }

    InputStream open() throws Exception {
        if (own) return new FileInputStream(new File(new File(getFilesDir(), "mine"), name));
        return getAssets().open("wallpapers/" + name);
    }

    Bitmap decode(int maxSide) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = open()) { BitmapFactory.decodeStream(in, null, o); }
            int s = 1;
            while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= maxSide) s *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = s;
            Bitmap b;
            try (InputStream in = open()) { b = BitmapFactory.decodeStream(in, null, o); }
            if (b == null) return null;
            int m = Math.max(b.getWidth(), b.getHeight());
            if (m > maxSide) {
                float f = maxSide / (float) m;
                b = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * f), Math.round(b.getHeight() * f), true);
            }
            return b;
        } catch (Throwable e) {
            return null;
        }
    }

    static ColorMatrix colorMatrix(int[] v) {
        ColorMatrix cm = new ColorMatrix();
        ColorMatrix sat = new ColorMatrix();
        sat.setSaturation(1f + v[0] / 100f);
        cm.postConcat(sat);
        float w = v[1] / 100f;
        cm.postConcat(new ColorMatrix(new float[]{
            1f + 0.25f * w, 0, 0, 0, 18f * w,
            0, 1f + 0.04f * w, 0, 0, 0,
            0, 0, 1f - 0.25f * w, 0, -18f * w,
            0, 0, 0, 1, 0}));
        float t = v[2] / 100f;
        if (t > 0) {
            float[] id = {1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0};
            float[] sep = {0.393f, 0.769f, 0.189f, 0, 0, 0.349f, 0.686f, 0.168f, 0, 0,
                           0.272f, 0.534f, 0.131f, 0, 0, 0, 0, 0, 1, 0};
            float[] m = new float[20];
            for (int i = 0; i < 20; i++) m[i] = id[i] * (1f - t) + sep[i] * t;
            float k = 1f - 0.2f * t;
            for (int row = 0; row < 3; row++) {
                for (int col = 0; col < 3; col++) m[row * 5 + col] *= k;
                m[row * 5 + 4] = 30f * t;
            }
            cm.postConcat(new ColorMatrix(m));
        }
        return cm;
    }

    static Bitmap render(Bitmap src, int[] v) {
        int w = src.getWidth(), h = src.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(Color.BLACK);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(new ColorMatrixColorFilter(colorMatrix(v)));
        c.drawBitmap(src, 0, 0, p);
        if (v[3] > 0) {
            int r = Math.max(1, Math.round(v[3] / 100f * 0.03f * Math.max(w, h)));
            blur(out, r);
        }
        if (v[4] > 0) {
            float cx = w / 2f, cy = h / 2f;
            float rad = (float) Math.hypot(cx, cy);
            int a = (int) (v[4] / 100f * 215f);
            Paint vp = new Paint();
            vp.setShader(new RadialGradient(cx, cy, rad,
                new int[]{0x00000000, 0x00000000, a << 24},
                new float[]{0f, 0.4f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, vp);
        }
        return out;
    }

    static void blur(Bitmap bm, int r) {
        int w = bm.getWidth(), h = bm.getHeight();
        int[] a = new int[w * h];
        int[] b = new int[w * h];
        bm.getPixels(a, 0, w, 0, 0, w, h);
        for (int k = 0; k < 2; k++) {
            hpass(a, b, w, h, r);
            vpass(b, a, w, h, r);
        }
        bm.setPixels(a, 0, w, 0, 0, w, h);
    }

    static void hpass(int[] s, int[] d, int w, int h, int r) {
        int n = 2 * r + 1;
        for (int y = 0; y < h; y++) {
            int o = y * w, sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int p = s[o + Math.min(Math.max(i, 0), w - 1)];
                sr += (p >> 16) & 255; sg += (p >> 8) & 255; sb += p & 255;
            }
            for (int x = 0; x < w; x++) {
                d[o + x] = 0xFF000000 | ((sr / n) << 16) | ((sg / n) << 8) | (sb / n);
                int ad = s[o + Math.min(x + r + 1, w - 1)];
                int rm = s[o + Math.max(x - r, 0)];
                sr += ((ad >> 16) & 255) - ((rm >> 16) & 255);
                sg += ((ad >> 8) & 255) - ((rm >> 8) & 255);
                sb += (ad & 255) - (rm & 255);
            }
        }
    }

    static void vpass(int[] s, int[] d, int w, int h, int r) {
        int n = 2 * r + 1;
        for (int x = 0; x < w; x++) {
            int sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int p = s[Math.min(Math.max(i, 0), h - 1) * w + x];
                sr += (p >> 16) & 255; sg += (p >> 8) & 255; sb += p & 255;
            }
            for (int y = 0; y < h; y++) {
                d[y * w + x] = 0xFF000000 | ((sr / n) << 16) | ((sg / n) << 8) | (sb / n);
                int ad = s[Math.min(y + r + 1, h - 1) * w + x];
                int rm = s[Math.max(y - r, 0) * w + x];
                sr += ((ad >> 16) & 255) - ((rm >> 16) & 255);
                sg += ((ad >> 8) & 255) - ((rm >> 8) & 255);
                sb += (ad & 255) - (rm & 255);
            }
        }
    }
                     }
