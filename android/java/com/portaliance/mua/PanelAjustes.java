package com.portaliance.mua;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Menú del port (botón de engranaje o tecla Atrás): gráficos, rendimiento y controles. */
final class PanelAjustes extends FrameLayout {
    interface Acciones {
        void editarControles();
        void aplicarControles();
        void reiniciarJuego();
        void cerrarPanel();
        void exportarPartidas();
        void aplicarTrucos();
        /** Cambia entre el panel de ajustes y el de trucos. */
        void abrirPanel(boolean trucos);
        void importarPartidas();
        Actualizador actualizador();
    }

    private static final int CYAN = 0xFF3FE0FF, GOLD = 0xFFF2C14E, TEXTO = 0xFFE6F7FF, TENUE = 0xFF8AA7B4;

    private final Ajustes ajustes;
    private final Acciones acciones;
    private final String firmaInicial;
    private final float dp;
    private final TextView aviso;
    private final List<Runnable> refrescos = new ArrayList<>();

    PanelAjustes(Context context, Ajustes ajustes, TouchControlsView controles, Acciones acciones, boolean trucos) {
        super(context);
        this.ajustes = ajustes;
        this.acciones = acciones;
        this.firmaInicial = ajustes.firmaJuego();
        dp = getResources().getDisplayMetrics().density;
        setBackgroundColor(0xB0000000);
        setClickable(true);
        setOnClickListener(v -> acciones.cerrarPanel());

        LinearLayout tarjeta = new LinearLayout(context);
        tarjeta.setOrientation(LinearLayout.VERTICAL);
        tarjeta.setClickable(true);
        tarjeta.setPadding(px(20), px(14), px(20), px(14));
        GradientDrawable fondo = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0xF2102230, 0xF2060E14});
        fondo.setCornerRadius(px(14));
        fondo.setStroke(px(2), CYAN);
        tarjeta.setBackground(fondo);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(620), LayoutParams.MATCH_PARENT);
        lp.gravity = Gravity.CENTER;
        lp.setMargins(0, px(14), 0, px(14));
        addView(tarjeta, lp);

        TextView titulo = texto(trucos ? "TRUCOS" : "AJUSTES DEL PORT", 20, trucos ? GOLD : CYAN, true);
        titulo.setLetterSpacing(0.12f);
        tarjeta.addView(titulo);

        ScrollView scroll = new ScrollView(context);
        LinearLayout lista = new LinearLayout(context);
        lista.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(lista);
        tarjeta.addView(scroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        if (trucos) {
            construirTrucos(lista);
        } else {
        seccion(lista, "IDIOMA");
        opciones(lista, "Textos del juego",
                "Menús, misiones, diálogos y subtítulos. Las voces siguen en inglés.",
                "idioma", Ajustes.IDIOMA);

        seccion(lista, "GRÁFICOS");
        opciones(lista, "Límite de FPS", "30 es el ritmo original del juego; 60 es más fluido y gasta más batería. 60 adaptable baja a 30 mientras el teléfono está caliente; 60 estable se queda en 60 y, para aguantarlo, dibuja en Rendimiento.",
                "fps", Ajustes.FPS);
        interruptor(lista, "Contador de FPS", "Muestra los FPS y el tiempo por cuadro en una esquina.", "contador");
        opciones(lista, "Relación de aspecto", "Pantalla completa dibuja en 21:9 para llenar el teléfono sin barras.",
                "aspecto", Ajustes.ASPECTO);
        opciones(lista, "Resolución (AMD FSR)",
                "Dibuja por debajo de 720p y reescala con nitidez: más FPS y menos calor. Con 60 estable se usa siempre Rendimiento.", "escalado",
                Ajustes.ESCALADO);
        opciones(lista, "Filtro de texturas", "Nitidez de las texturas en ángulo (anisotrópico).", "aniso",
                Ajustes.ANISO);
        interruptor(lista, "Sincronización vertical", "Evita cortes en la imagen.", "vsync");
        interruptor(lista, "Texto y botones en HD", "Reconstruye textos e iconos del juego en alta resolución.",
                "texto_hd");

        seccion(lista, "RENDIMIENTO");
        interruptor(lista, "Compilar shaders en segundo plano",
                "Evita tirones la primera vez que aparece un efecto (puede faltar algo un instante).",
                "shaders_async");
        interruptor(lista, "Rendimiento sostenido",
                "Pide al sistema velocidades estables para partidas largas (algo menos de pico, menos calor).",
                "sostenido");
        interruptor(lista, "Registro detallado", "Solo para diagnosticar problemas: escribe más en el log.",
                "log_detallado");

        seccion(lista, "CONTROLES TÁCTILES");
        opciones(lista, "Mostrar controles", null, "controles", Ajustes.CONTROLES);
        interruptor(lista, "Vibración al tocar", null, "vibracion");
        TextView opac = texto("Opacidad", 15, TEXTO, true);
        opac.setPadding(0, px(10), 0, 0);
        lista.addView(opac);
        SeekBar barra = new SeekBar(context);
        barra.setMax(80);
        barra.setProgress(Math.round(controles.opacity() * 100) - 20);
        barra.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) controles.setOpacity((p + 20) / 100f);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        lista.addView(barra);

        seccion(lista, "PARTIDAS");
        TextView ayudaPartidas = texto("Guarda tus partidas y logros en un .zip (Descargas, Drive…) para no "
                + "perderlas al reinstalar o cambiar de teléfono.", 13, TENUE, false);
        lista.addView(ayudaPartidas);
        LinearLayout filaPartidas = new LinearLayout(context);
        filaPartidas.setGravity(Gravity.CENTER);
        filaPartidas.setPadding(0, px(6), 0, px(4));
        filaPartidas.addView(boton("Exportar partidas", false, v -> acciones.exportarPartidas()));
        filaPartidas.addView(boton("Importar partidas", false, v -> acciones.importarPartidas()));
        lista.addView(filaPartidas);

        construirActualizaciones(lista);
        }

        aviso = texto("", 13, GOLD, false);
        aviso.setPadding(0, px(6), 0, px(4));
        tarjeta.addView(aviso);

        LinearLayout botones = new LinearLayout(context);
        botones.setGravity(Gravity.CENTER);
        if (trucos) {
            botones.addView(boton("Ajustes", false, v -> acciones.abrirPanel(false)));
            botones.addView(boton("Volver al juego", true, v -> acciones.cerrarPanel()));
            tarjeta.addView(botones);
            actualizarAviso();
            return;
        }
        botones.addView(boton("Trucos", false, v -> acciones.abrirPanel(true)));
        botones.addView(boton("Editar controles", false, v -> acciones.editarControles()));
        botones.addView(boton("Reiniciar y aplicar", true, v -> acciones.reiniciarJuego()));
        botones.addView(boton("Volver al juego", false, v -> acciones.cerrarPanel()));
        tarjeta.addView(botones);
        actualizarAviso();
    }

    /** El apartado de trucos: los del port (cheats.cpp), que se aplican al instante. */
    private void construirTrucos(LinearLayout lista) {
        lista.addView(texto("Se aplican al instante, sin reiniciar, y se recuerdan para la próxima vez.", 13, TENUE,
                false));
        seccion(lista, "HÉROES");
        interruptor(lista, "Vida infinita", "Tus héroes no pierden vida.", "truco_vida");
        interruptor(lista, "Energía infinita", "Poderes sin gastar energía.", "truco_energia");
        interruptor(lista, "Turbo de ataque", "Mantén pulsado Atacar para golpear sin parar.", "truco_turbo");
        seccion(lista, "PROGRESO");
        opciones(lista, "Créditos de S.H.I.E.L.D.", "Multiplica los créditos que ganas.", "truco_creditos",
                Ajustes.CREDITOS);
    }

    /** Versión instalada, la publicada en GitHub y los botones para buscar e instalar (Actualizador.java). */
    private void construirActualizaciones(LinearLayout lista) {
        Actualizador act = acciones.actualizador();
        seccion(lista, "ACTUALIZACIONES");
        TextView versiones = texto("", 15, TEXTO, true);
        versiones.setPadding(0, px(10), 0, 0);
        lista.addView(versiones);
        TextView estado = texto("", 13, TENUE, false);
        lista.addView(estado);
        TextView notas = texto("", 12, TENUE, false);
        lista.addView(notas);
        LinearLayout fila = new LinearLayout(getContext());
        fila.setGravity(Gravity.CENTER);
        fila.setPadding(0, px(6), 0, px(4));
        TextView buscar = boton("Buscar actualización", false, v -> act.buscar(null));
        TextView actualizar = boton("Actualizar", true, v -> act.actualizar());
        TextView llave = boton("Llave de GitHub", false, v -> pedirLlave(act));
        fila.addView(buscar);
        fila.addView(actualizar);
        fila.addView(llave);
        lista.addView(fila);
        Runnable refresco = () -> {
            versiones.setText("Instalada: " + act.instalada + "   ·   Disponible: "
                    + (act.disponible == null ? "—" : act.disponible));
            String m = act.mensaje;
            if (m.isEmpty()) {
                m = act.tieneLlave() ? "Toca «Buscar actualización» para ver si hay una versión nueva."
                        : "Para recibir actualizaciones, pega primero la llave de GitHub (solo lectura).";
            }
            estado.setText(m);
            estado.setTextColor(act.hayNueva() ? GOLD : TENUE);
            boolean verNotas = act.hayNueva() && !act.notas.isEmpty();
            notas.setText(verNotas ? "Novedades: " + act.notas : "");
            notas.setVisibility(verNotas ? VISIBLE : GONE);
            actualizar.setVisibility(act.hayNueva() ? VISIBLE : GONE);
            buscar.setEnabled(!act.trabajando);
            actualizar.setEnabled(!act.trabajando);
            buscar.setAlpha(act.trabajando ? 0.5f : 1f);
            actualizar.setAlpha(act.trabajando ? 0.5f : 1f);
            llave.setText(act.tieneLlave() ? "Cambiar llave" : "Llave de GitHub");
        };
        refresco.run();
        refrescos.add(refresco);
        act.setOyente(() -> { for (Runnable r : refrescos) r.run(); });
    }

    private void pedirLlave(Actualizador act) {
        android.widget.EditText campo = new android.widget.EditText(getContext());
        campo.setHint("github_pat_…");
        campo.setSingleLine(true);
        campo.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new android.app.AlertDialog.Builder(getContext())
                .setTitle("Llave de GitHub")
                .setMessage("En GitHub: Settings › Developer settings › Fine-grained tokens › Generate new token. "
                        + "Repository access: solo «" + Actualizador.REPO.substring(Actualizador.REPO.indexOf('/') + 1)
                        + "». Permissions › Contents: Read-only. Copia la llave y pégala aquí; solo se guarda en "
                        + "este teléfono.")
                .setView(campo)
                .setPositiveButton("Guardar y buscar", (d, w) -> {
                    String s = campo.getText().toString().trim();
                    if (s.isEmpty()) return;
                    ajustes.set(Actualizador.LLAVE, s);
                    act.buscar(null);
                })
                .setNeutralButton("Borrar llave", (d, w) -> {
                    ajustes.set(Actualizador.LLAVE, "");
                    act.mensaje = "";
                    for (Runnable r : refrescos) r.run();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void seccion(LinearLayout lista, String nombre) {
        TextView t = texto(nombre, 13, GOLD, true);
        t.setLetterSpacing(0.15f);
        t.setPadding(0, px(16), 0, px(2));
        lista.addView(t);
        View linea = new View(getContext());
        linea.setBackgroundColor(0x663FE0FF);
        lista.addView(linea, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(1)));
    }

    private void opciones(LinearLayout lista, String nombre, String ayuda, String key, String[][] valores) {
        encabezado(lista, nombre, ayuda);
        HorizontalScrollView hs = new HorizontalScrollView(getContext());
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout fila = new LinearLayout(getContext());
        hs.addView(fila);
        List<TextView> chips = new ArrayList<>();
        for (String[] v : valores) {
            TextView chip = texto(v[1], 14, TEXTO, true);
            chip.setPadding(px(14), px(7), px(14), px(7));
            chip.setOnClickListener(x -> {
                ajustes.set(key, v[0]);
                cambio(key);
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT,
                    LayoutParams.WRAP_CONTENT);
            p.setMargins(0, px(4), px(8), px(2));
            fila.addView(chip, p);
            chips.add(chip);
        }
        Runnable refresco = () -> {
            String actual = ajustes.get(key);
            for (int i = 0; i < valores.length; i++) estiloChip(chips.get(i), valores[i][0].equals(actual));
        };
        refresco.run();
        refrescos.add(refresco);
        lista.addView(hs);
    }

    private void interruptor(LinearLayout lista, String nombre, String ayuda, String key) {
        LinearLayout fila = new LinearLayout(getContext());
        fila.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout textos = new LinearLayout(getContext());
        textos.setOrientation(LinearLayout.VERTICAL);
        encabezado(textos, nombre, ayuda);
        fila.addView(textos, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView chip = texto("", 14, TEXTO, true);
        chip.setPadding(px(16), px(7), px(16), px(7));
        chip.setOnClickListener(x -> {
            ajustes.set(key, !ajustes.on(key));
            cambio(key);
        });
        fila.addView(chip);
        Runnable refresco = () -> {
            boolean on = ajustes.on(key);
            chip.setText(on ? "Sí" : "No");
            estiloChip(chip, on);
        };
        refresco.run();
        refrescos.add(refresco);
        lista.addView(fila);
    }

    private void encabezado(LinearLayout padre, String nombre, String ayuda) {
        TextView t = texto(nombre, 15, TEXTO, true);
        t.setPadding(0, px(10), 0, 0);
        padre.addView(t);
        if (ayuda != null) padre.addView(texto(ayuda, 12, TENUE, false));
    }

    private void cambio(String key) {
        for (Runnable r : refrescos) r.run();
        if (key.equals("controles") || key.equals("vibracion") || key.equals("sostenido")) {
            acciones.aplicarControles();
        }
        if (key.startsWith("truco_")) acciones.aplicarTrucos();
        actualizarAviso();
    }

    private void actualizarAviso() {
        boolean pendiente = !ajustes.firmaJuego().equals(firmaInicial);
        aviso.setText(pendiente ? "Los cambios de gráficos se aplican al reiniciar el juego (la partida guardada se conserva; lo no guardado se pierde)." : "");
        aviso.setVisibility(pendiente ? VISIBLE : GONE);
    }

    private void estiloChip(TextView chip, boolean activo) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(px(16));
        g.setColor(activo ? 0xFF1B6F84 : 0xFF0D1B24);
        g.setStroke(px(activo ? 2 : 1), activo ? CYAN : 0xFF2E4B58);
        chip.setBackground(g);
        chip.setTextColor(activo ? Color.WHITE : TENUE);
    }

    private TextView boton(String nombre, boolean principal, OnClickListener click) {
        TextView b = texto(nombre, 14, principal ? 0xFF081218 : TEXTO, true);
        b.setPadding(px(16), px(10), px(16), px(10));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(px(10));
        g.setColor(principal ? GOLD : 0xFF0D1B24);
        g.setStroke(px(1), principal ? GOLD : CYAN);
        b.setBackground(g);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT);
        p.setMargins(px(6), px(6), px(6), 0);
        b.setLayoutParams(p);
        return b;
    }

    private TextView texto(String s, int sp, int color, boolean negrita) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (negrita) t.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        return t;
    }

    private int px(float v) { return Math.round(v * dp); }
}
