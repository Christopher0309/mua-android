package com.portaliance.mua;

import android.os.Bundle;
import android.system.Os;
import android.util.Log;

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
public class MuaActivity extends SDLActivity {
    private static final String TAG = "MuaPort";

    private File base;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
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
        // Pruebas: arranca directo en la pantalla de título, sin videos de inicio.
        args.add("--mua_skip_intro=true");
        args.add("--fullscreen=true");
        // Muchas GPU móviles no tienen geometry shaders ni fillModeNonSolid; el runtime tiene alternativas.
        args.add("--no-vulkan_require_geometry_shader");
        args.add("--no-vulkan_require_fill_mode_non_solid");
        args.add("--log_level=debug");
        args.add("--log_flush_interval=1");
        return args.toArray(new String[0]);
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

    private static File mkdirs(File dir) {
        if (!dir.isDirectory() && !dir.mkdirs()) {
            Log.w(TAG, "No se pudo crear " + dir);
        }
        return dir;
    }
}
