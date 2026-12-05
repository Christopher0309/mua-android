package com.portaliance.mua;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.StatFs;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Entrada de la app. Si el juego ya está en game/mua1 abre MuaActivity; si no, guía la instalación: el usuario elige
 * la carpeta de su copia extraída (la que tiene default.xex) con el selector de Android y se copia a la carpeta de la
 * app, primero a game/mua1.parcial y al terminar se renombra, para que una copia cortada nunca quede como instalada.
 */
public class InstalarActivity extends Activity {
    private static final String TAG = "MuaInstalar";
    private static final int ELEGIR = 1;
    /** default.xex de Marvel: Ultimate Alliance (Xbox 360, EE. UU., Media ID 26848425), la versión del port. */
    static final String XEX_SHA256 = "44E5EEC135073224F2ABE09DEAEF765A6D130C81AA575D5C376338F470BEF92A";
    private static final int CYAN = 0xFF3FE0FF, GOLD = 0xFFF2C14E, TEXTO = 0xFFE6F7FF, TENUE = 0xFF8AA7B4,
            ROJO = 0xFFFF6B6B;

    private TextView estado;
    private ProgressBar barra;
    private Button elegir, revisar;
    private volatile boolean ocupado;

    static File carpetaJuego(Context c) {
        File base = c.getExternalFilesDir(null);
        if (base == null) base = c.getFilesDir();
        return new File(base, "game/mua1");
    }

