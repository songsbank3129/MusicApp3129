package com.songsbank.muzi;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;

// Short cold-start overlay. Library loading continues behind it.
final class LaunchIntro extends FrameLayout {
    private final Runnable complete;
    private volatile boolean closed;
    private final LinearLayout mark;
    private final TextView signature;

    LaunchIntro(Activity owner, Runnable complete) {
        super(owner);
        this.complete = complete;
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff20443b, 0xff091918});
        background.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        background.setGradientRadius(320 * getResources().getDisplayMetrics().density);
        setBackground(background);
        mark = new LinearLayout(owner);
        mark.setOrientation(LinearLayout.VERTICAL);
        mark.setGravity(Gravity.CENTER);
        TextView brand = label("Muzi", 55, 0xfffff9eb, -0.04f);
        mark.addView(brand, new LinearLayout.LayoutParams(-2, -2));
        signature = label("js", 18, 0xffffdc94, 0.055f);
        mark.addView(signature, new LinearLayout.LayoutParams(-1, -2));
        signature.setScaleX(.74f);
        signature.setScaleY(.74f);
        addView(mark, new LayoutParams(-2, -2, Gravity.CENTER));
        mark.setAlpha(0);
        mark.setScaleX(.9f);
        mark.setScaleY(.9f);
        signature.setAlpha(0);
        owner.addContentView(this, new ViewGroup.LayoutParams(-1, -1));
        postOnAnimation(this::begin);
    }

    private TextView label(String text, int size, int color, float spacing) {
        TextView v = new TextView(getContext());
        v.setText(text);
        v.setGravity(Gravity.CENTER);
        v.setTextColor(color);
        v.setTextSize(size);
        v.setIncludeFontPadding(false);
        v.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        v.setLetterSpacing(spacing);
        return v;
    }

    private void begin() {
        if (closed) return;
        if (!ValueAnimator.areAnimatorsEnabled()) { finish(); return; }
        mark.setTranslationY(12 * getResources().getDisplayMetrics().density);
        mark.animate().translationY(0).alpha(1).scaleX(1).scaleY(1).setDuration(480)
                .setInterpolator(new DecelerateInterpolator()).start();
        signature.setTranslationY(6 * getResources().getDisplayMetrics().density);
        signature.animate().translationY(0).alpha(1).scaleX(1f).scaleY(1f)
                .setInterpolator(new DecelerateInterpolator()).setStartDelay(225).setDuration(455).start();
        animate().alpha(0).setStartDelay(1020).setDuration(260).withEndAction(this::finish).start();
        postDelayed(timeout, 1550);
        new Thread(this::playChime, "Muzi-intro").start();
    }

    private final Runnable timeout = this::finish;

    void finish() {
        if (closed) return;
        closed = true;
        removeCallbacks(timeout);
        animate().cancel();
        mark.animate().cancel();
        signature.animate().cancel();
        if (getParent() instanceof ViewGroup) ((ViewGroup)getParent()).removeView(this);
        complete.run();
    }

    // Two overlapping, softly decaying notes. No bundled media or audio focus change.
    static short[] chime() {
        short[] pcm = new short[24000];
        for (int i = 0; i < pcm.length; i++) {
            double t = i / 24000.0;
            double sample = note(t, 523.25) + .72 * note(t - .23, 783.99);
            pcm[i] = (short)(2200 * sample * Math.min(1, (1 - t) * 15));
        }
        return pcm;
    }

    private static double note(double time, double hz) {
        if (time <= 0) return 0;
        return Math.sin(2 * Math.PI * hz * time) * Math.min(1, time * 30) * Math.exp(-5 * time);
    }

    private void playChime() {
        AudioTrack track = null;
        try {
            Context app = getContext().getApplicationContext();
            AudioManager audio = app.getSystemService(AudioManager.class);
            NotificationManager notifications = app.getSystemService(NotificationManager.class);
            if (closed || audio.isMusicActive() || audio.getMode() != AudioManager.MODE_NORMAL
                    || audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL
                    || audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
                    || notifications.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL) return;
            short[] pcm = chime();
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.length * 2).build();
            if (track.write(pcm, 0, pcm.length) != pcm.length || closed || audio.isMusicActive()) return;
            track.play();
            for (int i = 0; i < 44 && !closed && track.getPlaybackHeadPosition() < pcm.length; i++)
                android.os.SystemClock.sleep(25);
        } catch (RuntimeException ignored) {
            // Sound is optional, including on devices without a usable output.
        } finally {
            if (track != null) track.release();
        }
    }
}
