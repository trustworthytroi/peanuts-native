package dev.peanuts.build;

import dev.peanuts.ui.PUi;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** Internal preparation mode of the non-exported GameActivity; never a normal play session. */
public final class ShaderCapture {
    private static final String DIR = "pn_capture_dir", SAVE = "pn_capture_save", KEYS = "pn_capture_keys";
    private ShaderCapture() {}

    static Intent intent(android.content.Context c, String title, File game, File pack, File dir, File save, String keys) {
        return new Intent().setClassName(c.getPackageName(), "dev.nxnative.android.GameActivity")
                .putExtra("title_id", title).putExtra("name", game.getName()).putExtra("game", game.getPath())
                .putExtra("pack", pack.getPath()).putExtra(DIR, dir.getPath()).putExtra(SAVE, save.getPath()).putExtra(KEYS, keys == null ? "" : keys)
                .putExtra("no_pause", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
    }

    public static boolean active(Activity a) { return a.getIntent().hasExtra(DIR); }

    /** The capture process is identified by PID, not ActivityManager's sometimes incomplete process list. */
    public static void started(Activity a) throws IOException {
        if (!active(a)) return;
        RuntimeShaderCaptureState.markProcess(new File(a.getIntent().getStringExtra(DIR)), android.os.Process.myPid());
        // The game Activity runs in :game. Keep that process in Android's foreground group while
        // the build temporarily backgrounds its shader-capture Activity; otherwise LMK treats it
        // as a cached game process even though the main BuildService is foreground.
        dev.peanuts.GameHold.start(a, "Finishing graphics setup");
    }

    /** Capture time advances only while its rendering Activity is resumed; backgrounding pauses, rather than fails, the build. */
    public static void foreground(Activity a, boolean foreground) {
        if (!active(a)) return;
        try {
            RuntimeShaderCaptureState.setForeground(new File(a.getIntent().getStringExtra(DIR)), foreground);
        } catch (IOException e) {
            android.util.Log.w("peanuts.build", "capture foreground state: " + e);
        }
    }

    public static File save(Activity a) throws IOException {
        if (!active(a)) return null;
        File save = new File(a.getIntent().getStringExtra(SAVE));
        if (!save.isDirectory() && !save.mkdirs()) throw new IOException("Finishing graphics setup could not make its folder.");
        return save;
    }

    public static void environment(Activity a, List<String> env) {
        if (!active(a)) return;
        // A preparation boot gets no player's save, companion or sound, and no scripted input but the profile's own capture_keys.
        // PEANUTS: use the host's single default account; a multi-user selector would wait for input during Build.
        env.removeIf(s -> s.startsWith("DM_KEYS=") || s.startsWith("DM_SAVE=") || s.startsWith("DM_GLSLC_CAPTURE=")
                || s.startsWith("DM_AUDIO=") || s.startsWith("PN_COMPANION=")
                || s.startsWith("DM_USERS=") || s.startsWith("DM_USER="));
        env.add("DM_SAVE=" + a.getIntent().getStringExtra(SAVE));
        env.add("DM_GLSLC_CAPTURE=" + a.getIntent().getStringExtra(DIR));
        env.add("DM_AUDIO=0");
        env.add("PN_COMPANION=off");
        // The empty save can leave a game on a first-run screen that waits for a button (issue #111): the profile's presses get it past
        String keys = a.getIntent().getStringExtra(KEYS);
        if (keys != null && !keys.isEmpty()) env.add("DM_KEYS=" + keys);
    }

    /** Keep the rendering surface alive underneath an opaque preparation screen. */
    public static void cover(Activity a, FrameLayout root) {
        if (!active(a)) return;
        File progressDir = new File(a.getIntent().getStringExtra(DIR));
        float density = a.getResources().getDisplayMetrics().density;
        int pad = Math.round(24 * density);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(pad, pad, pad, pad);
        box.setBackgroundColor(0xff101714);
        box.setClickable(true);

        TextView heading = new TextView(a);
        heading.setText("Finishing graphics setup");
        heading.setGravity(Gravity.CENTER);
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(22);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        box.addView(heading, new LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT));

        ProgressBar progress = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(false);
        progress.setMax(100);
        progress.setProgress(0);
        LinearLayout.LayoutParams progressLayout = new LinearLayout.LayoutParams(-1, Math.max(8, Math.round(8 * density)));
        progressLayout.setMargins(0, Math.round(24 * density), 0, Math.round(10 * density));
        box.addView(progress, progressLayout);

        TextView detail = new TextView(a);
        detail.setText("Waiting for shader capture to start…");
        detail.setGravity(Gravity.CENTER);
        detail.setTextColor(0xffd0d5dc);
        detail.setTextSize(17);
        box.addView(detail, new LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView instruction = new TextView(a);
        instruction.setText("This step finishes automatically.\n\nPlease keep this screen open until setup is complete.");
        instruction.setGravity(Gravity.CENTER);
        instruction.setTextColor(Color.WHITE);
        instruction.setTextSize(17);
        LinearLayout.LayoutParams instructionLayout = new LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT);
        instructionLayout.setMargins(0, Math.round(22 * density), 0, Math.round(18 * density));
        box.addView(instruction, instructionLayout);

        Button cancel = new Button(a);
        cancel.setText("Cancel");
        cancel.setOnClickListener(v -> cancel(a));
        box.addView(cancel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Handler ui = new Handler(Looper.getMainLooper());
        Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            if (!box.isAttachedToWindow()) return;
            String[] snapshot = RuntimeShaderCaptureState.readProgress(progressDir);
            if (snapshot != null) {
                try {
                    int percent = Integer.parseInt(snapshot[0]);
                    progress.setProgress(percent);
                    detail.setText(PUi.joined(snapshot[1], percent + "%"));
                } catch (NumberFormatException ignored) { }
            }
            ui.postDelayed(refresh[0], 350);
        };
        box.addOnAttachStateChangeListener(new android.view.View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(android.view.View view) { ui.post(refresh[0]); }
            @Override public void onViewDetachedFromWindow(android.view.View view) { ui.removeCallbacks(refresh[0]); }
        });
        root.addView(box, new FrameLayout.LayoutParams(-1, -1));
    }

    public static void cancel(Activity a) {
        a.startService(new Intent(a, BuildService.class).setAction(BuildService.ACTION_CANCEL));
    }

    public static void failure(Activity a, String why) {
        try { Files.write(error(new File(a.getIntent().getStringExtra(DIR))).toPath(), why.getBytes(StandardCharsets.UTF_8)); }
        catch (IOException e) { android.util.Log.w("peanuts.build", "capture error: " + e); }
    }

    static File error(File dir) { return new File(dir, "capture-error.txt"); }
}