    static boolean instalado(Context c) {
        return new File(carpetaJuego(c), "default.xex").isFile();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (instalado(this)) {
            abrirJuego();
            return;
        }
        construirPantalla();
        // Atrás predictivo (Android 13+): sin esto el sistema cerraría la pantalla en medio de la copia.
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> {
                        if (!ocupado) finish();
                    });
        }
    }

    private void abrirJuego() {
        startActivity(new Intent(this, MuaActivity.class));
        finish();
        overridePendingTransition(0, 0);
    }

    // ---------------------------------------------------------------- pantalla

    private void construirPantalla() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(px(40), px(24), px(40), px(24));

        col.addView(texto("MUA Android", 26, GOLD, true));
        col.addView(texto("Instalación del juego", 15, CYAN, true));
        col.addView(espacio(14));
        col.addView(texto("Para jugar necesitas tu propia copia de Marvel: Ultimate Alliance para Xbox 360, ya "
                + "extraída: la carpeta que contiene default.xex (junto a las carpetas z, movies, sounds…). "
                + "El port no trae archivos del juego.", 14, TEXTO, false));
        col.addView(espacio(8));
        col.addView(texto("Copia esa carpeta al teléfono (por ejemplo, a Descargas) y elígela aquí. Se copiará a la "
                + "memoria de la app: hacen falta unos 6 GB libres y tarda unos minutos.", 14, TENUE, false));
        col.addView(espacio(18));

        elegir = boton("Elegir carpeta del juego", true);
        elegir.setOnClickListener(v -> abrirSelector());
        col.addView(elegir, anchoBoton());
        col.addView(espacio(10));
        revisar = boton("Ya la copié por USB: revisar", false);
        revisar.setOnClickListener(v -> {
            if (instalado(this)) abrirJuego();
            else mostrar("Todavía no está default.xex en " + carpetaJuego(this).getAbsolutePath(), ROJO);
        });
        col.addView(revisar, anchoBoton());
        col.addView(espacio(18));

        barra = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        barra.setMax(1000);
        barra.setVisibility(View.GONE);
        col.addView(barra, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(10)));
        col.addView(espacio(8));
        estado = texto("", 14, TEXTO, false);
        col.addView(estado);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xFF050B10);
        scroll.addView(col);
        setContentView(scroll);
    }

    private void abrirSelector() {
        if (ocupado) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(i, ELEGIR);
        } catch (Exception e) {
            mostrar("Este teléfono no tiene selector de carpetas: copia el juego por USB a "
                    + carpetaJuego(this).getAbsolutePath(), ROJO);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != ELEGIR || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri arbol = data.getData();
        ocupado = true;
        habilitar(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> revisarCarpeta(arbol), "instalar").start();
    }

    // ---------------------------------------------------------------- instalación (hilo propio)

    private static final class Item {
        final String id, ruta;
        final long tam;
        final boolean carpeta;

        Item(String id, String ruta, long tam, boolean carpeta) {
            this.id = id;
            this.ruta = ruta;
            this.tam = tam;
            this.carpeta = carpeta;
        }
    }

    private void revisarCarpeta(Uri arbol) {
        try {
            mostrar("Revisando la carpeta…", TEXTO);
            List<Item> todo = new ArrayList<>();
            listar(arbol, DocumentsContract.getTreeDocumentId(arbol), "", todo, 0);

            // La raíz del juego: la carpeta del default.xex menos profundo (el usuario pudo elegir la de arriba).
            Item xex = null;
            for (Item it : todo) {
                if (it.carpeta) continue;
                String r = it.ruta.toLowerCase(Locale.ROOT);
                if (!(r.equals("default.xex") || r.endsWith("/default.xex"))) continue;
                if (xex == null || profundidad(it.ruta) < profundidad(xex.ruta)) xex = it;
            }
            if (xex == null) {
                boolean god = false;
                for (Item it : todo) god |= it.ruta.contains("00007000");
                terminarConError(god
                        ? "Esa carpeta es del formato Games on Demand (00007000). Primero hay que extraerla en la PC: "
                                + "la carpeta del juego debe tener default.xex."
                        : "No encontré default.xex en esa carpeta. Elige la carpeta del juego extraído.");
                return;
            }
            String prefijo = xex.ruta.length() > "default.xex".length()
                    ? xex.ruta.substring(0, xex.ruta.length() - "default.xex".length()) : "";
            List<Item> juego = new ArrayList<>();
            long total = 0;
            for (Item it : todo) {
                if (!it.ruta.startsWith(prefijo) || it.ruta.length() == prefijo.length()) continue;
                Item rel = new Item(it.id, it.ruta.substring(prefijo.length()), it.tam, it.carpeta);
                juego.add(rel);
                total += rel.tam;
            }

            mostrar("Verificando default.xex…", TEXTO);
            String sha = sha256(arbol, xex.id);
            final long totalFinal = total;
            if (!XEX_SHA256.equalsIgnoreCase(sha)) {
                Log.w(TAG, "default.xex con SHA-256 " + sha);
                runOnUiThread(() -> new AlertDialog.Builder(this)
                        .setTitle("Versión distinta")
                        .setMessage("Este default.xex no es el de la versión que soporta el port (Marvel: Ultimate "
                                + "Alliance de Xbox 360, EE. UU.). Puede no arrancar o fallar en algún punto. "
                                + "¿Copiarlo igual?")
                        .setPositiveButton("Copiar igual",
                                (d, w) -> new Thread(() -> copiar(arbol, juego, totalFinal), "instalar").start())
                        .setNegativeButton("Cancelar", (d, w) -> terminarConError("Instalación cancelada."))
                        .setCancelable(false)
                        .show());
                return;
            }
            copiar(arbol, juego, total);
        } catch (Exception e) {
            Log.e(TAG, "Error al revisar", e);
            terminarConError("No se pudo leer la carpeta: " + e.getMessage());
        }
    }

    private void copiar(Uri arbol, List<Item> juego, long total) {
        File destino = carpetaJuego(this);
        File parcial = new File(destino.getParentFile(), "mua1.parcial");
        try {
            borrar(parcial);
            File padre = destino.getParentFile();
            padre.mkdirs();
            long libre = new StatFs(padre.getAbsolutePath()).getAvailableBytes();
            if (libre < total + (200L << 20)) {
                terminarConError(String.format(Locale.ROOT, "No hay espacio: hacen falta %s y quedan %s libres.",
                        gb(total + (200L << 20)), gb(libre)));
                return;
            }
            runOnUiThread(() -> barra.setVisibility(View.VISIBLE));
            byte[] buf = new byte[1 << 20];
            long copiado = 0, inicio = System.nanoTime(), ultimo = 0;
            for (Item it : juego) {
                File f = new File(parcial, it.ruta);
                if (it.carpeta) {
                    f.mkdirs();
                    continue;
                }
                f.getParentFile().mkdirs();
                Uri doc = DocumentsContract.buildDocumentUriUsingTree(arbol, it.id);
                try (InputStream in = getContentResolver().openInputStream(doc);
                     OutputStream out = new FileOutputStream(f)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        copiado += n;
                        long ahora = System.nanoTime();
                        if (ahora - ultimo > 250_000_000L) {
                            ultimo = ahora;
                            double seg = (ahora - inicio) / 1e9;
                            double mbs = seg > 0 ? copiado / seg / (1 << 20) : 0;
                            int prog = total > 0 ? (int) (copiado * 1000 / total) : 0;
                            String txt = String.format(Locale.ROOT, "Copiando %s de %s · %.0f MB/s",
                                    gb(copiado), gb(total), mbs);
                            runOnUiThread(() -> {
                                barra.setProgress(prog);
                                estado.setTextColor(TEXTO);
                                estado.setText(txt);
                            });
                        }
                    }
                }
            }
            if (!new File(parcial, "default.xex").isFile()) {
                terminarConError("La copia terminó sin default.xex: vuelve a intentarlo.");
                return;
            }
            borrar(destino);
            if (!parcial.renameTo(destino)) {
                terminarConError("No se pudo terminar la instalación (renombrar la carpeta).");
                return;
            }
            Log.i(TAG, "Juego instalado: " + gb(copiado));
            runOnUiThread(() -> {
                barra.setProgress(1000);
                mostrar("¡Listo! Abriendo el juego…", GOLD);
                estado.postDelayed(this::abrirJuego, 800);
            });
        } catch (Exception e) {
            Log.e(TAG, "Error al copiar", e);
            borrar(parcial);
            terminarConError("La copia falló: " + e.getMessage());
        }
    }

    private void listar(Uri arbol, String docId, String ruta, List<Item> out, int nivel) {
        if (nivel > 12) return;
        Uri hijos = DocumentsContract.buildChildDocumentsUriUsingTree(arbol, docId);
        String[] cols = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
                Document.COLUMN_SIZE};
        try (Cursor c = getContentResolver().query(hijos, cols, null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String id = c.getString(0), nombre = c.getString(1), mime = c.getString(2);
                long tam = c.isNull(3) ? 0 : c.getLong(3);
                String r = ruta.isEmpty() ? nombre : ruta + "/" + nombre;
                if (Document.MIME_TYPE_DIR.equals(mime)) {
                    out.add(new Item(id, r, 0, true));
                    listar(arbol, id, r, out, nivel + 1);
                } else {
                    out.add(new Item(id, r, tam, false));
                }
            }
        }
    }

    private String sha256(Uri arbol, String id) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(arbol, id))) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format(Locale.ROOT, "%02X", b));
        return sb.toString();
    }

    private static int profundidad(String ruta) {
        int n = 0;
        for (int i = 0; i < ruta.length(); i++) if (ruta.charAt(i) == '/') n++;
        return n;
    }

    private static void borrar(File f) {
        File[] hijos = f.listFiles();
        if (hijos != null) for (File h : hijos) borrar(h);
        f.delete();
    }

    private static String gb(long bytes) {
        return String.format(Locale.ROOT, "%.1f GB", bytes / 1073741824.0);
    }

    // ---------------------------------------------------------------- estado

    private void terminarConError(String msg) {
        runOnUiThread(() -> {
            ocupado = false;
            habilitar(true);
            barra.setVisibility(View.GONE);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            mostrar(msg, ROJO);
        });
    }

    private void mostrar(String msg, int color) {
        runOnUiThread(() -> {
            estado.setTextColor(color);
            estado.setText(msg);
        });
    }

    private void habilitar(boolean si) {
        elegir.setEnabled(si);
        revisar.setEnabled(si);
        elegir.setAlpha(si ? 1f : 0.4f);
        revisar.setAlpha(si ? 1f : 0.4f);
    }

    @Override
    public void onBackPressed() {
        if (!ocupado) super.onBackPressed();
    }

    // ---------------------------------------------------------------- vistas

    private TextView texto(String s, int sp, int color, boolean negrita) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        if (negrita) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button boton(String s, boolean principal) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(principal ? 0xFF081218 : TEXTO);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(px(10));
        g.setColor(principal ? GOLD : 0xFF0D1B24);
        g.setStroke(px(1), principal ? GOLD : 0xFF2E4B58);
        b.setBackground(g);
        return b;
    }

    private LinearLayout.LayoutParams anchoBoton() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(340), px(48));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        return lp;
    }

    private View espacio(int dp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, px(dp)));
        return v;
    }

    private int px(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }
}
