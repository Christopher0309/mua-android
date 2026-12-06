package com.portaliance.mua;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.Process;
import android.system.Os;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.RelativeLayout;

import org.libsdl.app.SDLActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Marvel Ultimate Alliance (Xbox 360, recompilado con ReXGlue) en Android.
 *
 * Los datos viven en la carpeta externa de la app (no requiere permisos de almacenamiento):
 *   /sdcard/Android/data/com.portaliance.mua/files/
 *     game/mua1/        archivos del juego (default.xex, movies, sounds, z, ...)
 *     user_data/        partidas, ajustes, logros
 *     cache/            caché de shaders y pipelines
 *     home/logs/        registros
 */
public class MuaActivity extends SDLActivity
        implements TouchControlsView.Host, PanelAjustes.Acciones, InputManager.InputDeviceListener {
    private static final String TAG = "MuaPort";

    private File base;
    private Ajustes ajustes;
    private TouchControlsView controles;
    private PanelAjustes panel;
    private InputManager inputManager;
    private Actualizador actualizador;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ajustes = new Ajustes(this);
        base = getExternalFilesDir(null);
        if (base == null) {
            base = getFilesDir();
        }
        File home = mkdirs(new File(base, "home"));
        copyAssetIfMissing("marvel_ultimate_alliance.toml", new File(home, "marvel_ultimate_alliance.toml"));
        mkdirs(new File(base, "game"));
        mkdirs(new File(base, "user_data"));
        mkdirs(new File(base, "cache"));
        try {
            // Antes de cargar libmain.so: el runtime lee estas variables al iniciar.
            Os.setenv("HOME", home.getAbsolutePath(), true);
            Os.setenv("XDG_DATA_HOME", home.getAbsolutePath(), true);
            Os.setenv("TMPDIR", getCacheDir().getAbsolutePath(), true);
            Os.setenv("REX_APP_FOLDER", home.getAbsolutePath(), true);
        } catch (Exception e) {
            Log.e(TAG, "No se pudo preparar el entorno", e);
        }
        Log.i(TAG, "Datos en " + base.getAbsolutePath());
        super.onCreate(savedInstanceState);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            // Usar también la zona de la cámara frontal.
            getWindow().getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        aplicarRendimiento();
        pedirFrecuencia();
        ajustarSalida();
        buscarActualizacionAlAbrir();

        if (mLayout != null) {
            controles = new TouchControlsView(this);
            controles.setHost(this);
            mLayout.addView(controles, new RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
        }
        inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
        inputManager.registerInputDeviceListener(this, null);
        actualizarVisibilidadControles();

        // Android 13+ con "Atrás predictivo" (obligatorio desde targetSdk 36): el gesto o la tecla Atrás ya no llega
        // como KEYCODE_BACK y, sin un callback, el sistema cierra la actividad (y con ella el juego).
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> {
                        if (controles == null || !controles.isEditing()) onMenuRequested();
                    });
        }
    }

    @Override
    protected void onDestroy() {
        if (inputManager != null) inputManager.unregisterInputDeviceListener(this);
        super.onDestroy();
    }

    // ---------------------------------------------------------------- pausa

    private static native void nativeSetPaused(boolean paused);

    private boolean enPrimerPlano = true;
    private boolean editando;

    @Override
    protected void onPause() {
        enPrimerPlano = false;
        actualizarPausa();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        enPrimerPlano = true;
        actualizarPausa();
        termico.removeCallbacks(medirTermico);
        termico.post(medirTermico);
        aplicarTrucos();
    }

    // ---------------------------------------------------------------- trucos del port (cheats.cpp)

    private static native void nativeSetCheats(boolean vida, boolean energia, int creditos, boolean turbo);

    @Override
    public void aplicarTrucos() {
        int creditos;
        try {
            creditos = Integer.parseInt(ajustes.get("truco_creditos"));
        } catch (NumberFormatException e) {
            creditos = 0;
        }
        try {
            nativeSetCheats(ajustes.on("truco_vida"), ajustes.on("truco_energia"), creditos, ajustes.on("truco_turbo"));
        } catch (UnsatisfiedLinkError ignored) {
            // libmain.so todavía no está cargada.
        }
    }

    // ---------------------------------------------------------------- temperatura (60 adaptable)

    private static native void nativeSetThermal(int status, float headroom);

    private final android.os.Handler termico = new android.os.Handler(android.os.Looper.getMainLooper());
    /** Cada 2 s pasa al juego el estado térmico y el margen antes de que el sistema baje la velocidad. */
    private final Runnable medirTermico = new Runnable() {
        @Override
        public void run() {
            if (!enPrimerPlano) return;
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                int estado = pm.getCurrentThermalStatus();
                float margen = Build.VERSION.SDK_INT >= 30 ? pm.getThermalHeadroom(10) : -1f;
                try {
                    nativeSetThermal(estado, Float.isNaN(margen) ? -1f : margen);
                } catch (UnsatisfiedLinkError ignored) {
                    // libmain.so todavía no está cargada.
                }
            }
            termico.postDelayed(this, 2000);
        }
    };

    /** El juego se detiene (y su audio) fuera de pantalla, con el menú del port abierto o editando controles. */
    private void actualizarPausa() {
        boolean pausa = !enPrimerPlano || panel != null || editando;
        try {
            nativeSetPaused(pausa);
        } catch (UnsatisfiedLinkError ignored) {
            // libmain.so todavía no está cargada.
        }
    }

    @Override
    public void onEditingChanged(boolean editing) {
        editando = editing;
        actualizarPausa();
    }

    @Override
    protected String[] getLibraries() {
        return new String[] {"c++_shared", "SDL3", "rexruntime", "main"};
    }

    @Override
    protected String[] getArguments() {
        List<String> args = new ArrayList<>();
        args.add("--mua_games_root=" + new File(base, "game").getAbsolutePath());
        args.add("--game_data_root=" + new File(base, "game/mua1").getAbsolutePath());
        args.add("--user_data_root=" + new File(base, "user_data").getAbsolutePath());
        args.add("--cache_root=" + new File(base, "cache").getAbsolutePath());
        args.add("--gpu_plugin=xenos");
        args.add("--fullscreen=true");
        // Muchas GPU móviles no tienen geometry shaders ni fillModeNonSolid; el runtime tiene alternativas.
        args.add("--no-vulkan_require_geometry_shader");
        args.add("--no-vulkan_require_fill_mode_non_solid");
        args.add("--log_flush_interval=1");
        ajustes.agregarArgumentos(args, new File(base, "home/idiomas"), new File(base, "cache"));
        Log.i(TAG, "Argumentos: " + args);
        return args.toArray(new String[0]);
    }

    /** SDL elige la orientación según el tamaño de la ventana; el juego siempre va en horizontal. */
    @Override
    public void setOrientationBis(int w, int h, boolean resizable, String hint) {
        runOnUiThread(() -> setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE));
    }

    // ---------------------------------------------------------------- menú del port

    @Override
    public void onMenuRequested() {
        if (panel != null) {
            cerrarPanel();
            return;
        }
        abrirPanel(false);
    }

    @Override
    public void abrirPanel(boolean trucos) {
        if (panel != null) mLayout.removeView(panel);
        panel = new PanelAjustes(this, ajustes, controles, this, trucos);
        mLayout.addView(panel, new RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
        actualizarPausa();
    }

    @Override
    public boolean vibrationEnabled() {
        return ajustes.on("vibracion");
    }

    @Override
    public void editarControles() {
        cerrarPanel();
        if (controles != null) {
            controles.setPadVisible(true);
            controles.startEditing();
        }
    }

    @Override
    public void aplicarControles() {
        actualizarVisibilidadControles();
        aplicarRendimiento();
    }

    @Override
    public void cerrarPanel() {
        if (panel != null) {
            mLayout.removeView(panel);
            panel = null;
        }
        actualizarVisibilidadControles();
        actualizarPausa();
    }

    @Override
    public void reiniciarJuego() {
        Log.i(TAG, "Reiniciando para aplicar ajustes");
        startActivity(new Intent(this, ReinicioActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finishAndRemoveTask();
        Process.killProcess(Process.myPid());
    }

    // ---------------------------------------------------------------- actualizaciones

    @Override
    public Actualizador actualizador() {
        if (actualizador == null) actualizador = new Actualizador(this, ajustes);
        return actualizador;
    }

    /**
     * Al abrir el juego: si la versión cambió desde la última vez, lo dice; si no, pregunta en segundo plano y avisa
     * solo si hay una versión nueva.
     */
    private void buscarActualizacionAlAbrir() {
        Actualizador act = actualizador();
        String anterior = ajustes.get("version_abierta");
        ajustes.set("version_abierta", act.instalada);
        if (!anterior.isEmpty() && !anterior.equals(act.instalada)) {
            android.widget.Toast.makeText(this, "MUA Android actualizado a " + act.instalada + ".",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        act.buscar(() -> {
            if (act.hayNueva()) {
                android.widget.Toast.makeText(this, "Hay una actualización de MUA Android (" + act.disponible
                        + "). Menú (Atrás) › Ajustes › Buscar actualización.", android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    // ---------------------------------------------------------------- respaldo de partidas

    private static final int EXPORTAR = 41, IMPORTAR = 42;

    @Override
    public void exportarPartidas() {
        String fecha = new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT)
                .format(new java.util.Date());
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/zip").putExtra(Intent.EXTRA_TITLE, "MUA-partidas-" + fecha + ".zip");
        startActivityForResult(i, EXPORTAR);
    }

    @Override
    public void importarPartidas() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("Importar partidas")
                .setMessage("Se reemplazarán las partidas y logros actuales por los del respaldo (los de ahora "
                        + "quedan en user_data/mua1.antes) y el juego se reiniciará. Lo no guardado se pierde.")
                .setPositiveButton("Elegir respaldo", (d, w) -> {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("*/*")
                            .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip",
                                    "application/x-zip-compressed", "application/octet-stream"});
                    startActivityForResult(i, IMPORTAR);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if ((requestCode != EXPORTAR && requestCode != IMPORTAR) || resultCode != RESULT_OK || data == null
                || data.getData() == null) {
            return;
        }
        android.net.Uri uri = data.getData();
        File userData = new File(base, "user_data");
        new Thread(() -> {
            String msg;
            boolean reiniciar = false;
            try {
                if (requestCode == EXPORTAR) {
                    int n = Partidas.exportar(this, userData, uri);
                    msg = "Partidas exportadas (" + n + " archivos).";
                } else {
                    int n = Partidas.importar(this, userData, uri);
                    msg = "Partidas importadas (" + n + " archivos). Reiniciando el juego…";
                    reiniciar = true;
                }
            } catch (Exception e) {
                Log.e(TAG, "Respaldo de partidas", e);
                msg = (requestCode == EXPORTAR ? "No se pudo exportar: " : "No se pudo importar: ") + e.getMessage();
            }
            final String texto = msg;
            final boolean reinicio = reiniciar;
            runOnUiThread(() -> {
                android.widget.Toast.makeText(this, texto, android.widget.Toast.LENGTH_LONG).show();
                if (reinicio) mLayout.postDelayed(this::reiniciarJuego, 1500);
            });
        }, "partidas").start();
    }

    /** La tecla Atrás del teléfono abre/cierra el menú (el botón B de un mando sigue llegando al juego). */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && !esMando(event.getDevice())) {
            if (event.getAction() == KeyEvent.ACTION_UP && (controles == null || !controles.isEditing())) {
                onMenuRequested();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    // ---------------------------------------------------------------- mando físico

    @Override public void onInputDeviceAdded(int id) { actualizarVisibilidadControles(); }
    @Override public void onInputDeviceRemoved(int id) { actualizarVisibilidadControles(); }
    @Override public void onInputDeviceChanged(int id) { actualizarVisibilidadControles(); }

    private void actualizarVisibilidadControles() {
        if (controles == null) return;
        String modo = ajustes.get("controles");
        boolean visible;
        if ("siempre".equals(modo)) visible = true;
        else if ("nunca".equals(modo)) visible = false;
        else visible = !hayMandoFisico();
        controles.setPadVisible(visible);
    }

    private static boolean hayMandoFisico() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && !d.isVirtual() && esMando(d)) return true;
        }
        return false;
    }

    private static boolean esMando(InputDevice d) {
        if (d == null) return false;
        int s = d.getSources();
        return (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }

    // ---------------------------------------------------------------- rendimiento

    /**
     * El juego nunca pasa de 60 FPS: pide a la pantalla (120 Hz adaptable en el S25 Ultra) un modo de 60 Hz.
     * Con VSync (FIFO) eso pone el tope de 60 y la pantalla gasta menos que a 120 Hz.
     */
    /**
     * La pantalla a 60 Hz, o a 120 Hz en el modo de 40 FPS: 40 es un tercio de 120, así cada cuadro dura lo mismo (tres
     * refrescos) y se ve parejo. Si la pantalla no tiene 120 Hz, se queda en 60.
     */
    private void pedirFrecuencia() {
        float hz = "40".equals(ajustes.get("fps")) ? 120f : 60f;
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        android.view.Display display = getWindowManager().getDefaultDisplay();
        android.view.Display.Mode actual = display.getMode();
        boolean encontrado = false;
        for (float buscar : new float[] {hz, 60f}) {
            for (android.view.Display.Mode m : display.getSupportedModes()) {
                if (Math.abs(m.getRefreshRate() - buscar) < 1f && m.getPhysicalWidth() == actual.getPhysicalWidth()
                        && m.getPhysicalHeight() == actual.getPhysicalHeight()) {
                    lp.preferredDisplayModeId = m.getModeId();
                    lp.preferredRefreshRate = buscar;
                    encontrado = true;
                    break;
                }
            }
            if (encontrado) break;
        }
        if (!encontrado) lp.preferredRefreshRate = 60f;
        getWindow().setAttributes(lp);
    }

    /**
     * Con FSR, la imagen final se hace de 720 de alto en vez de la resolución completa de la pantalla, y la amplía el
     * hardware de composición del teléfono, que no gasta GPU. FSR trabaja así sobre menos de la mitad de píxeles.
     */
    private void ajustarSalida() {
        if (mSurface == null || !ajustes.on("salida_720") || "nativa".equals(ajustes.escaladoEfectivo())) return;
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        int largo = Math.max(dm.widthPixels, dm.heightPixels), corto = Math.min(dm.widthPixels, dm.heightPixels);
        if (corto <= 720) return;
        int ancho = Math.round(largo * 720f / corto) & ~1;
        mSurface.getHolder().setFixedSize(ancho, 720);
        Log.i(TAG, "Imagen final " + ancho + "x720 (la pantalla es " + largo + "x" + corto + ")");
    }

    private void aplicarRendimiento() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && pm.isSustainedPerformanceModeSupported()) {
            getWindow().setSustainedPerformanceMode(ajustes.on("sostenido"));
        }
    }

    /** Copia un archivo de assets/ a la carpeta de la app si todavía no existe (el usuario puede editarlo). */
    private void copyAssetIfMissing(String name, File target) {
        if (target.isFile()) {
            return;
        }
        try (InputStream in = getAssets().open(name); FileOutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            Log.i(TAG, "Copiado " + name + " a " + target);
        } catch (Exception e) {
            Log.e(TAG, "No se pudo copiar " + name, e);
        }
    }

    /** Copia un archivo de assets/ si falta o si su contenido cambió. */
    private void copyAssetIfChanged(String name, File target) {
        byte[] data;
        try (InputStream in = getAssets().open(name)) {
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[65536];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buffer.write(chunk, 0, n);
            }
            data = buffer.toByteArray();
        } catch (Exception e) {
            return; // este APK no trae ese archivo
        }
        try {
            if (target.isFile() && target.length() == data.length
                    && java.util.Arrays.equals(java.nio.file.Files.readAllBytes(target.toPath()), data)) {
                return;
            }
            try (FileOutputStream out = new FileOutputStream(target)) {
                out.write(data);
            }
            Log.i(TAG, "Actualizado " + name);
        } catch (Exception e) {
            Log.e(TAG, "No se pudo copiar " + name, e);
        }
    }

    private static File mkdirs(File dir) {
        if (!dir.isDirectory() && !dir.mkdirs()) {
            Log.w(TAG, "No se pudo crear " + dir);
        }
        return dir;
    }
}
