package com.zakponeck.orange3ds;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

public class EmulatorActivity extends Activity implements SurfaceHolder.Callback {
    String romPath, gameName, gameFile;
    int profile = 0;
    long playStartMs = 0;
    boolean editMode = false;
    View selectedGroup;
    final java.util.Map<String, View> controlGroups = new java.util.LinkedHashMap<>();
    FrameLayout controlsRoot, editBar;
    SurfaceView surfaceView;
    volatile boolean started = false, audioRun = false, pausedFlag = false;
    boolean menuOpen = false, lifecyclePaused = false, dialogOpen = false, hideMode = false;
    FrameLayout rootLayout;
    final java.util.Map<Integer, Button> padById = new java.util.HashMap<>();
    Thread audioThread;
    volatile AudioTrack audioTrack;
    TextView status;
    final List<Button> padButtons = new ArrayList<>();
    final List<StickView> sticks = new ArrayList<>();
    int touchPointerId = -1;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        romPath = getIntent().getStringExtra("rom");
        gameName = getIntent().getStringExtra("name");
        gameFile = getIntent().getStringExtra("file");
        if (gameFile == null && romPath != null) gameFile = new File(romPath).getName();
        profile = getIntent().getIntExtra("profile", 0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        rootLayout = root;
        root.setBackgroundColor(0xFF0D0602);
        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        root.addView(surfaceView, new FrameLayout.LayoutParams(-1, -1));
        surfaceView.setOnTouchListener((v, e) -> {
            // Doble pantalla 400x480: superior 400x240, inferior 320x240
            // centrada (x de 0.10 a 0.90 del ancho). Solo la inferior acepta
            // toque; fuera de ella se suelta el puntero.
            float aspect = 400f / 480f;
            float vw = Math.min(v.getWidth(), v.getHeight() * aspect);
            float vh = vw / aspect;
            float left = (v.getWidth() - vw) / 2f, top = (v.getHeight() - vh) / 2f;
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                if (touchPointerId != -1) return true; // un solo dedo en pantalla
                touchPointerId = e.getPointerId(e.getActionIndex());
            }
            if (action == MotionEvent.ACTION_CANCEL) {
                touchPointerId = -1;
                Native.setPointer(0, 0, false);
                return true;
            }
            int idx = touchPointerId == -1 ? -1 : e.findPointerIndex(touchPointerId);
            if (idx < 0) return true;
            float nx = (e.getX(idx) - left) / vw, ny = (e.getY(idx) - top) / vh;
            boolean up = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP;
            if (up && e.getPointerId(e.getActionIndex()) == touchPointerId) {
                touchPointerId = -1;
                Native.setPointer(0, 0, false);
                return true;
            }
            boolean inLower = ny >= 0.5f && ny <= 1f && nx >= 0.10f && nx <= 0.90f;
            if (!inLower) {
                Native.setPointer(0, 0, false);
                return true;
            }
            Native.setPointer(clamp16((nx * 2f - 1f) * 32767),
                              clamp16((ny * 2f - 1f) * 32767), true);
            return true;
        });
        status = new TextView(this);
        status.setText("Cargando " + gameName + "…");
        status.setTextColor(0xFFFFF3E6); status.setTextSize(17);
        status.setGravity(Gravity.CENTER);
        if (romPath == null || !new File(romPath).exists())
            status.setText("Ese juego ya no está en la biblioteca.\nVuelve atrás e impórtalo otra vez.");
        root.addView(status, new FrameLayout.LayoutParams(-1, -1));
        root.addView(controls());
        setContentView(root);
        hideBars();
    }
    static int clamp16(float v) { return Math.max(-32767, Math.min(32767, (int) v)); }
    void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration cfg) {
        super.onConfigurationChanged(cfg);
        // Girar no reinicia el juego: solo se reubican los controles por defecto
        // para vertical/horizontal conservando posiciones y ocultos guardados.
        if (editMode) exitEditMode(false);
        if (rootLayout != null && controlsRoot != null) {
            rootLayout.removeView(controlsRoot);
            rootLayout.addView(controls());
        }
        hideBars();
    }
    @Override public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f) hideBars(); else clearInputs();
    }

    public void surfaceCreated(SurfaceHolder h) {
        if (started) { Native.attachSurface(h.getSurface()); return; }
        started = true;
        File core = new File(getApplicationInfo().nativeLibraryDir, "libazahar.so");
        File sys = new File(getFilesDir(), "system"); sys.mkdirs();
        File save = new File(getFilesDir(), "saves"); save.mkdirs();
        int w = profile == 2 ? 800 : 400;
        int hh = profile == 2 ? 960 : 480;
        boolean ok = Native.start(h.getSurface(), core.getAbsolutePath(), romPath,
            sys.getAbsolutePath(), save.getAbsolutePath(), w, hh, profile);
        if (!ok) { started = false; status.setText("No se pudo iniciar el núcleo."); return; }
        pausedFlag = false;
        playStartMs = System.currentTimeMillis();
        startAudio();
        new Thread(() -> {
            for (int i = 0; i < 300; i++) {
                int s = Native.status();
                if (s == 1) { runOnUiThread(() -> status.setVisibility(View.GONE)); return; }
                if (s == -1) {
                    runOnUiThread(() -> status.setText("El juego no cargó. Azahar necesita .3ds/.cci/.cxi/.app/.zcci/.zcxi desencriptado o homebrew .3dsx/.z3dsx; .cia y encriptados no cargan."));
                    return;
                }
                try { Thread.sleep(100); } catch (InterruptedException ignored) {}
            }
        }).start();
    }
    public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {}
    // Android destruye la Surface al ir a inicio/recientes: solo se desacopla
    // la ventana, el juego NO se reinicia; al volver se acopla la nueva.
    public void surfaceDestroyed(SurfaceHolder h) { if (started) Native.detachSurface(); }

    void startAudio() {
        audioRun = true;
        audioThread = new Thread(() -> {
            int rate = 44100;
            for (int i = 0; i < 50 && Native.status() == 0 && audioRun; i++)
                try { Thread.sleep(100); } catch (InterruptedException ignored) {}
            if (!audioRun) return;
            if (Native.sampleRate() > 8000) rate = Native.sampleRate();
            int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) min = 8192;
            AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, rate,
                AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(min, 8192), AudioTrack.MODE_STREAM);
            audioTrack = track;
            try {
                if (!pausedFlag) track.play();
                short[] buf = new short[2048];
                while (audioRun) {
                    if (pausedFlag) {
                        try { Thread.sleep(30); } catch (InterruptedException ignored) {}
                        continue;
                    }
                    int n = Native.drainAudio(buf);
                    if (n > 0) track.write(buf, 0, n);
                    else try { Thread.sleep(8); } catch (InterruptedException ignored) {}
                }
            } catch (Exception ignored) {
            } finally {
                try { track.pause(); track.flush(); } catch (Exception ignored) {}
                try { track.stop(); } catch (Exception ignored) {}
                track.release();
                if (audioTrack == track) audioTrack = null;
            }
        });
        audioThread.start();
    }
    synchronized void stopAll() {
        if (playStartMs > 0) setPausedAll(true);
        if (!started && !audioRun) return;
        started = false;
        audioRun = false;
        clearInputs();
        // Primero se apaga y se espera el hilo de audio; despues el nucleo.
        // Asi drainAudio nunca corre contra un nucleo ya detenido.
        Thread t = audioThread; audioThread = null;
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
            try { t.join(1500); } catch (InterruptedException ignored) {}
        }
        Native.stop();
    }
    void setPausedAll(boolean paused) {
        if (paused && playStartMs > 0) {
            long secs = (System.currentTimeMillis() - playStartMs) / 1000;
            playStartMs = 0;
            if (secs > 0 && gameFile != null) {
                SharedPreferences prefs = getSharedPreferences("orange-3ds", MODE_PRIVATE);
                prefs.edit().putLong("time_" + gameFile,
                    prefs.getLong("time_" + gameFile, 0) + secs).apply();
            }
        } else if (!paused && started && playStartMs == 0) {
            playStartMs = System.currentTimeMillis();
        }
        pausedFlag = paused;
        if (paused) {
            clearInputs();
            Native.clearAudio();
            AudioTrack t = audioTrack;
            if (t != null) try { t.pause(); t.flush(); } catch (Exception ignored) {}
        }
        if (started) Native.setPaused(paused);
        if (!paused) {
            AudioTrack t = audioTrack;
            if (t != null && audioRun) try { t.play(); } catch (Exception ignored) {}
        }
    }
    void clearInputs() {
        for (int i = 0; i < 16; i++) Native.setButton(i, false);
        Native.setAnalog(0, 0);
        Native.setAnalogRight(0, 0);
        Native.setPointer(0, 0, false);
        touchPointerId = -1;
        for (Button b : padButtons) { b.setAlpha(1f); b.setTag(null); }
        for (StickView s : sticks) s.resetStick();
    }
    @Override protected void onPause() { super.onPause(); lifecyclePaused = true; if (started) setPausedAll(true); }
    @Override protected void onResume() { super.onResume(); lifecyclePaused = false;
        if (started && !menuOpen && !editMode) setPausedAll(false); hideBars(); }
    @Override protected void onDestroy() { stopAll(); super.onDestroy(); }

    // ---------- controles ----------
    View controls() {
        FrameLayout c = new FrameLayout(this);
        controlsRoot = c;
        padButtons.clear(); sticks.clear(); controlGroups.clear(); padById.clear();
        boolean landscape = getResources().getDisplayMetrics().widthPixels
            > getResources().getDisplayMetrics().heightPixels;
        // Insets: controles fuera de la barra de navegacion/recorte.
        c.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        StickView stick = new StickView(this, false);
        sticks.add(stick);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(dp(150), dp(150));
        sp.gravity = Gravity.BOTTOM | Gravity.LEFT;
        sp.setMargins(dp(16), 0, 0, dp(landscape ? 14 : 86));
        c.addView(stick, sp); controlGroups.put("circle", stick);
        StickView cstick = new StickView(this, true);
        sticks.add(cstick);
        FrameLayout.LayoutParams csp = new FrameLayout.LayoutParams(dp(104), dp(104));
        if (landscape) { csp.gravity = Gravity.TOP | Gravity.RIGHT; csp.setMargins(0, dp(64), dp(18), 0); }
        else { csp.gravity = Gravity.BOTTOM | Gravity.RIGHT; csp.setMargins(0, 0, dp(18), dp(252)); }
        c.addView(cstick, csp); controlGroups.put("cstick", cstick);
        LinearLayout dpad = new LinearLayout(this); dpad.setOrientation(LinearLayout.VERTICAL);
        dpad.setGravity(Gravity.CENTER);
        dpad.addView(btn("▲", Native.UP, 50));
        LinearLayout mid = new LinearLayout(this);
        mid.addView(btn("◀", Native.LEFT, 50)); mid.addView(btn("▶", Native.RIGHT, 50));
        dpad.addView(mid);
        dpad.addView(btn("▼", Native.DOWN, 50));
        FrameLayout.LayoutParams dpLp = new FrameLayout.LayoutParams(-2, -2);
        if (landscape) { dpLp.gravity = Gravity.TOP | Gravity.LEFT; dpLp.setMargins(dp(22), dp(64), 0, 0); }
        else { dpLp.gravity = Gravity.BOTTOM | Gravity.LEFT; dpLp.setMargins(dp(22), 0, 0, dp(252)); }
        c.addView(dpad, dpLp); controlGroups.put("dpad", dpad);
        LinearLayout shoulders = new LinearLayout(this);
        shoulders.addView(btn("L", Native.L, 58));
        shoulders.addView(btn("ZL", Native.L2, 58));
        shoulders.addView(btn("ZR", Native.R2, 58));
        shoulders.addView(btn("R", Native.R, 58));
        FrameLayout.LayoutParams shLp = new FrameLayout.LayoutParams(-2, -2);
        shLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL; shLp.setMargins(0, dp(10), 0, 0);
        c.addView(shoulders, shLp); controlGroups.put("shoulders", shoulders);
        FrameLayout ab = new FrameLayout(this);
        addBtn(ab, "X", Native.X, 64, 64, 0, 0xCC3A6FD9);
        addBtn(ab, "Y", Native.Y, 64, 0, 64, 0xCC2E9E4F);
        addBtn(ab, "A", Native.A, 64, 128, 64, 0xCCD94F3A);
        addBtn(ab, "B", Native.B, 64, 64, 128, 0xCCF2C230);
        FrameLayout.LayoutParams abLp = new FrameLayout.LayoutParams(dp(192), dp(192));
        abLp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        abLp.setMargins(0, 0, dp(14), dp(landscape ? 14 : 64));
        c.addView(ab, abLp); controlGroups.put("abxy", ab);
        LinearLayout bottom = new LinearLayout(this);
        bottom.addView(btn("SELECT", Native.SELECT, 70));
        bottom.addView(btn("START", Native.START, 70));
        Button menu = new Button(this); menu.setText("☰ Menú"); menu.setTextColor(0xFFFFF3E6);
        menu.setBackground(pill(0xAA2A1507)); menu.setOnClickListener(v -> menu());
        bottom.addView(menu);
        FrameLayout.LayoutParams btLp = new FrameLayout.LayoutParams(-2, -2);
        btLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; btLp.setMargins(0, 0, 0, dp(12));
        c.addView(bottom, btLp); controlGroups.put("bottom", bottom);
        loadControlLayout();
        return c;
    }
    void addBtn(FrameLayout box, String t, int id, int size, int x, int y, int color) {
        View v = btn(t, id, size); v.setBackground(circle(color));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(size), dp(size));
        lp.setMargins(dp(x), dp(y), 0, 0);
        box.addView(v, lp);
    }
    Button btn(String t, int id, int size) {
        Button b = new Button(this); b.setText(t); b.setTextColor(0xFFFFF3E6); b.setAllCaps(false);
        b.setBackground(circle(0x993A1D08));
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        padButtons.add(b); padById.put(id, b);
        // Multitactil real: cada dedo se cuenta por su pointerId, incluidos
        // ACTION_POINTER_DOWN/UP; el boton solo se suelta sin dedos encima.
        b.setOnTouchListener((v, e) -> {
            if (editMode) {
                if (hideMode) {
                    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) toggleHiddenButton(id);
                    return true;
                }
                View g = v;
                while (g != null && !controlGroups.containsValue(g)) g = (View) g.getParent();
                return dragGroup(g != null ? g : v, e);
            }
            @SuppressWarnings("unchecked")
            Set<Integer> ids = (Set<Integer>) v.getTag();
            if (ids == null) { ids = new HashSet<>(); v.setTag(ids); }
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                ids.add(e.getPointerId(e.getActionIndex()));
                Native.setButton(id, true); v.setAlpha(0.65f);
            } else if (action == MotionEvent.ACTION_MOVE) {
                int i = e.findPointerIndex(e.getPointerId(e.getActionIndex()));
                if (i >= 0) {
                    boolean inside = e.getX(i) >= -dp(14) && e.getY(i) >= -dp(14)
                        && e.getX(i) <= v.getWidth() + dp(14) && e.getY(i) <= v.getHeight() + dp(14);
                    if (inside) ids.add(e.getPointerId(e.getActionIndex()));
                    else ids.remove(e.getPointerId(e.getActionIndex()));
                    Native.setButton(id, !ids.isEmpty()); v.setAlpha(ids.isEmpty() ? 1f : 0.65f);
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
                ids.remove(e.getPointerId(e.getActionIndex()));
                if (ids.isEmpty()) { Native.setButton(id, false); v.setAlpha(1f); }
            } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_OUTSIDE) {
                ids.clear(); Native.setButton(id, false); v.setAlpha(1f);
            }
            return true;
        });
        return b;
    }
    GradientDrawable circle(int color) {
        GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(color);
        g.setStroke(dp(2), 0x66FFB25E); return g;
    }
    GradientDrawable pill(int color) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(20));
        g.setStroke(dp(1), 0x66FFB25E); return g;
    }
    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    class StickView extends View {
        float cx, cy, kx, ky; boolean active = false; final boolean right;
        int pointerId = -1;
        StickView(Context ctx, boolean right) { super(ctx); this.right = right; }
        // Pomo proporcional: el C-Stick (104dp) pasa de ~18dp de recorrido
        // util a ~32dp; el Circle Pad (150dp) a ~45dp.
        int knobDp() { return right ? 18 : 26; }
        void resetStick() {
            pointerId = -1; active = false; kx = cx; ky = cy;
            if (right) Native.setAnalogRight(0, 0); else Native.setAnalog(0, 0);
            invalidate();
        }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            cx = w / 2f; cy = h / 2f; if (!active) { kx = cx; ky = cy; }
        }
        @Override protected void onDraw(Canvas canvas) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0x663A1D08); canvas.drawCircle(cx, cy, cx - dp(4), p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(0x66FFB25E);
            canvas.drawCircle(cx, cy, cx - dp(4), p);
            p.setStyle(Paint.Style.FILL); p.setColor(0xCCFF7A00);
            canvas.drawCircle(kx, ky, dp(knobDp()), p);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (editMode && hideMode) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN)
                    toggleHiddenGroup(right ? "cstick" : "circle");
                return true;
            }
            if (editMode) return dragGroup(this, e);
            float r = Math.max(dp(10), cx - dp(knobDp()) - dp(2));
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                if (pointerId != -1) return true;
                pointerId = e.getPointerId(e.getActionIndex());
            }
            if (action == MotionEvent.ACTION_CANCEL) { resetStick(); return true; }
            int idx = pointerId == -1 ? -1 : e.findPointerIndex(pointerId);
            if (idx < 0) return true;
            if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
                    && e.getPointerId(e.getActionIndex()) == pointerId) {
                resetStick(); return true;
            }
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN
                    || action == MotionEvent.ACTION_MOVE) {
                float dx = e.getX(idx) - cx, dy = e.getY(idx) - cy;
                float len = (float) Math.hypot(dx, dy);
                if (len > r) { dx *= r / len; dy *= r / len; }
                kx = cx + dx; ky = cy + dy; active = true;
                int ax = clamp16(dx / r * 32767), ay = clamp16(dy / r * 32767);
                if (right) Native.setAnalogRight(ax, ay); else Native.setAnalog(ax, ay);
                invalidate();
            }
            return true;
        }
    }

    // ---------- menu ----------
    void showOnce(AlertDialog d) {
        dialogOpen = true;
        d.setOnDismissListener(x -> dialogOpen = false);
        d.show();
    }
    void menu() {
        if (menuOpen || dialogOpen || editMode) return; // doble toque no apila menus
        menuOpen = true; setPausedAll(true);
        showOnce(new AlertDialog.Builder(this).setTitle("🍊 " + gameName)
            .setItems(new CharSequence[]{
                "↺ Reiniciar juego", "💾 Guardar estado", "📂 Cargar estado",
                "📸 Captura PNG", "🎛 Mover/ocultar controles (este juego)",
                "▶ Seguir jugando", "🚪 Salir"}, (d, w) -> {
                if (w == 0) confirmRestart();
                else if (w == 1) stateSlots(true);
                else if (w == 2) stateSlots(false);
                else if (w == 3) capturePng();
                else if (w == 4) enterEditMode();
                else if (w == 5) { menuOpen = false; setPausedAll(false); }
                else finish();
            })
            .setOnCancelListener(d -> { menuOpen = false; setPausedAll(false); })
            .create());
    }
    void confirmRestart() {
        if (!started) {
            menuOpen = false;
            Toast.makeText(this, "El juego todavía no arranca; no hay nada que reiniciar.", Toast.LENGTH_LONG).show();
            return;
        }
        showOnce(new AlertDialog.Builder(this).setTitle("↺ Reiniciar juego")
            .setMessage("El juego vuelve a arrancar. Se conserva tu partida guardada y tus estados; el progreso no guardado se pierde.")
            .setPositiveButton("Reiniciar", (d, w) -> { Native.reset(); menuOpen = false; setPausedAll(false); })
            .setNegativeButton("Cancelar", (d, w) -> { menuOpen = false; setPausedAll(false); })
            .setOnCancelListener(d -> { menuOpen = false; setPausedAll(false); })
            .create());
    }
    File stateFile(int slot) {
        File dir = new File(getFilesDir(), "states"); dir.mkdirs();
        String base = new File(romPath).getName().replaceAll("[^A-Za-z0-9._-]", "_");
        return new File(dir, base + "." + slot + ".state");
    }
    void stateSlots(boolean save) {
        CharSequence[] items = new CharSequence[10];
        for (int i = 0; i < 10; i++) {
            File f = stateFile(i + 1);
            items[i] = "Estado " + (i + 1) + (f.exists()
                ? " · " + java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(f.lastModified()))
                : " · vacío");
        }
        showOnce(new AlertDialog.Builder(this).setTitle(save ? "💾 Guardar estado" : "📂 Cargar estado")
            .setItems(items, (d, w) -> {
                menuOpen = false; setPausedAll(false);
                if (save) saveState(w + 1); else loadState(w + 1);
            })
            .setOnCancelListener(d -> { menuOpen = false; setPausedAll(false); })
            .create());
    }
    void saveState(int slot) {
        new Thread(() -> {
            byte[] data = Native.serialize();
            boolean ok = false;
            if (data != null && data.length > 0) {
                File dest = stateFile(slot);
                File tmp = new File(dest.getParentFile(), dest.getName() + ".part");
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    out.write(data); out.flush(); out.getFD().sync();
                    ok = tmp.renameTo(dest);
                } catch (IOException ignored) {}
                if (!ok) tmp.delete();
            }
            final boolean okF = ok;
            runOnUiThread(() -> Toast.makeText(this,
                okF ? "Estado " + slot + " guardado" : "No se pudo guardar el estado", Toast.LENGTH_SHORT).show());
        }).start();
    }
    void loadState(int slot) {
        File f = stateFile(slot);
        if (!f.exists() || f.length() == 0) { Toast.makeText(this, "Estado " + slot + " vacío", Toast.LENGTH_SHORT).show(); return; }
        new Thread(() -> {
            boolean ok = false;
            try {
                long len = f.length();
                if (len > 0 && len <= 256L * 1024 * 1024) {
                    byte[] data = new byte[(int) len];
                    int off = 0;
                    try (FileInputStream in = new FileInputStream(f)) {
                        int n;
                        while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) off += n;
                    }
                    // Native.unserialize espera el veredicto real de Azahar:
                    // si el nucleo rechaza el estado, aqui llega false.
                    if (off == data.length) ok = Native.unserialize(data);
                }
            } catch (IOException ignored) {}
            final boolean okF = ok;
            runOnUiThread(() -> Toast.makeText(this,
                okF ? "Estado " + slot + " cargado" : "Azahar rechazó el estado " + slot + " (corrupto o de otra versión)", Toast.LENGTH_LONG).show());
        }).start();
    }
    // ---------- captura PNG ----------
    void capturePng() {
        menuOpen = false; setPausedAll(false);
        new Thread(() -> {
            try { Thread.sleep(250); } catch (InterruptedException ignored) {}
            byte[] rgba = Native.captureFrame();
            int w = Native.captureWidth(), h = Native.captureHeight();
            boolean ok = false;
            if (rgba != null && w > 0 && h > 0 && rgba.length >= w * h * 4) {
                int[] pixels = new int[w * h];
                for (int i = 0; i < w * h; i++) {
                    int r = rgba[i * 4] & 0xFF, g = rgba[i * 4 + 1] & 0xFF, b = rgba[i * 4 + 2] & 0xFF;
                    pixels[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
                }
                Bitmap bm = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
                String name = "Orange3DS-" + gameName.replaceAll("[^A-Za-z0-9._-]", "_")
                    + "-" + System.currentTimeMillis() + ".png";
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Orange 3DS");
                Uri uri = getContentResolver().insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) {
                    try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
                        ok = out != null && bm.compress(Bitmap.CompressFormat.PNG, 100, out);
                    } catch (Exception ignored) {}
                }
            }
            final boolean okF = ok;
            if (okF) {
                SharedPreferences prefs = getSharedPreferences("orange-3ds", MODE_PRIVATE);
                prefs.edit().putInt("captures_total", prefs.getInt("captures_total", 0) + 1).apply();
            }
            runOnUiThread(() -> Toast.makeText(this,
                okF ? "📸 Captura guardada en Pictures/Orange 3DS" : "No se pudo capturar",
                Toast.LENGTH_LONG).show());
        }).start();
    }

    // ---------- controles movibles por juego ----------
    String ctrlKey(String group, String what) { return "ctrl_" + gameFile + "_" + group + "_" + what; }
    void loadControlLayout() {
        SharedPreferences prefs = getSharedPreferences("orange-3ds", MODE_PRIVATE);
        float density = getResources().getDisplayMetrics().density;
        for (java.util.Map.Entry<String, View> e : controlGroups.entrySet()) {
            View v = e.getValue();
            v.setTranslationX(prefs.getFloat(ctrlKey(e.getKey(), "x"), 0) * density);
            v.setTranslationY(prefs.getFloat(ctrlKey(e.getKey(), "y"), 0) * density);
            float scale = prefs.getFloat(ctrlKey(e.getKey(), "s"), 1f);
            v.setScaleX(scale); v.setScaleY(scale);
            boolean groupHidden = prefs.getBoolean(ctrlKey(e.getKey(), "hidden"), false)
                && !e.getKey().equals("bottom"); // el menu nunca se oculta
            v.setVisibility(groupHidden && !editMode ? View.GONE : View.VISIBLE);
            if (groupHidden && editMode) v.setAlpha(0.3f);
        }
        for (java.util.Map.Entry<Integer, Button> e : padById.entrySet()) {
            boolean hidden = prefs.getBoolean("hidebtn_" + gameFile + "_" + e.getKey(), false);
            e.getValue().setVisibility(hidden && !editMode ? View.GONE : View.VISIBLE);
            if (hidden && editMode) e.getValue().setAlpha(0.3f);
        }
    }
    void toggleHiddenButton(int id) {
        SharedPreferences prefs = getSharedPreferences("orange-3ds", MODE_PRIVATE);
        String key = "hidebtn_" + gameFile + "_" + id;
        boolean now = !prefs.getBoolean(key, false);
        prefs.edit().putBoolean(key, now).apply();
        Button b = padById.get(id);
        if (b != null) b.setAlpha(now ? 0.3f : 1f);
        Toast.makeText(this, now ? "Botón oculto al jugar (aquí se ve tenue; toca otra vez para mostrarlo)"
            : "Botón visible otra vez", Toast.LENGTH_SHORT).show();
    }
    void toggleHiddenGroup(String group) {
        if (group.equals("bottom")) {
            Toast.makeText(this, "El menú nunca se oculta", Toast.LENGTH_SHORT).show();
            return;
        }
        SharedPreferences prefs = getSharedPreferences("orange-3ds", MODE_PRIVATE);
        String key = ctrlKey(group, "hidden");
        boolean now = !prefs.getBoolean(key, false);
        prefs.edit().putBoolean(key, now).apply();
        View v = controlGroups.get(group);
        if (v != null) v.setAlpha(now ? 0.3f : 1f);
        Toast.makeText(this, now ? "Control oculto al jugar (toca otra vez para mostrarlo)"
            : "Control visible otra vez", Toast.LENGTH_SHORT).show();
    }
    void saveControlLayout() {
        SharedPreferences.Editor ed = getSharedPreferences("orange-3ds", MODE_PRIVATE).edit();
        float density = getResources().getDisplayMetrics().density;
        for (java.util.Map.Entry<String, View> e : controlGroups.entrySet()) {
            View v = e.getValue();
            ed.putFloat(ctrlKey(e.getKey(), "x"), v.getTranslationX() / density);
            ed.putFloat(ctrlKey(e.getKey(), "y"), v.getTranslationY() / density);
            ed.putFloat(ctrlKey(e.getKey(), "s"), v.getScaleX());
        }
        ed.apply();
    }
    float dragLastX, dragLastY;
    boolean dragGroup(View v, MotionEvent e) {
        selectGroup(v);
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            dragLastX = e.getRawX(); dragLastY = e.getRawY();
        } else if (action == MotionEvent.ACTION_MOVE) {
            v.setTranslationX(v.getTranslationX() + e.getRawX() - dragLastX);
            v.setTranslationY(v.getTranslationY() + e.getRawY() - dragLastY);
            dragLastX = e.getRawX(); dragLastY = e.getRawY();
        }
        return true;
    }
    void selectGroup(View v) {
        selectedGroup = v;
        for (View g : controlGroups.values()) g.setAlpha(g == v ? 1f : 0.55f);
    }
    void setChildrenEnabled(View v, boolean enabled) {
        v.setEnabled(enabled);
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) setChildrenEnabled(vg.getChildAt(i), enabled);
        }
    }
    void enterEditMode() {
        editMode = true; hideMode = false;
        clearInputs();
        for (View g : controlGroups.values()) {
            g.setVisibility(View.VISIBLE); // los ocultos se ven tenues para poder volver
            if (!(g instanceof StickView)) {
                g.setClickable(true);
                g.setOnTouchListener((v, e) -> {
                    if (hideMode) {
                        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                            for (java.util.Map.Entry<String, View> en : controlGroups.entrySet())
                                if (en.getValue() == v) toggleHiddenGroup(en.getKey());
                        }
                        return true;
                    }
                    return dragGroup(v, e);
                });
            }
        }
        for (Button b : padButtons) b.setVisibility(View.VISIBLE);
        loadControlLayout();
        editBar = new FrameLayout(this);
        LinearLayout bar = new LinearLayout(this);
        bar.setBackground(pill(0xE62A1507));
        bar.setPadding(dp(10), dp(8), dp(10), dp(8));
        TextView hint = new TextView(this);
        hint.setText("Arrastra un grupo · tamaño:");
        hint.setTextColor(0xFFFFF3E6);
        bar.addView(hint);
        bar.addView(editBtn("−", v -> scaleSelected(-0.1f)));
        bar.addView(editBtn("+", v -> scaleSelected(0.1f)));
        Button hideBtn = editBtn("🙈 Ocultar", v -> {});
        hideBtn.setOnClickListener(v -> {
            hideMode = !hideMode;
            hideBtn.setText(hideMode ? "👁 Mostrar" : "🙈 Ocultar");
            Toast.makeText(this, hideMode
                ? "Toca cada botón o palanca que quieras ocultar (el menú nunca se oculta)"
                : "Modo mover otra vez", Toast.LENGTH_LONG).show();
        });
        bar.addView(hideBtn);
        bar.addView(editBtn("Guardar", v -> exitEditMode(true)));
        bar.addView(editBtn("Restablecer", v -> {
            for (View g : controlGroups.values()) {
                g.setTranslationX(0); g.setTranslationY(0); g.setScaleX(1f); g.setScaleY(1f);
                g.setAlpha(1f);
            }
            SharedPreferences.Editor ed = getSharedPreferences("orange-3ds", MODE_PRIVATE).edit();
            for (String group : controlGroups.keySet()) ed.remove(ctrlKey(group, "hidden"));
            for (Integer id : padById.keySet()) ed.remove("hidebtn_" + gameFile + "_" + id);
            ed.apply();
            for (Button b : padButtons) { b.setVisibility(View.VISIBLE); b.setAlpha(1f); }
        }));
        bar.addView(editBtn("Salir", v -> exitEditMode(false)));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL; lp.setMargins(0, dp(64), 0, 0);
        editBar.addView(bar, lp);
        controlsRoot.addView(editBar, new FrameLayout.LayoutParams(-1, -1));
        Toast.makeText(this, "Arrastra los grupos · 🙈 Ocultar y toca botón por botón (el menú nunca se oculta)",
            Toast.LENGTH_LONG).show();
    }
    Button editBtn(String t, View.OnClickListener l) {
        Button b = new Button(this); b.setText(t); b.setTextColor(0xFFFFF3E6); b.setAllCaps(false);
        b.setBackground(pill(0xAA7A3A00)); b.setOnClickListener(l);
        return b;
    }
    void scaleSelected(float delta) {
        if (selectedGroup == null) {
            Toast.makeText(this, "Primero toca un grupo de controles", Toast.LENGTH_SHORT).show();
            return;
        }
        float s = Math.max(0.7f, Math.min(1.4f, selectedGroup.getScaleX() + delta));
        selectedGroup.setScaleX(s); selectedGroup.setScaleY(s);
    }
    void exitEditMode(boolean save) {
        editMode = false; hideMode = false;
        if (save) saveControlLayout();
        loadControlLayout(); // reaplica posiciones (o las guardadas) y ocultos
        for (View g : controlGroups.values()) {
            if (g.getVisibility() == View.VISIBLE) g.setAlpha(1f);
            if (!(g instanceof StickView)) g.setOnTouchListener(null);
        }
        for (Button b : padButtons) if (b.getVisibility() == View.VISIBLE) b.setAlpha(1f);
        selectedGroup = null;
        if (editBar != null) { controlsRoot.removeView(editBar); editBar = null; }
        menuOpen = false; setPausedAll(false);
        Toast.makeText(this, save ? "Controles guardados para este juego" : "Sin cambios",
            Toast.LENGTH_SHORT).show();
    }

    @Override public void onBackPressed() { if (editMode) exitEditMode(false); else menu(); }
}
