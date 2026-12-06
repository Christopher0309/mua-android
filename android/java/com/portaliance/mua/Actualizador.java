package com.portaliance.mua;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Actualizaciones desde las versiones publicadas (Releases) del repositorio público de GitHub. El usuario solo toca
 * «Buscar actualización»: si hay una versión nueva se baja y se instala. No se envía ningún dato del usuario ni del
 * teléfono: solo se pide la última versión y su APK. Android solo la instala si está firmada con la misma clave.
 */
final class Actualizador {
    static final String REPO = "Christopher0309/mua-android";
    private static final String TAG = "MUA";
    private static final String ACCION = "com.portaliance.mua.ACTUALIZACION_INSTALADA";

    interface Oyente { void cambio(); }

    private final Activity activity;
    private final Ajustes ajustes;
    private Oyente oyente;

    final String instalada;
    String disponible;      // versión de la última publicación, o null si no se ha buscado
    String notas = "";
    private long assetId;
    private long tamano;
    String mensaje = "";
    boolean trabajando;

    Actualizador(Activity activity, Ajustes ajustes) {
        this.activity = activity;
        this.ajustes = ajustes;
        String v = "?";
        try {
            v = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        instalada = v;
    }

    void setOyente(Oyente o) { oyente = o; }


    boolean hayNueva() { return disponible != null && assetId != 0 && esMayor(disponible, instalada); }

    private void avisar(String texto, boolean ocupado) {
        activity.runOnUiThread(() -> {
            mensaje = texto;
            trabajando = ocupado;
            if (oyente != null) oyente.cambio();
        });
    }

    /** Pregunta a GitHub por la última versión. {@code alTerminar} corre en el hilo de la interfaz. */
    void buscar(Runnable alTerminar) {
        if (trabajando) return;
        avisar("Buscando…", true);
        new Thread(() -> {
            try {
                JSONObject rel = new JSONObject(leerTexto(api("/releases/latest", "application/vnd.github+json")));
                String tag = rel.optString("tag_name", "");
                String version = tag.startsWith("v") ? tag.substring(1) : tag;
                long id = 0, size = 0;
                JSONArray assets = rel.optJSONArray("assets");
                for (int i = 0; assets != null && i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.optString("name").endsWith(".apk")) {
                        id = a.getLong("id");
                        size = a.optLong("size");
                        break;
                    }
                }
                final long fid = id, fsize = size;
                final String fnotas = rel.optString("body", "").trim();
                activity.runOnUiThread(() -> {
                    disponible = version;
                    assetId = fid;
                    tamano = fsize;
                    notas = fnotas;
                });
                if (fid == 0) {
                    avisar("La versión " + version + " no trae APK.", false);
                } else if (esMayor(version, instalada)) {
                    avisar("Hay una versión nueva: " + version + " (" + (fsize >> 20) + " MB).", false);
                } else {
                    avisar("Tienes la última versión.", false);
                }
            } catch (CodigoHttp e) {
                avisar(e.codigo == 404 ? "Todavía no hay versiones publicadas."
                        : e.codigo == 403 || e.codigo == 429 ? "GitHub limita las consultas: prueba en un rato."
                        : "GitHub respondió " + e.codigo + ".", false);
            } catch (Exception e) {
                Log.w(TAG, "Buscar actualización", e);
                avisar("Sin conexión con GitHub.", false);
            }
            if (alTerminar != null) activity.runOnUiThread(alTerminar);
        }, "buscar-actualizacion").start();
    }

    /** El botón único: busca y, si hay una versión nueva, la baja e instala. */
    void buscarEInstalar() {
        buscar(() -> { if (hayNueva()) actualizar(); });
    }

