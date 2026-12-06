package com.portaliance.mua;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.List;

/**
 * Ajustes del port, guardados en el teléfono. Los gráficos y el rendimiento se pasan al juego como
 * argumentos al arrancar (necesitan reiniciar); los de controles se aplican al momento.
 */
final class Ajustes {
    // Opciones de cada ajuste: valor guardado y texto que ve el usuario.
    static final String[][] FPS = {{"30", "30 (normal)"}, {"40", "40 (fresco)"}, {"60a", "60 adaptable"},
            {"60e", "60 estable"}, {"60", "60 (máximo)"}};
    static final String[][] ASPECTO = {{"16:9", "16:9 (original)"}, {"21:9", "Pantalla completa"}};
    static final String[][] ESCALADO = {{"nativa", "Nativa 720p"}, {"calidad", "Calidad"},
            {"equilibrado", "Equilibrado"}, {"rendimiento", "Rendimiento"}};
    static final String[][] ANTIALIAS = {{"2x", "2x (original)"}, {"no", "No"}};
    static final String[][] TEXTURAS = {{"alta", "Altas (original)"}, {"media", "Medias"}, {"baja", "Bajas"}};
    static final String[][] SOMBRAS = {{"todas", "Todas (original)"}, {"una", "Solo la principal"},
            {"no", "No"}};
    static final String[][] ANISO = {{"0", "No"}, {"1", "2x"}, {"2", "4x"}, {"3", "8x"}, {"4", "16x"}};
    static final String[][] CONTROLES = {{"auto", "Auto (ocultar con mando)"}, {"siempre", "Siempre"},
            {"nunca", "Nunca"}};
    // Idiomas del juego: los dos que trae el disco de EE. UU.
    static final String[][] CREDITOS = {{"0", "Normal"}, {"2", "x2"}, {"5", "x5"}, {"10", "x10"}};
    static final String[][] IDIOMA = {{"eng", "English"}, {"ita", "Italiano"}};

    private final SharedPreferences prefs;
    private final String idiomaSistema;

    Ajustes(Context context) {
        prefs = context.getSharedPreferences("ajustes", Context.MODE_PRIVATE);
        String lang = java.util.Locale.getDefault().getLanguage();
        idiomaSistema = "it".equals(lang) ? "ita" : "eng";
    }

    String get(String key) {
        return prefs.getString(key, defecto(key));
    }

    boolean on(String key) {
        return prefs.getBoolean(key, defectoBool(key));
    }

    void set(String key, String value) { prefs.edit().putString(key, value).apply(); }

    void set(String key, boolean value) { prefs.edit().putBoolean(key, value).apply(); }

    private String defecto(String key) {
        switch (key) {
            case "idioma": return idiomaSistema;
            case "fps": return "30";
            case "aspecto": return "16:9";
            case "escalado": return "nativa";
            case "aniso": return "2";
            case "antialias": return "2x";
            case "texturas": return "alta";
            case "sombras": return "todas";
            case "controles": return "auto";
            case "truco_creditos": return "0";
            default: return "";
        }
    }

    private static boolean defectoBool(String key) {
        switch (key) {
            case "contador":
            case "vsync":
            case "shaders_async":
            case "texto_hd":
            case "vibracion":
                return true;
            default:
                return false; // sostenido, log_detallado
        }
    }

    /** Lo que guarda una "firma" de los ajustes que requieren reiniciar el juego. */
    String firmaJuego() {
        return get("idioma") + get("fps") + get("aspecto") + get("escalado") + get("aniso") + get("antialias") + get("texturas") + get("sombras") + on("contador") + on("vsync")
                + on("shaders_async") + on("texto_hd") + on("log_detallado");
    }

