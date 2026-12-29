package com.zakponeck.orange3ds;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;

public class MainActivity extends Activity {
    // Temas: fondo, barra, tarjeta, texto, atenuado, buscador
    static final int[][] THEMES = {
        {0xFF160B04, 0xFF1E0E04, 0xFF2A1507, 0xFFFFF3E6, 0xFFD8C3B0, 0xFF241106}, // Orange oscuro
        {0xFF0A0A0A, 0xFF141414, 0xFF1E1E1E, 0xFFF5F5F5, 0xFFBDBDBD, 0xFF1A1A1A}, // Negro
        {0xFF071426, 0xFF0B1E38, 0xFF12294A, 0xFFEAF3FF, 0xFFA9C4E4, 0xFF0E2242}, // Azul noche
        {0xFFFFF4E5, 0xFFFFE3C2, 0xFFFFFFFF, 0xFF2A1507, 0xFF7A5A3E, 0xFFFFFFFF}, // Crema claro
    };
    static final String[] THEME_NAMES = {"🍊 Orange oscuro", "⬛ Negro", "🌌 Azul noche", "🍦 Crema claro"};
    static final String[] PROFILE_NAMES = {
        "🔋 C75 recomendado · 1x, 3DS original (menos calor)",
        "⚖️ Equilibrado · 1x, New 3DS",
        "✨ Nitidez · 2x, New 3DS (más calor)"};
    int DARK, BAR, CARD, TEXT, MUTED, SEARCH_BG;
    LinearLayout listBox;
    EditText search;
    String filter = "todos";
    SharedPreferences prefs;
    File coverTarget;
    final Handler searchHandler = new Handler(Looper.getMainLooper());
    final Runnable searchRefresh = this::refresh;
    // Caché de portadas acotada (48) con miniaturas muestreadas: antes cada
    // refresh decodificaba la portada a tamaño completo, en cada tecla.
    final Map<String, Bitmap> coverCache = new LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) { return size() > 48; }
    };
    Bitmap coverBitmap(File f) {
        File cf = coverFile(f);
        if (!cf.exists()) return null;
        String key = cf.getAbsolutePath() + ":" + cf.lastModified() + ":" + cf.length();
        Bitmap cached = coverCache.get(key);
        if (cached != null) return cached;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(cf.getAbsolutePath(), o);
            o.inJustDecodeBounds = false;
            o.inSampleSize = 1;
            while (o.outWidth / (o.inSampleSize * 2) >= 160 && o.outHeight / (o.inSampleSize * 2) >= 160)
                o.inSampleSize *= 2;
            Bitmap b = BitmapFactory.decodeFile(cf.getAbsolutePath(), o);
            if (b != null) coverCache.put(key, b);
            return b;
        } catch (Exception e) { return null; }
    }
    // Búsqueda sin acentos: "pokemon" encuentra "Pokémon" y al revés.
    static String fold(String s) {
        return java.text.Normalizer.normalize(s.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "");
    }
    boolean dialogOpen = false, launching = false, pickerOpen = false;
    long dialogShownAt = 0;
    // Guarda anti doble apertura: bloquea el segundo toque rapido que abre
    // dos dialogos; un subdialogo pedido desde un item (segundos despues,
    // con el anterior cerrandose) si pasa.
    boolean tryDialog() {
        if (isFinishing()) return false;
        if (dialogOpen && System.currentTimeMillis() - dialogShownAt < 700) return false;
        dialogOpen = true; return true;
    }
    void showOnce(AlertDialog d) {
        // Un resultado tardío (red/importar) ya no abre diálogo sobre una
        // pantalla cerrada: eso cerraba la app con BadTokenException.
        if (isFinishing() || isDestroyed()) return;
        dialogOpen = true; dialogShownAt = System.currentTimeMillis();
        d.setOnDismissListener(x -> dialogOpen = false);
        d.show();
    }

    File gamesDir() { File d = new File(getFilesDir(), "games"); d.mkdirs(); return d; }
    File coversDir() { File d = new File(getFilesDir(), "covers"); d.mkdirs(); return d; }
    File coverFile(File game) {
        return new File(coversDir(), game.getName().replaceAll("[^A-Za-z0-9._-]", "_") + ".jpg");
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("orange-3ds", MODE_PRIVATE);
        int[] t = THEMES[Math.max(0, Math.min(THEMES.length - 1, prefs.getInt("theme", 0)))];
        DARK = t[0]; BAR = t[1]; CARD = t[2]; TEXT = t[3]; MUTED = t[4]; SEARCH_BG = t[5];
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(DARK);
        root.addView(sidebar());
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(dp(18), dp(16), dp(18), dp(16));
        TextView title = tv("🍊 Orange 3DS", 30, TEXT, true);
        TextView sub = tv("Nintendo 3DS · núcleo Azahar/Citra · tus juegos desencriptados, sin ROMs incluidos", 14, MUTED, false);
        search = new EditText(this);
        search.setHint("Buscar juego…"); search.setTextColor(TEXT); search.setHintTextColor(MUTED);
        search.setBackground(round(SEARCH_BG, 14)); search.setPadding(dp(14), dp(10), dp(14), dp(10));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            // Con espera: reconstruir toda la lista en cada tecla trababa la
            // búsqueda con bibliotecas grandes.
            public void onTextChanged(CharSequence s, int a, int c, int d) {
                searchHandler.removeCallbacks(searchRefresh);
                searchHandler.postDelayed(searchRefresh, 220);
            }
            public void afterTextChanged(Editable s) {}
        });
        ScrollView scroll = new ScrollView(this);
        listBox = new LinearLayout(this); listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);
        main.addView(title); main.addView(sub);
        main.addView(search, lp(-1, -2, 0, 14, 0, 12));
        main.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(main, new LinearLayout.LayoutParams(0, -1, 1f));
        // Insets: con target 35 la app va borde a borde; sin esto el titulo
        // y la barra lateral quedan bajo la barra de estado/navegacion.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        setContentView(root);
        File[] stale = gamesDir().listFiles((d, n) -> n.contains(".part-"));
        if (stale != null) for (File f : stale) f.delete();
        refresh();
    }
    @Override protected void onResume() {
        super.onResume(); launching = false; pickerOpen = false;
        if (listBox != null) refresh();
    }
    @Override protected void onDestroy() { searchHandler.removeCallbacks(searchRefresh); coverCache.clear(); super.onDestroy(); }

    View sidebar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(BAR);
        bar.setPadding(dp(10), dp(16), dp(10), dp(16));
        bar.addView(tv("🍊", 30, TEXT, true));
        bar.addView(sideBtn("🎮 Juegos", v -> { filter = "todos"; refresh(); }));
        bar.addView(sideBtn("⭐ Favoritos", v -> { filter = "fav"; refresh(); }));
        bar.addView(sideBtn("🕘 Recientes", v -> { filter = "rec"; refresh(); }));
        bar.addView(sideBtn("➕ Importar", v -> pickGames()));
        bar.addView(sideBtn("📊 Estadísticas", v -> stats()));
        bar.addView(sideBtn("💾 Respaldo", v -> backupMenu()));
        bar.addView(sideBtn("⚙️ Ajustes", v -> settings()));
        bar.addView(sideBtn("ℹ️ Créditos", v -> credits()));
        ScrollView sv = new ScrollView(this);
        sv.addView(bar);
        sv.setLayoutParams(new LinearLayout.LayoutParams(dp(140), -1));
        return sv;
    }
    Button sideBtn(String t, View.OnClickListener l) {
        Button b = new Button(this); b.setText(t); b.setTextColor(TEXT); b.setAllCaps(false);
        b.setTextSize(14); b.setSingleLine(true);
        b.setBackground(round(CARD, 12)); b.setOnClickListener(l);
        b.setLayoutParams(lp(-1, -2, 0, 10, 0, 0));
        return b;
    }

    void refresh() {
        if (listBox == null) return;
        listBox.removeAllViews();
        File[] files = gamesDir().listFiles();
        List<File> games = new ArrayList<>();
        if (files != null) for (File f : files) if (isRom(f.getName())) games.add(f);
        String q = search == null ? "" : fold(search.getText().toString().trim());
        Set<String> favs = prefs.getStringSet("favs", new HashSet<>());
        games.removeIf(f -> !q.isEmpty()
            && !fold(pretty(f)).contains(q)
            && !fold(f.getName()).contains(q));
        if (filter.equals("fav")) games.removeIf(f -> !favs.contains(f.getName()));
        if (filter.equals("rec")) games.removeIf(f -> prefs.getLong("played_" + f.getName(), 0) == 0);
        games.sort((a, b2) -> filter.equals("rec")
            ? Long.compare(prefs.getLong("played_" + b2.getName(), 0), prefs.getLong("played_" + a.getName(), 0))
            : pretty(a).compareToIgnoreCase(pretty(b2)));
        String last = prefs.getString("last", null);
        boolean continueShown = false;
        if (last != null && filter.equals("todos") && q.isEmpty()) {
            File lf = new File(gamesDir(), last);
            if (lf.exists() && isRom(lf.getName())) {
                listBox.addView(card(lf, true));
                continueShown = true;
                games.removeIf(f -> f.getName().equals(last));
            }
        }
        if (games.isEmpty() && !continueShown) {
            String msg;
            if (!q.isEmpty()) msg = "Sin resultados para «" + search.getText().toString().trim() + "».\n\nPrueba con otro nombre o borra la búsqueda.";
            else if (filter.equals("fav")) msg = "Todavía no tienes favoritos.\n\nToca ☆ en un juego para marcarlo.";
            else if (filter.equals("rec")) msg = "Todavía no has jugado nada.\n\nAquí aparecerán tus juegos recientes.";
            else msg = "Todavía no hay juegos.\n\nToca ➕ Importar y elige tus archivos .3ds, .cci, .cxi, .app, .zcci, .zcxi o homebrew .3dsx/.z3dsx ya desencriptados.\nOrange 3DS no incluye juegos: cada quien importa los suyos.\n\nMantén presionado un juego para portada y perfil.";
            TextView empty = tv(msg, 16, MUTED, false);
            empty.setPadding(dp(16), dp(24), dp(16), dp(16));
            listBox.addView(empty);
        }
        for (File f : games) listBox.addView(card(f, false));
    }

    View card(File f, boolean cont) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setBackground(round(CARD, 18));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setLayoutParams(lp(-1, -2, 0, 0, 0, 12));
        c.setGravity(Gravity.CENTER_VERTICAL);
        Bitmap bm = coverBitmap(f);
        if (bm != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bm);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(54), dp(64));
            ilp.setMargins(0, 0, dp(12), 0);
            c.addView(iv, ilp);
        } else {
            TextView icon = tv(cont ? "▶️" : "🎴", 30, TEXT, true);
            icon.setPadding(0, 0, dp(12), 0);
            c.addView(icon);
        }
        LinearLayout texts = new LinearLayout(this); texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(tv((cont ? "Continuar · " : "") + pretty(f), 18, TEXT, true));
        long secs = prefs.getLong("time_" + f.getName(), 0);
        texts.addView(tv(String.format(Locale.US, "%.1f MB · %s%s", f.length() / 1048576.0,
            f.getName().substring(f.getName().lastIndexOf('.') + 1).toUpperCase(Locale.ROOT),
            secs > 0 ? " · jugado " + fmtTime(secs) : ""), 13, MUTED, false));
        boolean fav = prefs.getStringSet("favs", new HashSet<>()).contains(f.getName());
        Button star = new Button(this); star.setText(fav ? "⭐" : "☆"); star.setBackgroundColor(0);
        star.setTextColor(TEXT);
        star.setOnClickListener(v -> {
            Set<String> s = new HashSet<>(prefs.getStringSet("favs", new HashSet<>()));
            if (!s.remove(f.getName())) s.add(f.getName());
            prefs.edit().putStringSet("favs", s).apply(); refresh();
        });
        c.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        c.addView(star);
        c.setOnClickListener(v -> play(f));
        c.setOnLongClickListener(v -> { gameOptions(f); return true; });
        return c;
    }
    static String fmtTime(long secs) {
        if (secs < 60) return secs + " s";
        if (secs < 3600) return (secs / 60) + " min";
        return String.format(Locale.US, "%d h %02d min", secs / 3600, (secs % 3600) / 60);
    }

    void gameOptions(File f) {
        if (!tryDialog()) return;
        boolean hasCover = coverFile(f).exists();
        List<String> labels = new ArrayList<>(Arrays.asList("▶ Jugar", "🖼 Portada desde imagen…",
            "🌐 Buscar portada en línea (solo al tocar)"));
        if (hasCover) labels.add("🚫 Quitar portada");
        labels.add("🎛 Perfil de rendimiento de este juego");
        labels.add("🗑 Eliminar de la biblioteca");
        CharSequence[] items = labels.toArray(new CharSequence[0]);
        showOnce(new AlertDialog.Builder(this).setTitle(pretty(f))
            .setItems(items, (d, w) -> {
                String item = labels.get(w);
                if (item.startsWith("▶")) play(f);
                else if (item.startsWith("🖼")) pickCover(f);
                else if (item.startsWith("🌐")) fetchCoverOnline(f);
                else if (item.startsWith("🚫")) { coverFile(f).delete(); refresh(); }
                else if (item.startsWith("🎛")) gameProfile(f);
                else if (!tryDialog()) { /* doble toque: ya hay dialogo */ }
                else showOnce(new AlertDialog.Builder(this).setTitle("¿Eliminar?")
                    .setMessage("Se borra la copia importada de " + pretty(f) + " y su portada. Tus estados se conservan.")
                    .setPositiveButton("Eliminar", (d2, w2) -> {
                        f.delete(); coverFile(f).delete();
                        Set<String> s = new HashSet<>(prefs.getStringSet("favs", new HashSet<>()));
                        s.remove(f.getName());
                        SharedPreferences.Editor ed = prefs.edit().putStringSet("favs", s)
                            .remove("played_" + f.getName());
                        if (f.getName().equals(prefs.getString("last", null))) ed.remove("last");
                        ed.apply();
                        refresh();
                    })
                    .setNegativeButton("Cancelar", null).create());
            }).create());
    }
    void gameProfile(File f) {
        if (!tryDialog()) return;
        String[] opts = {"Usar el perfil general (" + PROFILE_NAMES[prefs.getInt("profile", 0)] + ")",
            PROFILE_NAMES[0], PROFILE_NAMES[1], PROFILE_NAMES[2]};
        int cur = prefs.getInt("profile_" + f.getName(), -1) + 1;
        showOnce(new AlertDialog.Builder(this).setTitle("🎛 Perfil · " + pretty(f))
            .setSingleChoiceItems(opts, cur, (d, w) -> {
                if (w == 0) prefs.edit().remove("profile_" + f.getName()).apply();
                else prefs.edit().putInt("profile_" + f.getName(), w - 1).apply();
                d.dismiss();
                Toast.makeText(this, "Perfil guardado; aplica al abrir el juego", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("Cerrar", null).create());
    }
    int profileFor(File f) {
        int p = prefs.getInt("profile_" + f.getName(), -1);
        return p >= 0 ? p : prefs.getInt("profile", 0);
    }

    void play(File f) {
        if (launching) return; // doble toque en la tarjeta no abre dos veces
        if (!f.exists() || f.length() == 0) {
            Toast.makeText(this, "Ese archivo ya no está o está vacío. Vuelve a importarlo.", Toast.LENGTH_LONG).show();
            refresh(); return;
        }
        launching = true;
        prefs.edit().putString("last", f.getName())
            .putLong("played_" + f.getName(), System.currentTimeMillis())
            .putInt("sessions_" + f.getName(), prefs.getInt("sessions_" + f.getName(), 0) + 1)
            .putInt("sessions_total", prefs.getInt("sessions_total", 0) + 1).apply();
        Intent i = new Intent(this, EmulatorActivity.class);
        i.putExtra("rom", f.getAbsolutePath());
        i.putExtra("name", pretty(f));
        i.putExtra("file", f.getName());
        i.putExtra("profile", profileFor(f));
        startActivity(i);
    }

    // ---------- portadas ----------
    void pickCover(File f) {
        if (pickerOpen) return; pickerOpen = true;
        coverTarget = f;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("image/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i, 8);
    }
    boolean saveCover(File game, InputStream in) {
        try {
            Bitmap bm = BitmapFactory.decodeStream(in);
            if (bm == null) return false;
            int max = 512;
            float scale = Math.min(1f, (float) max / Math.max(bm.getWidth(), bm.getHeight()));
            if (scale < 1f) bm = Bitmap.createScaledBitmap(bm,
                Math.max(1, (int) (bm.getWidth() * scale)),
                Math.max(1, (int) (bm.getHeight() * scale)), true);
            File tmp = new File(coversDir(), "tmp-" + System.nanoTime() + ".jpg");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                if (!bm.compress(Bitmap.CompressFormat.JPEG, 88, out)) { tmp.delete(); return false; }
            }
            File dest = coverFile(game);
            if (dest.exists()) dest.delete();
            boolean ok = tmp.renameTo(dest);
            if (!ok) tmp.delete();
            return ok;
        } catch (Exception e) { return false; }
    }
    void fetchCoverOnline(File f) {
        Toast.makeText(this, "Buscando portada en línea…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            boolean ok = false;
            // Solo al tocar: miniaturas públicas de libretro (Named_Boxarts).
            // El nombre debe parecerse al de No-Intro; si no, no se encuentra.
            String[] names = {pretty(f), f.getName().substring(0, f.getName().lastIndexOf('.'))};
            for (String name : names) {
                if (ok) break;
                try {
                    String enc = URLEncoder.encode(name, "UTF-8").replace("+", "%20");
                    URL url = new URL("https://thumbnails.libretro.com/Nintendo%20-%20Nintendo%203DS/Named_Boxarts/" + enc + ".png");
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(10000); conn.setReadTimeout(15000);
                    conn.setRequestProperty("User-Agent", "Orange3DS");
                    if (conn.getResponseCode() == 200) {
                        try (InputStream in = conn.getInputStream()) { ok = saveCover(f, in); }
                    }
                    conn.disconnect();
                } catch (Exception ignored) {}
            }
            final boolean okF = ok;
            runOnUiThread(() -> {
                Toast.makeText(this, okF ? "Portada guardada 🖼"
                    : "No se encontró portada con ese nombre. Prueba portada desde imagen.",
                    Toast.LENGTH_LONG).show();
                if (okF) refresh();
            });
        }).start();
    }

    // ---------- importar juegos ----------
    void pickGames() {
        if (pickerOpen) return; pickerOpen = true;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("*/*"); i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i, 7);
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        pickerOpen = false;
        if (res != RESULT_OK || data == null) return;
        if (req == 8 && coverTarget != null && data.getData() != null) {
            File target = coverTarget; coverTarget = null;
            Uri u = data.getData();
            new Thread(() -> {
                boolean ok;
                try (InputStream in = getContentResolver().openInputStream(u)) {
                    ok = in != null && saveCover(target, in);
                } catch (Exception e) { ok = false; }
                final boolean okF = ok;
                runOnUiThread(() -> {
                    Toast.makeText(this, okF ? "Portada guardada 🖼" : "Esa imagen no se pudo leer",
                        Toast.LENGTH_SHORT).show();
                    if (okF) refresh();
                });
            }).start();
            return;
        }
        if (req == 9 && data.getData() != null) { exportBackup(data.getData()); return; }
        if (req == 10 && data.getData() != null) { importBackup(data.getData()); return; }
        if (req != 7) return;
        pickerOpen = false;
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null)
            for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        AlertDialog progress = new AlertDialog.Builder(this)
            .setTitle("➕ Importando juegos")
            .setMessage("Copiando a la biblioteca interna (Azahar necesita una ruta de archivo real). "
                + "Un juego grande puede tardar; no cierres la app.")
            .setCancelable(false).create();
        progress.show();
        new Thread(() -> {
            int ok = 0, bad = 0, dup = 0;
            for (Uri u : uris) {
                String name = sanitizeName(displayName(u));
                if (name == null || !isRom(name)) { bad++; continue; }
                File existing = new File(gamesDir(), name);
                long srcSize = displaySize(u);
                if (existing.exists() && srcSize > 0 && existing.length() == srcSize) { dup++; continue; }
                File tmp = new File(gamesDir(), name + ".part-" + System.nanoTime());
                boolean copied = false;
                try (InputStream in = getContentResolver().openInputStream(u)) {
                    if (in == null) throw new IOException("sin flujo");
                    try (FileOutputStream out = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[65536]; int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        out.flush(); out.getFD().sync();
                    }
                    copied = tmp.length() > 0;
                } catch (Exception e) { copied = false; }
                if (copied && tmp.renameTo(uniqueDest(name))) ok++;
                else { tmp.delete(); bad++; }
            }
            final int okF = ok, badF = bad, dupF = dup;
            if (okF > 0) prefs.edit().putInt("imports_total",
                prefs.getInt("imports_total", 0) + okF).apply();
            runOnUiThread(() -> {
                progress.dismiss();
                Toast.makeText(this, "Importados: " + okF
                    + (dupF > 0 ? " · ya estaban (sin duplicar): " + dupF : "")
                    + (badF > 0 ? " · rechazados: " + badF + " (solo .3ds/.cci/.cxi/.app/.zcci/.zcxi/.3dsx/.z3dsx desencriptados)" : ""), Toast.LENGTH_LONG).show();
                refresh();
            });
        }).start();
    }
    String displayName(Uri u) {
        try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) {}
        return null;
    }
    long displaySize(Uri u) {
        try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !c.isNull(i)) return c.getLong(i);
            }
        } catch (Exception ignored) {}
        return -1;
    }
    static String sanitizeName(String n) {
        if (n == null) return null;
        String base = n.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1).trim();
        if (base.isEmpty() || base.equals(".") || base.equals("..")) return null;
        return base;
    }
    File uniqueDest(String name) {
        File dest = new File(gamesDir(), name);
        if (!dest.exists()) return dest;
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; ; i++) {
            dest = new File(gamesDir(), stem + " (" + i + ")" + ext);
            if (!dest.exists()) return dest;
        }
    }
    static boolean isRom(String n) {
        String s = n.toLowerCase(Locale.ROOT);
        return s.endsWith(".3ds") || s.endsWith(".cci") || s.endsWith(".cxi") || s.endsWith(".3dsx")
            || s.endsWith(".app") || s.endsWith(".zcci") || s.endsWith(".zcxi") || s.endsWith(".z3dsx");
    }
    static String pretty(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return (dot > 0 ? n.substring(0, dot) : n).replace('_', ' ');
    }

    // ---------- estadisticas y logros locales ----------
    void stats() {
        if (!tryDialog()) return;
        File[] files = gamesDir().listFiles();
        int games = 0; long totalSecs = 0; String most = null; long mostSecs = 0;
        if (files != null) for (File f : files) if (isRom(f.getName())) {
            games++;
            long s = prefs.getLong("time_" + f.getName(), 0);
            totalSecs += s;
            if (s > mostSecs) { mostSecs = s; most = pretty(f); }
        }
        File statesDir = new File(getFilesDir(), "states");
        File[] st = statesDir.listFiles((d, n) -> n.endsWith(".state"));
        int states = st == null ? 0 : st.length;
        int favs = prefs.getStringSet("favs", new HashSet<>()).size();
        int sessions = prefs.getInt("sessions_total", 0);
        int captures = prefs.getInt("captures_total", 0);
        int imports = prefs.getInt("imports_total", 0);
        StringBuilder sb = new StringBuilder();
        sb.append("🎮 Juegos en biblioteca: ").append(games).append('\n');
        sb.append("⏱ Tiempo jugado: ").append(fmtTime(totalSecs)).append('\n');
        sb.append("▶ Partidas abiertas: ").append(sessions).append('\n');
        if (most != null) sb.append("👑 Más jugado: ").append(most)
            .append(" (").append(fmtTime(mostSecs)).append(")\n");
        sb.append("⭐ Favoritos: ").append(favs).append('\n');
        sb.append("💾 Estados guardados: ").append(states).append('\n');
        sb.append("📸 Capturas: ").append(captures).append("\n\n🏆 Logros locales\n");
        Object[][] logros = {
            {"Primer juego importado", imports >= 1 || games >= 1},
            {"Biblioteca de 5 juegos", games >= 5},
            {"Primera partida", sessions >= 1},
            {"1 hora jugada en total", totalSecs >= 3600},
            {"10 horas jugadas en total", totalSecs >= 36000},
            {"Primer favorito", favs >= 1},
            {"Primer estado guardado", states >= 1},
            {"Primera captura PNG", captures >= 1},
        };
        for (Object[] l : logros)
            sb.append(Boolean.TRUE.equals(l[1]) ? "✅ " : "🔒 ").append(l[0]).append('\n');
        showOnce(new AlertDialog.Builder(this).setTitle("📊 Estadísticas")
            .setMessage(sb.toString()).setPositiveButton("Cerrar", null).create());
    }

    // ---------- respaldo ZIP (estados/config/portadas, sin juegos) ----------
    void backupMenu() {
        if (!tryDialog()) return;
        showOnce(new AlertDialog.Builder(this).setTitle("💾 Respaldo")
            .setMessage("ZIP con tus estados, configuración y portadas. Sin juegos: pesan mucho y son tuyos.")
            .setItems(new CharSequence[]{"⬆ Exportar respaldo ZIP", "⬇ Importar respaldo ZIP"}, (d, w) -> {
                if (pickerOpen) return; pickerOpen = true;
                if (w == 0) {
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.setType("application/zip");
                    i.putExtra(Intent.EXTRA_TITLE, "orange-3ds-respaldo.zip");
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(i, 9);
                } else {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.setType("*/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(i, 10);
                }
            }).create());
    }
    void exportBackup(Uri dest) {
        new Thread(() -> {
            boolean ok = false; int count = 0;
            try (OutputStream os = getContentResolver().openOutputStream(dest, "wt");
                 ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(os))) {
                JSONObject cfg = new JSONObject();
                for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
                    Object v = e.getValue();
                    if (v instanceof Set) cfg.put(e.getKey(), new JSONArray((Set<?>) v));
                    else cfg.put(e.getKey(), v);
                }
                zip.putNextEntry(new ZipEntry("config.json"));
                zip.write(cfg.toString().getBytes("UTF-8")); zip.closeEntry(); count++;
                count += zipDir(zip, new File(getFilesDir(), "states"), "states/");
                count += zipDir(zip, coversDir(), "covers/");
                ok = true;
            } catch (Exception ignored) {}
            final boolean okF = ok; final int countF = count;
            runOnUiThread(() -> Toast.makeText(this,
                okF ? "Respaldo exportado: " + countF + " archivos (sin juegos)" : "No se pudo exportar",
                Toast.LENGTH_LONG).show());
        }).start();
    }
    int zipDir(ZipOutputStream zip, File dir, String prefix) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) return 0;
        int n = 0; byte[] buf = new byte[65536];
        for (File f : files) {
            if (!f.isFile() || f.getName().contains(".part")) continue;
            zip.putNextEntry(new ZipEntry(prefix + f.getName()));
            try (InputStream in = new FileInputStream(f)) {
                int r; while ((r = in.read(buf)) > 0) zip.write(buf, 0, r);
            }
            zip.closeEntry(); n++;
        }
        return n;
    }
    void importBackup(Uri src) {
        new Thread(() -> {
            int restored = 0; boolean ok = false;
            try (InputStream is = getContentResolver().openInputStream(src);
                 ZipInputStream zip = new ZipInputStream(new BufferedInputStream(is))) {
                ZipEntry e; byte[] buf = new byte[65536];
                while ((e = zip.getNextEntry()) != null) {
                    String name = e.getName().replace('\\', '/');
                    if (e.isDirectory() || name.contains("..")) continue;
                    if (name.equals("config.json")) {
                        ByteArrayOutputStream bos = new ByteArrayOutputStream();
                        int r; while ((r = zip.read(buf)) > 0) bos.write(buf, 0, r);
                        restoreConfig(new JSONObject(bos.toString("UTF-8")));
                        restored++;
                    } else if (name.startsWith("states/") || name.startsWith("covers/")) {
                        String base = sanitizeName(name);
                        if (base == null) continue;
                        File dir = new File(getFilesDir(),
                            name.startsWith("states/") ? "states" : "covers");
                        dir.mkdirs();
                        File tmp = new File(dir, base + ".part-" + System.nanoTime());
                        long total = 0;
                        try (FileOutputStream out = new FileOutputStream(tmp)) {
                            int r;
                            while ((r = zip.read(buf)) > 0) {
                                total += r;
                                if (total > 512L * 1024 * 1024) throw new IOException("demasiado grande");
                                out.write(buf, 0, r);
                            }
                        }
                        File destFile = new File(dir, base);
                        if (destFile.exists()) destFile.delete();
                        if (tmp.renameTo(destFile)) restored++; else tmp.delete();
                    }
                    zip.closeEntry();
                }
                ok = restored > 0;
            } catch (Exception ignored) {}
            final boolean okF = ok; final int restoredF = restored;
            runOnUiThread(() -> {
                Toast.makeText(this, okF ? "Respaldo importado: " + restoredF + " archivos"
                    : "Ese ZIP no parece un respaldo de Orange 3DS", Toast.LENGTH_LONG).show();
                if (okF) recreate();
            });
        }).start();
    }
    void restoreConfig(JSONObject cfg) throws JSONException {
        SharedPreferences.Editor ed = prefs.edit();
        Iterator<String> keys = cfg.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            Object v = cfg.get(k);
            if (v instanceof JSONArray) {
                Set<String> set = new HashSet<>();
                JSONArray arr = (JSONArray) v;
                for (int i = 0; i < arr.length(); i++) set.add(arr.optString(i));
                ed.putStringSet(k, set);
            } else if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) ed.putInt(k, (Integer) v);
            else if (v instanceof Long) ed.putLong(k, (Long) v);
            else if (v instanceof Double) ed.putFloat(k, ((Double) v).floatValue());
            else ed.putString(k, String.valueOf(v));
        }
        ed.apply();
    }

    // ---------- ajustes / actualizacion / creditos ----------
    void settings() {
        if (!tryDialog()) return;
        showOnce(new AlertDialog.Builder(this).setTitle("⚙️ Ajustes")
            .setItems(new CharSequence[]{
                "🎛 Perfil de rendimiento general",
                "🧩 Compatibilidad y arquitecturas",
                "🎨 Tema: " + THEME_NAMES[prefs.getInt("theme", 0)],
                "🧹 Liberar espacio",
                "🔄 Buscar actualización (solo al tocar)"}, (d, w) -> {
                if (w == 0) generalProfile();
                else if (w == 1) compat();
                else if (w == 2) pickTheme();
                else if (w == 3) freeSpace();
                else checkUpdate();
            }).create());
    }

    // ---------- liberar espacio ----------
    long dirSize(File dir) {
        long total = 0;
        File[] files = dir == null ? null : dir.listFiles();
        if (files != null) for (File f : files) total += f.isDirectory() ? dirSize(f) : f.length();
        return total;
    }
    static String fmtSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }
    int deleteDirContents(File dir) {
        int n = 0;
        File[] files = dir == null ? null : dir.listFiles();
        if (files != null) for (File f : files) {
            if (f.isDirectory()) { n += deleteDirContents(f); if (f.delete()) n++; }
            else if (f.delete()) n++;
        }
        return n;
    }
    void freeSpace() {
        if (!tryDialog()) return;
        File states = new File(getFilesDir(), "states");
        long games = dirSize(gamesDir()), covers = dirSize(coversDir()),
             stateBytes = dirSize(states), cache = dirSize(getCacheDir());
        String msg = "Copias importadas de juegos: " + fmtSize(games)
            + "\nPortadas: " + fmtSize(covers)
            + "\nEstados guardados: " + fmtSize(stateBytes)
            + "\nCaché: " + fmtSize(cache)
            + "\n\nAzahar necesita una ruta de archivo real, por eso al importar se copia el juego "
            + "a la biblioteca interna (no se juega por referencia desde tu carpeta). "
            + "Borrar las copias no toca tu archivo original ni tus estados: puedes volver a importar.";
        showOnce(new AlertDialog.Builder(this).setTitle("🧹 Liberar espacio").setMessage(msg)
            .setItems(new CharSequence[]{
                "🗑 Borrar copias importadas (" + fmtSize(games) + ")",
                "🖼 Borrar portadas (" + fmtSize(covers) + ")",
                "💾 Borrar estados guardados (" + fmtSize(stateBytes) + ")",
                "🧹 Borrar caché (" + fmtSize(cache) + ")"}, (d, w) -> {
                if (w == 0) confirmFree("¿Borrar las copias importadas?",
                    "Se borran los juegos de la biblioteca interna (" + fmtSize(games) + "). "
                    + "Tu archivo original y tus estados se conservan; vuelve a importar cuando quieras.",
                    () -> { deleteDirContents(gamesDir()); prefs.edit().remove("last").apply(); refresh(); });
                else if (w == 1) confirmFree("¿Borrar portadas?",
                    "Se borran todas las portadas (" + fmtSize(covers) + "). Los juegos quedan.",
                    () -> { deleteDirContents(coversDir()); refresh(); });
                else if (w == 2) confirmFree("¿Borrar estados guardados?",
                    "Se borran TODOS los estados (" + fmtSize(stateBytes) + ") y no se pueden recuperar. "
                    + "Haz antes un respaldo ZIP si te importan.",
                    () -> deleteDirContents(states));
                else {
                    long freed = dirSize(getCacheDir());
                    deleteDirContents(getCacheDir());
                    Toast.makeText(this, "Caché borrada: " + fmtSize(freed), Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("Cerrar", null).create());
    }
    void confirmFree(String title, String msg, Runnable action) {
        if (!tryDialog()) return;
        showOnce(new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
            .setPositiveButton("Borrar", (d, w) -> {
                action.run();
                Toast.makeText(this, "Listo, espacio liberado 🧹", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("Cancelar", null).create());
    }

    void compat() {
        if (!tryDialog()) return;
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mi);
        long ramGb = mi.totalMem / (1024L * 1024L * 1024L);
        int gles = am != null && am.getDeviceConfigurationInfo() != null
            ? am.getDeviceConfigurationInfo().reqGlEsVersion : 0;
        StringBuilder abis = new StringBuilder();
        for (String a : Build.SUPPORTED_ABIS) { if (abis.length() > 0) abis.append(", "); abis.append(a); }
        boolean arm64 = abis.toString().contains("arm64-v8a");
        int rec = (ramGb <= 4 || (am != null && am.isLowRamDevice())) ? 0 : 1;
        String msg = "Tu equipo: " + Build.MANUFACTURER + " " + Build.MODEL
            + "\nAndroid " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
            + "\nArquitecturas del equipo: " + abis
            + "\nOpenGL ES: " + (gles >> 16) + "." + (gles & 0xFFFF)
            + "\nRAM total: ~" + ramGb + " GB" + (am != null && am.isLowRamDevice() ? " (equipo de RAM baja)" : "")
            + "\n\nOrange 3DS trae el núcleo Azahar solo en arm64-v8a, porque el "
            + "libretro oficial de Azahar para Android solo se publica en arm64 "
            + "(no hay versión oficial de 32 bits ni x86/x86_64 para Android; "
            + "Azahar es 64-bit). Por eso no se agregan arquitecturas que no "
            + "existen: serían opciones muertas o un APK que no abre."
            + (arm64 ? "\n\n✅ Tu equipo sí es arm64: compatible."
                     : "\n\n⚠️ Tu equipo no declara arm64-v8a: el núcleo no cargará.")
            + "\n\nPerfil recomendado para este equipo: " + PROFILE_NAMES[rec];
        showOnce(new AlertDialog.Builder(this).setTitle("🧩 Compatibilidad y arquitecturas")
            .setMessage(msg)
            .setPositiveButton("Usar perfil recomendado", (d, w) -> {
                prefs.edit().putInt("profile", rec).apply();
                Toast.makeText(this, "Perfil: " + PROFILE_NAMES[rec], Toast.LENGTH_LONG).show();
            })
            .setNegativeButton("Cerrar", null).create());
    }
    void generalProfile() {
        if (!tryDialog()) return;
        showOnce(new AlertDialog.Builder(this).setTitle("🎛 Perfil de rendimiento")
            .setSingleChoiceItems(PROFILE_NAMES, prefs.getInt("profile", 0), (d, w) -> {
                prefs.edit().putInt("profile", w).apply(); d.dismiss();
                Toast.makeText(this, "Perfil: " + PROFILE_NAMES[w], Toast.LENGTH_LONG).show();
            })
            .setNegativeButton("Cerrar", null).create());
    }
    void pickTheme() {
        if (!tryDialog()) return;
        showOnce(new AlertDialog.Builder(this).setTitle("🎨 Tema")
            .setSingleChoiceItems(THEME_NAMES, prefs.getInt("theme", 0), (d, w) -> {
                prefs.edit().putInt("theme", w).apply(); d.dismiss(); recreate();
            })
            .setNegativeButton("Cerrar", null).create());
    }
    void checkUpdate() {
        if (!tryDialog()) return;
        Toast.makeText(this, "Buscando actualización…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String msg; String url = null; String tag = null;
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(
                    "https://api.github.com/repos/zakponeck/orange-3ds/releases/latest").openConnection();
                conn.setConnectTimeout(10000); conn.setReadTimeout(15000);
                conn.setRequestProperty("User-Agent", "Orange3DS");
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                if (conn.getResponseCode() == 404) {
                    msg = "Todavía no hay Release publicada en GitHub.";
                } else if (conn.getResponseCode() != 200) {
                    msg = "GitHub respondió " + conn.getResponseCode() + ". Inténtalo luego.";
                } else {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
                        String line; while ((line = br.readLine()) != null) sb.append(line);
                    }
                    JSONObject rel = new JSONObject(sb.toString());
                    tag = rel.optString("tag_name", "");
                    JSONArray assets = rel.optJSONArray("assets");
                    if (assets != null) for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.optJSONObject(i);
                        if (a != null && a.optString("name", "").endsWith(".apk"))
                            url = a.optString("browser_download_url", null);
                    }
                    if (url == null) url = rel.optString("html_url", null);
                    msg = compareVersion(tag, "1.3.1") > 0
                        ? "¡Actualización encontrada! " + tag + " (tienes v1.3.1)"
                        : "Ya tienes la última versión (v1.3.1). Última en GitHub: " + tag;
                    if (compareVersion(tag, "1.3.1") <= 0) url = null;
                }
                conn.disconnect();
            } catch (Exception e) {
                msg = "No se pudo comprobar (sin conexión?).";
            }
            final String msgF = msg, urlF = url;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                AlertDialog.Builder b = new AlertDialog.Builder(this)
                    .setTitle("🔄 Actualización").setMessage(msgF)
                    .setPositiveButton("Cerrar", null);
                if (urlF != null) b.setNeutralButton("Descargar APK", (d, w) ->
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(urlF))));
                showOnce(b.create());
            });
        }).start();
    }
    static int compareVersion(String a, String b) {
        String[] pa = a.replace("v", "").split("\\."), pb = b.replace("v", "").split("\\.");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            int va = i < pa.length ? parseIntSafe(pa[i]) : 0;
            int vb = i < pb.length ? parseIntSafe(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }
    static int parseIntSafe(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); }
        catch (Exception e) { return 0; }
    }
    void credits() {
        if (!tryDialog()) return;
        showOnce(new AlertDialog.Builder(this).setTitle("🍊 Orange 3DS")
            .setMessage("Orange 3DS v1.3.1\nHecho por zakponeck\nvargvikernes05@gmail.com\n\n"
                + "Núcleo de emulación: Azahar (continuación abierta de Citra), versión libretro oficial, "
                + "licencia GPL-3.0 o posterior. El texto completo va en la app y en el repositorio.\n\n"
                + "Sin juegos ni BIOS incluidos: importa tus propios archivos .3ds/.cci/.cxi/.app/.zcci/.zcxi o homebrew .3dsx/.z3dsx ya desencriptados. "
                + "Los .cia y los juegos encriptados no cargan en esta versión.\n"
                + "La red solo se usa si tocas buscar portada en línea o buscar actualización.\n"
                + "Requiere Android 10+ arm64 y OpenGL ES 3.2. En equipos modestos usa el perfil C75 1x.\n"
                + "Proyecto sin afiliación con Nintendo.")
            .setPositiveButton("Cerrar", null).create());
    }

    TextView tv(String t, int sp, int color, boolean bold) {
        TextView v = new TextView(this); v.setText(t); v.setTextSize(sp); v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
    GradientDrawable round(int color, int radius) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(radius));
        return g;
    }
    LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b)); return p;
    }
    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
}