    /** Baja el APK de la última versión y abre la confirmación del instalador de Android. */
    void actualizar() {
        if (!hayNueva() || trabajando) return;
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            avisar("Activa «Permitir de esta fuente» y vuelve a tocar «Buscar actualización».", false);
            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName())));
            return;
        }
        avisar("Descargando…", true);
        new Thread(() -> {
            PackageInstaller instalador = activity.getPackageManager().getPackageInstaller();
            int sesionId = -1;
            try {
                PackageInstaller.SessionParams params =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(activity.getPackageName());
                if (tamano > 0) params.setSize(tamano);
                if (Build.VERSION.SDK_INT >= 31) {
                    // Sin ventana de confirmación si esta app fue la que instaló la versión actual; si no (la primera
                    // vez, instalada por cable), Android la pide igual.
                    params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                }
                sesionId = instalador.createSession(params);
                try (PackageInstaller.Session sesion = instalador.openSession(sesionId)) {
                    HttpURLConnection c = api("/releases/assets/" + assetId, "application/octet-stream");
                    try (InputStream in = c.getInputStream();
                         OutputStream out = sesion.openWrite("mua.apk", 0, tamano > 0 ? tamano : -1)) {
                        byte[] buf = new byte[1 << 16];
                        long hecho = 0;
                        int ultimo = -1, n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                            hecho += n;
                            int pct = tamano > 0 ? (int) (hecho * 100 / tamano) : 0;
                            if (pct / 5 != ultimo) {
                                ultimo = pct / 5;
                                avisar("Descargando " + pct + " %…", true);
                            }
                        }
                        sesion.fsync(out);
                    }
                    escucharResultado();
                    Intent i = new Intent(ACCION).setPackage(activity.getPackageName());
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT
                            | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                    PendingIntent pi = PendingIntent.getBroadcast(activity, sesionId, i, flags);
                    avisar("Instalando… el juego se cerrará y quedará actualizado.", true);
                    sesion.commit(pi.getIntentSender());
                }
            } catch (Exception e) {
                Log.w(TAG, "Actualizar", e);
                if (sesionId >= 0) {
                    try { instalador.abandonSession(sesionId); } catch (Exception ignored) { }
                }
                avisar(e instanceof CodigoHttp ? "GitHub respondió " + ((CodigoHttp) e).codigo + " al descargar."
                        : "No se pudo descargar: " + e.getMessage(), false);
            }
        }, "actualizar").start();
    }

    private boolean escuchando;

    /** El instalador responde por un broadcast: pedir confirmación al usuario, o el resultado final. */
    private void escucharResultado() {
        if (escuchando) return;
        escuchando = true;
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent intent) {
                int estado = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (estado == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirmar = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirmar != null) {
                        confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        activity.startActivity(confirmar);
                    }
                } else if (estado == PackageInstaller.STATUS_SUCCESS) {
                    avisar("Actualizado.", false);  // normalmente Android cierra la app antes de llegar aquí
                } else {
                    String detalle = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                    avisar(estado == PackageInstaller.STATUS_FAILURE_ABORTED ? "Actualización cancelada."
                            : estado == PackageInstaller.STATUS_FAILURE_CONFLICT
                                    || estado == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE
                                    ? "El APK nuevo está firmado con otra clave: no puede reemplazar al instalado."
                                    : "No se instaló" + (detalle != null ? ": " + detalle : "."), false);
                }
            }
        };
        IntentFilter f = new IntentFilter(ACCION);
        if (Build.VERSION.SDK_INT >= 33) {
            activity.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            activity.registerReceiver(r, f);
        }
    }

    // ------------------------------------------------------------------ GitHub

    private static final class CodigoHttp extends IOException {
        final int codigo;
        CodigoHttp(int codigo) { super("HTTP " + codigo); this.codigo = codigo; }
    }

    /**
     * Una petición a la API pública del repositorio. Las descargas redirigen a otro servidor (enlace firmado de
     * GitHub): se sigue a mano para comprobar la respuesta.
     */
    private HttpURLConnection api(String ruta, String accept) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + REPO + ruta)
                .openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("Accept", accept);
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        c.setRequestProperty("User-Agent", "MUA-Android-Actualizador");
        int code = c.getResponseCode();
        if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
            String destino = c.getHeaderField("Location");
            c.disconnect();
            HttpURLConnection d = (HttpURLConnection) new URL(destino).openConnection();
            d.setConnectTimeout(15000);
            d.setReadTimeout(30000);
            d.setRequestProperty("User-Agent", "MUA-Android-Actualizador");
            code = d.getResponseCode();
            if (code != 200) throw new CodigoHttp(code);
            return d;
        }
        if (code != 200) throw new CodigoHttp(code);
        return c;
    }

    private static String leerTexto(HttpURLConnection c) throws IOException {
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    /** "0.1.25" > "0.1.24", comparando número a número. */
    static boolean esMayor(String a, String b) {
        String[] x = a.split("[^0-9]+"), y = b.split("[^0-9]+");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length && !x[i].isEmpty() ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length && !y[i].isEmpty() ? Integer.parseInt(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }
}