    /**
     * Argumentos del runtime (cvars) para estos ajustes. {@code tablas}: carpeta con las tablas de traducción;
     * {@code cache}: carpeta donde el juego guarda el paquete de idioma que genera la primera vez.
     */
    void agregarArgumentos(List<String> args, java.io.File tablas, java.io.File cache) {
        String idioma = get("idioma");
        java.io.File tabla = new java.io.File(tablas, idioma + ".tsv");
        boolean enDisco = "eng".equals(idioma) || "ita".equals(idioma);
        if (!enDisco && !tabla.isFile()) {
            idioma = "eng"; // sin tabla no hay textos: el juego se quedaría sin fuente para ese idioma
        }
        args.add("--mua_language=" + idioma);
        if (!enDisco && tabla.isFile()) {
            args.add("--mua_language_table=" + tabla.getAbsolutePath());
            args.add("--mua_language_dir=" + new java.io.File(cache, "idioma/" + idioma).getAbsolutePath());
        }
        // "60a": 60 que baja solo a 30 con el teléfono caliente o perdiendo cuadros (frame_limiter.cpp).
        // "60e": 60 fijos; dibuja con FSR Rendimiento para que la GPU aguante 60 aunque el teléfono se caliente.
        String fps = get("fps");
        boolean adaptable = "60a".equals(fps);
        boolean estable = "60e".equals(fps);
        args.add("--mua_frame_rate=" + (adaptable || estable ? "60" : fps));
        args.add("--mua_adaptive_fps=" + adaptable);
        args.add("--mua_show_frame_counter=" + on("contador"));
        args.add("--mua_aspect_ratio=" + get("aspecto"));
        String escalado = escaladoEfectivo();
        if ("nativa".equals(escalado)) {
            args.add("--mua_upscaler=off");
        } else {
            // AMD FSR 1: dibuja por debajo de 720p y reescala con nitidez (barato en GPU móvil).
            args.add("--mua_upscaler=fsr");
            args.add("--mua_upscale_quality=" + ("calidad".equals(escalado) ? "quality"
                    : "equilibrado".equals(escalado) ? "balanced" : "performance"));
        }
        args.add("--anisotropic_override=" + get("aniso"));
        // Luces que proyectan sombra (guest_shadows.cpp): el juego dibuja un mapa de sombras por cada una.
        String sombras = get("sombras");
        args.add("--mua_shadow_lights=" + ("no".equals(sombras) ? "0" : "una".equals(sombras) ? "1" : "-1"));
        args.add("--vsync=" + on("vsync"));
        // No forzar FIFO: con FIFO, un cuadro de 17-19 ms espera al siguiente refresco y el gameplay en modo 60
        // caía a 31 FPS. MAILBOX no bloquea; el tope de 60 lo pone el limitador del host (frame_limiter.h).
        if (on("vsync")) {
            args.add("--vulkan_allow_present_mode_immediate=false"); // sin cortes en la imagen
        }
        args.add("--async_shader_compilation=" + on("shaders_async"));
        args.add("--mua_hd_text=" + on("texto_hd"));
        args.add("--log_level=" + (on("log_detallado") ? "debug" : "info"));
    }

    /**
     * alchemy.ini (ajustes gráficos del motor del juego, sección [GFX]) según el antialiasing y las texturas elegidos.
     * Se escribe en la copia del juego de la app antes de arrancar; el original queda en alchemy.ini.original.
     *   multiSampleType: 1 = 2x MSAA (lo que trae el juego), 0 = sin antialiasing.
     *   textureReductionFactor / prefer16BitTextures: texturas a menor tamaño y de 16 bits.
     */
    void prepararAlchemyIni(java.io.File juego) {
        java.io.File ini = new java.io.File(juego, "alchemy.ini");
        java.io.File original = new java.io.File(juego, "alchemy.ini.original");
        try {
            if (!original.isFile()) {
                if (!ini.isFile()) return;
                java.nio.file.Files.copy(ini.toPath(), original.toPath());
            }
            String texturas = get("texturas");
            if (!"no".equals(get("antialias")) && "alta".equals(texturas)) {
                // Todo como trae el juego: el archivo original, idéntico.
                java.nio.file.Files.copy(original.toPath(), ini.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return;
            }
            String texto = new String(java.nio.file.Files.readAllBytes(original.toPath()),
                    java.nio.charset.StandardCharsets.ISO_8859_1);
            StringBuilder gfx = new StringBuilder("[GFX]\r\n");
            gfx.append("multiSampleType = ").append("no".equals(get("antialias")) ? "0" : "1").append("\r\n");
            if (!"alta".equals(texturas)) {
                gfx.append("textureReductionFactor = ").append("baja".equals(texturas) ? "2" : "1").append("\r\n");
            }
            if ("baja".equals(texturas)) gfx.append("prefer16BitTextures = true\r\n");
            StringBuilder salida = new StringBuilder();
            boolean enGfx = false;
            for (String linea : texto.split("\r?\n", -1)) {
                String t = linea.trim();
                if (t.startsWith("[")) {
                    enGfx = t.equalsIgnoreCase("[GFX]");
                    salida.append(enGfx ? gfx : linea + "\r\n");
                    continue;
                }
                String clave = t.contains("=") ? t.substring(0, t.indexOf('=')).trim().toLowerCase(java.util.Locale.ROOT)
                        : "";
                if (enGfx && (clave.equals("multisampletype") || clave.equals("texturereductionfactor")
                        || clave.equals("prefer16bittextures"))) {
                    continue;
                }
                if (!linea.isEmpty()) salida.append(linea).append("\r\n");
            }
            java.nio.file.Files.write(ini.toPath(), salida.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        } catch (java.io.IOException e) {
            android.util.Log.w("MUA", "alchemy.ini", e);
        }
    }

    /**
     * El escalado con el que arranca el juego. "60 estable" dibuja en Rendimiento: medido en el S25 Ultra caliente
     * (GPU limitada a 525-734 MHz), Calidad y Equilibrado caen a 50-57 FPS y Rendimiento aguanta 60.
     */
    String escaladoEfectivo() {
        return "60e".equals(get("fps")) ? "rendimiento" : get("escalado");
    }
}
