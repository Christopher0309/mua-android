package com.portaliance.mua;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Mando táctil de MUA: un mando de Xbox 360 completo dibujado con iconos de las acciones del juego
 * (pantalla Opciones > Controller Layout):
 *   A atacar · B golpe fuerte · X usar/agarrar · Y saltar · RT (mantener) poderes · LT aliados · LB bloquear
 *   RB mover mapa · R3 mapa · Back detalles del héroe · Start pausa · cruceta cambiar de héroe
 *   stick izquierdo = movimiento (flotante) · arrastrar en la mitad derecha = cámara (stick derecho)
 *
 * PODER (RT): mantenerlo funciona como en el mando; un toque corto lo deja "armado" hasta el siguiente
 * botón A/B/X/Y, para lanzar un poder con un solo dedo. Mientras está activo, A/B/X/Y muestran rayos.
 *
 * El estado se envía como XInput al dispositivo táctil del SDK (touch_gamepad_jni.cpp).
 * Los iconos son originales, dibujados con Path; la distribución se edita arrastrando y se guarda.
 */
public final class TouchControlsView extends View {
    static native void nativeSetTouchState(int buttons, int leftX, int leftY, int rightX, int rightY,
                                           int leftTrigger, int rightTrigger);

    static final int DPAD_UP = 0x0001, DPAD_DOWN = 0x0002, DPAD_LEFT = 0x0004, DPAD_RIGHT = 0x0008;
    static final int START = 0x0010, BACK = 0x0020, R3 = 0x0080, LB = 0x0100, RB = 0x0200;
    static final int A = 0x1000, B = 0x2000, X = 0x4000, Y = 0x8000;
    static final int FACE = A | B | X | Y;

    private static final int K_BUTTON = 0, K_POWER = 1, K_ALLIES = 2, K_DPAD = 3, K_STICK = 4, K_MENU = 5;
    private static final int I_FIST = 0, I_BURST = 1, I_HAND = 2, I_JUMP = 3, I_BOLT = 4, I_SHIELD = 5,
            I_ALLIES = 6, I_MAP = 7, I_MAP_SCROLL = 8, I_PAUSE = 9, I_HERO = 10, I_GEAR = 11, I_HEAD = 12;
    private static final int AX_LEFT = 0, AX_RIGHT = 1, AX_CENTER = 2, AY_TOP = 0, AY_BOTTOM = 1;

    // Paleta: HUD holográfico cian de los menús del juego + los colores de cada botón del mando.
    static final int CYAN = 0xFF3FE0FF, GREEN = 0xFF5BD94A, RED = 0xFFF0453A, BLUE = 0xFF3D8DFF,
            YELLOW = 0xFFF7C531, PURPLE = 0xFFB46BFF, ORANGE = 0xFFFF9A3C, STEEL = 0xFF8FD8FF, GOLD = 0xFFF2C14E;

    interface Host {
        void onMenuRequested();
        boolean vibrationEnabled();
        void onEditingChanged(boolean editing);
    }

    static final class Control {
        final String id, label, letter;
        final int kind, mask, icon, accent, ax, ay;
        final float dx, dy, rdp;
        float offX, offY;      // desplazamiento elegido por el usuario (dp)
        float cx, cy, r;       // en píxeles
        int pointer = -1;
        int dpadMask;
        RadialGradient fill;

        Control(String id, int kind, int mask, int icon, int accent, String label, String letter,
                int ax, float dx, int ay, float dy, float rdp) {
            this.id = id; this.kind = kind; this.mask = mask; this.icon = icon; this.accent = accent;
            this.label = label; this.letter = letter; this.ax = ax; this.dx = dx; this.ay = ay; this.dy = dy;
            this.rdp = rdp;
        }

        boolean pressed() { return pointer != -1; }
    }

    private final List<Control> controls = new ArrayList<>();
    private final Map<Integer, Control> byPointer = new HashMap<>();
    private final Control stick, dpad, power;
    private final SharedPreferences prefs;
    private final float dp;
    private Host host;

    // Stick de movimiento flotante y zona de cámara.
    private float stickX, stickY, knobX, knobY;
    private int cameraPointer = -1;
    private float camOriginX, camOriginY, camX, camY;

    // PODER armado con un toque corto.
    private boolean powerLatched;
    private long powerDownAt;
    private boolean faceUsedDuringPower;

    private boolean padVisible = true;
    private boolean editing;
    private Control selected;
    private float editLastX, editLastY;
    private float scale = 1f;
    private float opacity = 0.85f;
    private final RectF[] toolbar = new RectF[5];
    private static final String[] TOOLBAR = {"Tamaño −", "Tamaño +", "Restablecer", "Ocultar/mostrar", "Listo"};

    private int lastButtons = -1, lastLx, lastLy, lastRx, lastRy, lastLt, lastRt;

    private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint detailP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dashP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path[] icons = new Path[13];
    private final Path[] iconDetails = new Path[13];
    private final RectF tmpRect = new RectF();

    public TouchControlsView(Context context) {
        super(context);
        dp = context.getResources().getDisplayMetrics().density;
        prefs = context.getSharedPreferences("controles", Context.MODE_PRIVATE);
        setHapticFeedbackEnabled(true);

        // Grupo derecho en diamante, como el mando: Y arriba, A abajo, X izquierda, B derecha.
        controls.add(new Control("a", K_BUTTON, A, I_FIST, GREEN, "ATACAR", "A", AX_RIGHT, -142, AY_BOTTOM, -60, 37));
        controls.add(new Control("b", K_BUTTON, B, I_BURST, RED, "GOLPE", "B", AX_RIGHT, -78, AY_BOTTOM, -122, 31));
        controls.add(new Control("x", K_BUTTON, X, I_HAND, BLUE, "USAR", "X", AX_RIGHT, -206, AY_BOTTOM, -122, 31));
        controls.add(new Control("y", K_BUTTON, Y, I_JUMP, YELLOW, "SALTAR", "Y", AX_RIGHT, -142, AY_BOTTOM, -184, 31));
        power = new Control("rt", K_POWER, 0, I_BOLT, PURPLE, "PODERES", "RT", AX_RIGHT, -272, AY_BOTTOM, -66, 30);
        controls.add(power);
        controls.add(new Control("lb", K_BUTTON, LB, I_SHIELD, STEEL, "BLOQUEAR", "LB", AX_RIGHT, -280, AY_BOTTOM, -168, 27));
        controls.add(new Control("lt", K_ALLIES, 0, I_ALLIES, ORANGE, "ALIADOS", "LT", AX_RIGHT, -58, AY_BOTTOM, -236, 25));
        controls.add(new Control("r3", K_BUTTON, R3, I_MAP, CYAN, "MAPA", "R3", AX_RIGHT, -44, AY_TOP, 84, 22));
        controls.add(new Control("rb", K_BUTTON, RB, I_MAP_SCROLL, CYAN, "MOVER MAPA", "RB", AX_RIGHT, -108, AY_TOP, 84, 22));
        controls.add(new Control("back", K_BUTTON, BACK, I_HERO, CYAN, "HÉROE", null, AX_CENTER, -44, AY_TOP, 30, 20));
        controls.add(new Control("start", K_BUTTON, START, I_PAUSE, CYAN, "PAUSA", null, AX_CENTER, 44, AY_TOP, 30, 20));
        controls.add(new Control("menu", K_MENU, 0, I_GEAR, CYAN, null, null, AX_LEFT, 30, AY_TOP, 30, 18));
        dpad = new Control("dpad", K_DPAD, 0, I_HEAD, CYAN, "EQUIPO", null, AX_LEFT, 74, AY_TOP, 128, 50);
        controls.add(dpad);
        stick = new Control("stick", K_STICK, 0, 0, CYAN, null, null, AX_LEFT, 215, AY_BOTTOM, -108, 62);
        controls.add(stick);

        strokeP.setStyle(Paint.Style.STROKE);
        iconP.setStyle(Paint.Style.FILL);
        iconP.setColor(0xFFF4FBFF);
        detailP.setStyle(Paint.Style.STROKE);
        detailP.setStrokeCap(Paint.Cap.ROUND);
        detailP.setStrokeJoin(Paint.Join.ROUND);
        textP.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        textP.setTextAlign(Paint.Align.CENTER);
        dashP.setStyle(Paint.Style.STROKE);
        dashP.setColor(CYAN);
        dashP.setStrokeWidth(1.5f * dp);
        dashP.setPathEffect(new DashPathEffect(new float[] {6 * dp, 5 * dp}, 0));
        buildIcons();
        load();
    }

    void setHost(Host host) { this.host = host; }

    /** Con un mando físico conectado solo queda visible el botón de menú. */
    void setPadVisible(boolean visible) {
        if (padVisible == visible) return;
        padVisible = visible;
        releaseAll();
        invalidate();
    }

    void setOpacity(float value) {
        opacity = Math.max(0.2f, Math.min(1f, value));
        prefs.edit().putFloat("opacidad", opacity).apply();
        invalidate();
    }

    float opacity() { return opacity; }

    void startEditing() {
        editing = true;
        if (host != null) host.onEditingChanged(true);
        selected = null;
        releaseAll();
        invalidate();
    }

    boolean isEditing() { return editing; }

    void resetLayout() {
        for (Control c : controls) { c.offX = 0; c.offY = 0; }
        scale = 1f;
        save();
        layoutControls();
        invalidate();
    }

    // ---------------------------------------------------------------- distribución

    private void load() {
        scale = prefs.getFloat("escala", 1f);
        opacity = prefs.getFloat("opacidad", 0.85f);
        for (Control c : controls) {
            c.offX = prefs.getFloat(c.id + "_x", 0);
            c.offY = prefs.getFloat(c.id + "_y", 0);
        }
    }

    private void save() {
        SharedPreferences.Editor e = prefs.edit();
        e.putFloat("escala", scale);
        for (Control c : controls) {
            e.putFloat(c.id + "_x", c.offX);
            e.putFloat(c.id + "_y", c.offY);
        }
        e.apply();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        layoutControls();
    }

    private void layoutControls() {
        int w = getWidth(), h = getHeight();
        if (w == 0) return;
        for (Control c : controls) {
            float bx = c.ax == AX_LEFT ? 0 : c.ax == AX_RIGHT ? w : w / 2f;
            float by = c.ay == AY_TOP ? 0 : h;
            c.r = c.rdp * dp * scale;
            c.cx = clamp(bx + (c.dx + c.offX) * dp, c.r, w - c.r);
            c.cy = clamp(by + (c.dy + c.offY) * dp, c.r, h - c.r);
            c.fill = new RadialGradient(c.cx, c.cy - c.r * 0.35f, c.r * 1.25f,
                    new int[] {0xE0263A48, 0xE00B161E, 0xF0050B10}, new float[] {0f, 0.7f, 1f},
                    Shader.TileMode.CLAMP);
        }
        stickX = knobX = stick.cx;
        stickY = knobY = stick.cy;
        float bw = 112 * dp, bh = 34 * dp, gap = 8 * dp;
        float total = toolbar.length * bw + (toolbar.length - 1) * gap;
        float x = (w - total) / 2f, y = h / 2f - bh / 2f;
        for (int i = 0; i < toolbar.length; i++) {
            toolbar[i] = new RectF(x, y, x + bw, y + bh);
            x += bw + gap;
        }
    }

    // ---------------------------------------------------------------- toque

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (editing) return editTouch(ev);
        final int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int i = ev.getActionIndex();
                pointerDown(ev.getPointerId(i), ev.getX(i), ev.getY(i));
                break;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < ev.getPointerCount(); i++) {
                    pointerMove(ev.getPointerId(i), ev.getX(i), ev.getY(i));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int i = ev.getActionIndex();
                pointerUp(ev.getPointerId(i));
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                releaseAll();
                break;
        }
        sendState();
        invalidate();
        return true;
    }

    private void pointerDown(int id, float x, float y) {
        Control hit = hitTest(x, y);
        if (hit != null && hit.kind == K_MENU) {
            if (host != null) post(host::onMenuRequested);
            return;
        }
        if (!padVisible) return;
        if (hit != null && hit.kind != K_STICK && hit.pointer == -1) {
            hit.pointer = id;
            byPointer.put(id, hit);
            haptic();
            if (hit.kind == K_POWER) {
                powerDownAt = SystemClock.uptimeMillis();
                faceUsedDuringPower = false;
            } else if ((hit.mask & FACE) != 0 && (power.pressed() || powerLatched)) {
                faceUsedDuringPower = true;
            }
            if (hit.kind == K_DPAD) updateDpad(hit, x, y);
            return;
        }
        int w = getWidth(), h = getHeight();
        if (stick.pointer == -1 && (hit == stick || (x < w * 0.45f && y > h * 0.28f))) {
            // El stick aparece donde se apoya el pulgar (sin salirse de la pantalla).
            stick.pointer = id;
            byPointer.put(id, stick);
            stickX = clamp(x, stick.r, w - stick.r);
            stickY = clamp(y, stick.r, h - stick.r);
            knobX = x;
            knobY = y;
            clampKnob();
            return;
        }
        if (cameraPointer == -1 && x >= w * 0.45f) {
            cameraPointer = id;
            camOriginX = camX = x;
            camOriginY = camY = y;
        }
    }

    private void pointerMove(int id, float x, float y) {
        Control c = byPointer.get(id);
        if (c == stick) {
            knobX = x;
            knobY = y;
            clampKnob();
        } else if (c != null && c.kind == K_DPAD) {
            updateDpad(c, x, y);
        } else if (id == cameraPointer) {
            camX = x;
            camY = y;
        }
    }

    private void pointerUp(int id) {
        Control c = byPointer.remove(id);
        if (c == stick) {
            stick.pointer = -1;
            stickX = knobX = stick.cx;
            stickY = knobY = stick.cy;
        } else if (c != null) {
            c.pointer = -1;
            c.dpadMask = 0;
            if (c.kind == K_POWER) {
                boolean tap = SystemClock.uptimeMillis() - powerDownAt < 260 && !faceUsedDuringPower;
                powerLatched = tap && !powerLatched;
            } else if ((c.mask & FACE) != 0 && powerLatched && faceUsedDuringPower) {
                // El poder ya salió: se desarma al soltar el botón.
                powerLatched = false;
            }
        } else if (id == cameraPointer) {
            cameraPointer = -1;
        }
    }

    private void releaseAll() {
        for (Control c : controls) { c.pointer = -1; c.dpadMask = 0; }
        byPointer.clear();
        cameraPointer = -1;
        powerLatched = false;
        stickX = knobX = stick.cx;
        stickY = knobY = stick.cy;
        sendState();
    }

    private void clampKnob() {
        float dx = knobX - stickX, dy = knobY - stickY;
        float d = (float) Math.hypot(dx, dy), max = stick.r * 0.8f;
        if (d > max) {
            knobX = stickX + dx / d * max;
            knobY = stickY + dy / d * max;
        }
    }

    private void updateDpad(Control c, float x, float y) {
        float dx = x - c.cx, dy = y - c.cy;
        if (Math.hypot(dx, dy) < c.r * 0.22f) {
            c.dpadMask = 0;
            return;
        }
        int m = Math.abs(dx) > Math.abs(dy) ? (dx > 0 ? DPAD_RIGHT : DPAD_LEFT) : (dy > 0 ? DPAD_DOWN : DPAD_UP);
        if (m != c.dpadMask && c.dpadMask != 0) haptic();
        c.dpadMask = m;
    }

    private Control hitTest(float x, float y) {
        Control best = null;
        float bestD = Float.MAX_VALUE;
        for (Control c : controls) {
            if (!padVisible && c.kind != K_MENU) continue;
            float d = (float) Math.hypot(x - c.cx, y - c.cy);
            float reach = c.kind == K_STICK ? c.r : c.r * 1.18f + 4 * dp;
            if (d <= reach && d / c.r < bestD) {
                bestD = d / c.r;
                best = c;
            }
        }
        return best;
    }

    private void haptic() {
        if (host == null || host.vibrationEnabled()) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
    }

    private boolean powerActive() { return power.pressed() || powerLatched; }

    private void sendState() {
        int buttons = 0, lt = 0, rt = 0, lx = 0, ly = 0, rx = 0, ry = 0;
        for (Control c : controls) {
            if (!c.pressed()) continue;
            if (c.kind == K_BUTTON) buttons |= c.mask;
            else if (c.kind == K_DPAD) buttons |= c.dpadMask;
            else if (c.kind == K_ALLIES) lt = 255;
        }
        if (powerActive()) rt = 255;
        if (stick.pressed()) {
            float nx = (knobX - stickX) / (stick.r * 0.8f), ny = (knobY - stickY) / (stick.r * 0.8f);
            lx = axis(nx);
            ly = axis(-ny);
        }
        if (cameraPointer != -1) {
            float range = 70 * dp;
            rx = axis((camX - camOriginX) / range);
            ry = axis(-(camY - camOriginY) / range);
        }
        if (buttons == lastButtons && lx == lastLx && ly == lastLy && rx == lastRx && ry == lastRy
                && lt == lastLt && rt == lastRt) {
            return;
        }
        lastButtons = buttons; lastLx = lx; lastLy = ly; lastRx = rx; lastRy = ry; lastLt = lt; lastRt = rt;
        try {
            nativeSetTouchState(buttons, lx, ly, rx, ry, lt, rt);
        } catch (UnsatisfiedLinkError ignored) {
            // libmain.so todavía no está cargada.
        }
    }

    private static int axis(float v) {
        v = Math.max(-1f, Math.min(1f, v));
        if (Math.abs(v) < 0.08f) return 0;
        return Math.round(v * 32767f);
    }

    // ---------------------------------------------------------------- edición

    private boolean editTouch(MotionEvent ev) {
        float x = ev.getX(), y = ev.getY();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                for (int i = 0; i < toolbar.length; i++) {
                    if (toolbar[i] != null && toolbar[i].contains(x, y)) {
                        toolbarAction(i);
                        return true;
                    }
                }
                selected = null;
                float bestD = Float.MAX_VALUE;
                for (Control c : controls) {
                    float d = (float) Math.hypot(x - c.cx, y - c.cy);
                    if (d <= c.r * 1.3f && d < bestD) { bestD = d; selected = c; }
                }
                editLastX = x;
                editLastY = y;
                break;
            case MotionEvent.ACTION_MOVE:
                if (selected != null) {
                    selected.offX += (x - editLastX) / dp;
                    selected.offY += (y - editLastY) / dp;
                    editLastX = x;
                    editLastY = y;
                    layoutControls();
                }
                break;
            case MotionEvent.ACTION_UP:
                save();
                break;
        }
        invalidate();
        return true;
    }

    private void toolbarAction(int i) {
        switch (i) {
            case 0: scale = Math.max(0.7f, scale - 0.1f); break;
            case 1: scale = Math.min(1.5f, scale + 0.1f); break;
            case 2: resetLayout(); return;
            case 3: setOpacity(opacity > 0.3f ? 0.25f : 0.85f); break;
            case 4:
                editing = false;
                selected = null;
                if (host != null) host.onEditingChanged(false);
                break;
        }
        save();
        layoutControls();
        invalidate();
    }

    // ---------------------------------------------------------------- dibujo

    @Override
    protected void onDraw(Canvas canvas) {
        if (editing) canvas.drawColor(0x66000000);
        int alpha = Math.round((editing ? 1f : opacity) * 255);
        canvas.saveLayerAlpha(null, alpha);
        for (Control c : controls) {
            if (!padVisible && c.kind != K_MENU && !editing) continue;
            switch (c.kind) {
                case K_STICK: drawStick(canvas, c); break;
                case K_DPAD: drawDpad(canvas, c); break;
                default: drawButton(canvas, c); break;
            }
            if (editing) {
                canvas.drawCircle(c.cx, c.cy, c.r * 1.15f, dashP);
                if (c == selected) {
                    strokeP.setColor(GOLD);
                    strokeP.setStrokeWidth(3 * dp);
                    canvas.drawCircle(c.cx, c.cy, c.r * 1.2f, strokeP);
                }
            }
        }
        canvas.restore();
        if (editing) drawToolbar(canvas);
        if (powerLatched) postInvalidateOnAnimation(); // pulso del PODER armado
    }

    private void drawButton(Canvas cv, Control c) {
        boolean pressed = c.pressed() || (c.kind == K_POWER && powerLatched);
        boolean powerFace = (c.mask & FACE) != 0 && powerActive();
        int accent = powerFace ? PURPLE : c.accent;
        float r = pressed ? c.r * 0.93f : c.r;

        // Halo exterior en dos anillos (no depende de filtros de desenfoque).
        float pulse = 0f;
        if (c.kind == K_POWER && powerLatched) {
            pulse = (float) (0.5 + 0.5 * Math.sin(SystemClock.uptimeMillis() / 120.0));
        }
        strokeP.setColor(withAlpha(accent, (int) (40 + 60 * pulse)));
        strokeP.setStrokeWidth(6 * dp);
        cv.drawCircle(c.cx, c.cy, r + 4 * dp, strokeP);
        strokeP.setColor(withAlpha(accent, 90));
        strokeP.setStrokeWidth(2 * dp);
        cv.drawCircle(c.cx, c.cy, r + 1.5f * dp, strokeP);

        fillP.setShader(c.fill);
        cv.drawCircle(c.cx, c.cy, r, fillP);
        fillP.setShader(null);
        if (pressed || powerFace) {
            fillP.setColor(withAlpha(accent, pressed ? 0xB0 : 0x45));
            cv.drawCircle(c.cx, c.cy, r, fillP);
        }
        strokeP.setColor(accent);
        strokeP.setStrokeWidth(2.5f * dp);
        cv.drawCircle(c.cx, c.cy, r, strokeP);

        // Marcas del HUD en el borde (como las líneas de los menús del juego).
        strokeP.setColor(withAlpha(accent, 150));
        strokeP.setStrokeWidth(1.5f * dp);
        tmpRect.set(c.cx - r + 4 * dp, c.cy - r + 4 * dp, c.cx + r - 4 * dp, c.cy + r - 4 * dp);
        cv.drawArc(tmpRect, 200, 50, false, strokeP);
        cv.drawArc(tmpRect, 20, 50, false, strokeP);
        strokeP.setColor(0x40FFFFFF);
        cv.drawArc(tmpRect, 255, 30, false, strokeP);

        drawIcon(cv, powerFace ? I_BOLT : c.icon, c.cx, c.cy, r * 0.56f, accent);

        // Insignia con la letra del mando (A/B/X/Y/LB/RT...).
        if (c.letter != null) {
            float br = Math.max(8 * dp, r * 0.3f);
            float bx = c.cx + r * 0.72f, by = c.cy - r * 0.72f;
            fillP.setColor(0xF0081218);
            cv.drawCircle(bx, by, br, fillP);
            strokeP.setColor(c.accent);
            strokeP.setStrokeWidth(1.5f * dp);
            cv.drawCircle(bx, by, br, strokeP);
            textP.setColor(c.accent);
            textP.setTextSize(br * (c.letter.length() > 1 ? 0.95f : 1.25f));
            textP.setShadowLayer(0, 0, 0, 0);
            cv.drawText(c.letter, bx, by - (textP.ascent() + textP.descent()) / 2f, textP);
        }

        String label = powerFace ? "PODER" : c.label;
        if (label != null) {
            textP.setTextSize(Math.max(8.5f * dp, 10 * dp * scale));
            textP.setColor(0xE6FFFFFF);
            textP.setShadowLayer(3 * dp, 0, 1 * dp, 0xFF000000);
            textP.setLetterSpacing(0.06f);
            float ly = c.ay == AY_TOP && c.cy < c.r * 2.2f ? c.cy + r + 12 * dp : c.cy + r + 13 * dp;
            if (ly > getHeight() - 2 * dp) ly = c.cy - r - 6 * dp;
            cv.drawText(label, c.cx, ly, textP);
            textP.setShadowLayer(0, 0, 0, 0);
            textP.setLetterSpacing(0);
        }
    }

    private void drawStick(Canvas cv, Control c) {
        boolean active = c.pressed();
        float bx = active ? stickX : c.cx, by = active ? stickY : c.cy, r = c.r;
        int baseAlpha = active ? 255 : 110;
        cv.saveLayerAlpha(bx - r * 1.3f, by - r * 1.3f, bx + r * 1.3f, by + r * 1.3f, baseAlpha);
        fillP.setShader(new RadialGradient(bx, by, r, new int[] {0x90102028, 0xC0050B10}, null, Shader.TileMode.CLAMP));
        cv.drawCircle(bx, by, r, fillP);
        fillP.setShader(null);
        strokeP.setColor(withAlpha(CYAN, 60));
        strokeP.setStrokeWidth(7 * dp);
        cv.drawCircle(bx, by, r + 3 * dp, strokeP);
        strokeP.setColor(CYAN);
        strokeP.setStrokeWidth(2.5f * dp);
        cv.drawCircle(bx, by, r, strokeP);
        // Anillo de marcas holográficas.
        strokeP.setStrokeWidth(1.5f * dp);
        for (int i = 0; i < 32; i++) {
            double a = i * Math.PI * 2 / 32;
            float in = i % 4 == 0 ? r * 0.8f : r * 0.87f;
            strokeP.setColor(withAlpha(CYAN, i % 4 == 0 ? 200 : 90));
            cv.drawLine(bx + (float) Math.cos(a) * in, by + (float) Math.sin(a) * in,
                    bx + (float) Math.cos(a) * r * 0.94f, by + (float) Math.sin(a) * r * 0.94f, strokeP);
        }
        // Flechas de dirección.
        fillP.setColor(withAlpha(CYAN, 170));
        for (int i = 0; i < 4; i++) {
            cv.save();
            cv.rotate(i * 90, bx, by);
            Path t = new Path();
            t.moveTo(bx, by - r * 0.7f);
            t.lineTo(bx - r * 0.09f, by - r * 0.58f);
            t.lineTo(bx + r * 0.09f, by - r * 0.58f);
            t.close();
            cv.drawPath(t, fillP);
            cv.restore();
        }
        // Palanca con aro dorado y emblema hexagonal.
        float kx = active ? knobX : bx, ky = active ? knobY : by, kr = r * 0.44f;
        fillP.setShader(new RadialGradient(kx, ky - kr * 0.4f, kr * 1.3f,
                new int[] {0xFF3A5262, 0xFF14222C, 0xFF0A1218}, new float[] {0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(kx, ky, kr, fillP);
        fillP.setShader(null);
        strokeP.setColor(GOLD);
        strokeP.setStrokeWidth(3 * dp);
        cv.drawCircle(kx, ky, kr, strokeP);
        Path hex = new Path();
        for (int i = 0; i < 6; i++) {
            double a = Math.PI / 6 + i * Math.PI / 3;
            float px = kx + (float) Math.cos(a) * kr * 0.48f, py = ky + (float) Math.sin(a) * kr * 0.48f;
            if (i == 0) hex.moveTo(px, py); else hex.lineTo(px, py);
        }
        hex.close();
        strokeP.setColor(CYAN);
        strokeP.setStrokeWidth(2 * dp);
        cv.drawPath(hex, strokeP);
        cv.restore();
    }

    private void drawDpad(Canvas cv, Control c) {
        float r = c.r;
        fillP.setShader(c.fill);
        cv.drawCircle(c.cx, c.cy, r, fillP);
        fillP.setShader(null);
        strokeP.setColor(withAlpha(CYAN, 60));
        strokeP.setStrokeWidth(6 * dp);
        cv.drawCircle(c.cx, c.cy, r + 3 * dp, strokeP);
        strokeP.setColor(CYAN);
        strokeP.setStrokeWidth(2 * dp);
        cv.drawCircle(c.cx, c.cy, r, strokeP);
        int[] masks = {DPAD_UP, DPAD_RIGHT, DPAD_DOWN, DPAD_LEFT};
        for (int i = 0; i < 4; i++) {
            double a = -Math.PI / 2 + i * Math.PI / 2;
            float px = c.cx + (float) Math.cos(a) * r * 0.6f, py = c.cy + (float) Math.sin(a) * r * 0.6f;
            boolean on = c.dpadMask == masks[i];
            fillP.setColor(on ? withAlpha(CYAN, 0xC0) : 0xC0101C24);
            cv.drawCircle(px, py, r * 0.3f, fillP);
            strokeP.setColor(withAlpha(CYAN, on ? 255 : 140));
            strokeP.setStrokeWidth(1.5f * dp);
            cv.drawCircle(px, py, r * 0.3f, strokeP);
            drawIcon(cv, I_HEAD, px, py, r * 0.2f, CYAN);
            textP.setColor(on ? 0xFF081218 : withAlpha(CYAN, 220));
            textP.setTextSize(r * 0.2f);
            cv.drawText(String.valueOf(i + 1), px + r * 0.2f, py + r * 0.27f, textP);
        }
        // Centro con flechas de cambio.
        strokeP.setColor(withAlpha(CYAN, 160));
        strokeP.setStrokeWidth(1.5f * dp);
        tmpRect.set(c.cx - r * 0.18f, c.cy - r * 0.18f, c.cx + r * 0.18f, c.cy + r * 0.18f);
        cv.drawArc(tmpRect, 20, 140, false, strokeP);
        cv.drawArc(tmpRect, 200, 140, false, strokeP);
        textP.setTextSize(Math.max(8.5f * dp, 10 * dp * scale));
        textP.setColor(0xE6FFFFFF);
        textP.setShadowLayer(3 * dp, 0, 1 * dp, 0xFF000000);
        cv.drawText(c.label, c.cx, c.cy + r + 13 * dp, textP);
        textP.setShadowLayer(0, 0, 0, 0);
    }

    private void drawToolbar(Canvas cv) {
        textP.setTextSize(13 * dp);
        for (int i = 0; i < toolbar.length; i++) {
            RectF b = toolbar[i];
            if (b == null) continue;
            fillP.setColor(i == toolbar.length - 1 ? 0xF0157A90 : 0xF00B161E);
            cv.drawRoundRect(b, 8 * dp, 8 * dp, fillP);
            strokeP.setColor(i == toolbar.length - 1 ? GOLD : CYAN);
            strokeP.setStrokeWidth(1.5f * dp);
            cv.drawRoundRect(b, 8 * dp, 8 * dp, strokeP);
            textP.setColor(0xFFFFFFFF);
            cv.drawText(TOOLBAR[i], b.centerX(), b.centerY() - (textP.ascent() + textP.descent()) / 2f, textP);
        }
        textP.setTextSize(12 * dp);
        textP.setColor(0xFFE0F8FF);
        cv.drawText("Arrastra cada control a donde quieras · Tamaño " + Math.round(scale * 100) + "%",
                getWidth() / 2f, toolbar[0].top - 12 * dp, textP);
    }

    // ---------------------------------------------------------------- iconos (originales, en unidades -1..1)

    private void drawIcon(Canvas cv, int icon, float cx, float cy, float size, int accent) {
        Path p = icons[icon];
        if (p == null) return;
        cv.save();
        cv.translate(cx, cy);
        cv.scale(size, size);
        iconP.setShadowLayer(0.25f, 0, 0, accent);
        cv.drawPath(p, iconP);
        iconP.setShadowLayer(0, 0, 0, 0);
        Path d = iconDetails[icon];
        if (d != null) {
            detailP.setColor(icon == I_BURST || icon == I_MAP ? accent : 0xFF0B161E);
            detailP.setStrokeWidth(0.09f);
            if (icon == I_BURST || icon == I_MAP) {
                detailP.setStyle(Paint.Style.FILL);
                cv.drawPath(d, detailP);
                detailP.setStyle(Paint.Style.STROKE);
            } else {
                cv.drawPath(d, detailP);
            }
        }
        cv.restore();
    }

    private void buildIcons() {
        // Puño (atacar).
        Path fist = new Path(), fistD = new Path();
        for (int i = 0; i < 4; i++) {
            float l = -0.64f + i * 0.32f;
            fist.addRoundRect(new RectF(l, -0.66f, l + 0.3f, 0.0f), 0.14f, 0.14f, Path.Direction.CW);
        }
        fist.addRoundRect(new RectF(-0.64f, -0.25f, 0.64f, 0.66f), 0.22f, 0.22f, Path.Direction.CW);
        fist.addRoundRect(new RectF(-0.76f, -0.06f, 0.16f, 0.24f), 0.15f, 0.15f, Path.Direction.CW);
        for (int i = 1; i < 4; i++) {
            float x = -0.64f + i * 0.32f - 0.01f;
            fistD.moveTo(x, -0.56f);
            fistD.lineTo(x, -0.1f);
        }
        fistD.moveTo(-0.62f, -0.06f);
        fistD.lineTo(0.12f, -0.06f);
        icons[I_FIST] = fist;
        iconDetails[I_FIST] = fistD;

        // Estallido de cómic (golpe fuerte).
        icons[I_BURST] = star(12, 1.0f, 0.5f, 0.82f);
        iconDetails[I_BURST] = star(8, 0.45f, 0.22f, 0.45f);

        // Mano abierta (usar / agarrar).
        Path hand = new Path();
        float[][] fingers = {{-0.52f, -0.78f}, {-0.22f, -0.95f}, {0.08f, -0.9f}, {0.38f, -0.7f}};
        for (float[] f : fingers) {
            hand.addRoundRect(new RectF(f[0], f[1], f[0] + 0.25f, 0.05f), 0.13f, 0.13f, Path.Direction.CW);
        }
        hand.addRoundRect(new RectF(-0.54f, -0.2f, 0.64f, 0.72f), 0.3f, 0.3f, Path.Direction.CW);
        Path thumb = new Path();
        thumb.addRoundRect(new RectF(-0.98f, 0.0f, -0.3f, 0.26f), 0.13f, 0.13f, Path.Direction.CW);
        Matrix m = new Matrix();
        m.setRotate(-40, -0.45f, 0.2f);
        thumb.transform(m);
        hand.addPath(thumb);
        icons[I_HAND] = hand;

        // Doble flecha hacia arriba (saltar).
        Path jump = new Path();
        chevron(jump, -0.62f);
        chevron(jump, -0.02f);
        icons[I_JUMP] = jump;

        // Rayo (poderes).
        icons[I_BOLT] = poly(0.1f, -0.98f, -0.5f, 0.12f, 0.0f, 0.12f, -0.26f, 0.98f, 0.55f, -0.18f, 0.08f, -0.18f,
                0.48f, -0.98f);

        // Escudo (bloquear).
        Path shield = new Path();
        shield.moveTo(0, -0.92f);
        shield.lineTo(0.72f, -0.66f);
        shield.lineTo(0.64f, 0.1f);
        shield.quadTo(0.46f, 0.66f, 0, 0.96f);
        shield.quadTo(-0.46f, 0.66f, -0.64f, 0.1f);
        shield.lineTo(-0.72f, -0.66f);
        shield.close();
        Path shieldD = new Path();
        shieldD.moveTo(0, -0.7f);
        shieldD.lineTo(0, 0.72f);
        shieldD.moveTo(-0.46f, -0.3f);
        shieldD.lineTo(0.46f, -0.3f);
        icons[I_SHIELD] = shield;
        iconDetails[I_SHIELD] = shieldD;

        // Tres siluetas (aliados).
        Path allies = new Path(), alliesD = new Path();
        for (int s = -1; s <= 1; s += 2) {
            allies.addCircle(s * 0.62f, -0.2f, 0.2f, Path.Direction.CW);
            allies.addRoundRect(new RectF(s * 0.62f - 0.3f, 0.06f, s * 0.62f + 0.3f, 0.66f), 0.26f, 0.26f,
                    Path.Direction.CW);
        }
        allies.addCircle(0, -0.4f, 0.27f, Path.Direction.CW);
        allies.addRoundRect(new RectF(-0.42f, -0.06f, 0.42f, 0.78f), 0.34f, 0.34f, Path.Direction.CW);
        alliesD.addCircle(0, -0.4f, 0.31f, Path.Direction.CW);
        alliesD.moveTo(-0.46f, 0.7f);
        alliesD.lineTo(-0.46f, 0.25f);
        alliesD.moveTo(0.46f, 0.7f);
        alliesD.lineTo(0.46f, 0.25f);
        icons[I_ALLIES] = allies;
        iconDetails[I_ALLIES] = alliesD;

        // Mapa plegado con marcador.
        icons[I_MAP] = poly(-0.88f, -0.6f, -0.3f, -0.82f, 0.3f, -0.6f, 0.88f, -0.82f, 0.88f, 0.62f, 0.3f, 0.84f,
                -0.3f, 0.62f, -0.88f, 0.84f);
        Path pin = new Path();
        pin.addCircle(0.02f, -0.12f, 0.2f, Path.Direction.CW);
        pin.moveTo(-0.14f, -0.02f);
        pin.lineTo(0.02f, 0.36f);
        pin.lineTo(0.18f, -0.02f);
        pin.close();
        iconDetails[I_MAP] = pin;

        // Flechas en cruz (mover mapa).
        Path cross = new Path();
        cross.addRect(-0.1f, -0.55f, 0.1f, 0.55f, Path.Direction.CW);
        cross.addRect(-0.55f, -0.1f, 0.55f, 0.1f, Path.Direction.CW);
        for (int i = 0; i < 4; i++) {
            Path t = poly(0, -0.98f, -0.3f, -0.55f, 0.3f, -0.55f);
            Matrix rm = new Matrix();
            rm.setRotate(i * 90);
            t.transform(rm);
            cross.addPath(t);
        }
        icons[I_MAP_SCROLL] = cross;

        // Pausa.
        Path pause = new Path();
        pause.addRoundRect(new RectF(-0.5f, -0.62f, -0.14f, 0.62f), 0.08f, 0.08f, Path.Direction.CW);
        pause.addRoundRect(new RectF(0.14f, -0.62f, 0.5f, 0.62f), 0.08f, 0.08f, Path.Direction.CW);
        icons[I_PAUSE] = pause;

        // Ficha del héroe.
        Path hero = new Path(), heroD = new Path();
        hero.addRoundRect(new RectF(-0.9f, -0.66f, 0.9f, 0.66f), 0.16f, 0.16f, Path.Direction.CW);
        heroD.addCircle(-0.4f, -0.14f, 0.2f, Path.Direction.CW);
        heroD.addRoundRect(new RectF(-0.68f, 0.14f, -0.12f, 0.48f), 0.16f, 0.16f, Path.Direction.CW);
        heroD.moveTo(0.08f, -0.26f);
        heroD.lineTo(0.64f, -0.26f);
        heroD.moveTo(0.08f, 0.04f);
        heroD.lineTo(0.64f, 0.04f);
        heroD.moveTo(0.08f, 0.34f);
        heroD.lineTo(0.48f, 0.34f);
        icons[I_HERO] = hero;
        iconDetails[I_HERO] = heroD;

        // Engranaje (ajustes).
        Path gear = new Path();
        gear.addCircle(0, 0, 0.62f, Path.Direction.CW);
        for (int i = 0; i < 8; i++) {
            Path tooth = new Path();
            tooth.addRoundRect(new RectF(-0.17f, -0.95f, 0.17f, -0.5f), 0.05f, 0.05f, Path.Direction.CW);
            Matrix rm = new Matrix();
            rm.setRotate(i * 45);
            tooth.transform(rm);
            gear.addPath(tooth);
        }
        Path gearD = new Path();
        gearD.addCircle(0, 0, 0.2f, Path.Direction.CW);
        icons[I_GEAR] = gear;
        iconDetails[I_GEAR] = gearD;

        // Cabeza y hombros (héroe del equipo).
        Path head = new Path();
        head.addCircle(0, -0.38f, 0.36f, Path.Direction.CW);
        head.addRoundRect(new RectF(-0.66f, 0.06f, 0.66f, 0.92f), 0.46f, 0.46f, Path.Direction.CW);
        icons[I_HEAD] = head;
    }

    private void chevron(Path p, float top) {
        p.moveTo(-0.7f, top + 0.62f);
        p.lineTo(0, top);
        p.lineTo(0.7f, top + 0.62f);
        p.lineTo(0.7f, top + 0.92f);
        p.lineTo(0, top + 0.3f);
        p.lineTo(-0.7f, top + 0.92f);
        p.close();
    }

    private static Path star(int points, float outer, float inner, float outer2) {
        Path p = new Path();
        int n = points * 2;
        for (int i = 0; i < n; i++) {
            double a = -Math.PI / 2 + i * Math.PI / points;
            float r = i % 2 == 1 ? inner : (i % 4 == 0 ? outer : outer2);
            float x = (float) Math.cos(a) * r, y = (float) Math.sin(a) * r;
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.close();
        return p;
    }

    private static Path poly(float... xy) {
        Path p = new Path();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
        p.close();
        return p;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    private static float clamp(float v, float lo, float hi) {
        return hi < lo ? (lo + hi) / 2f : Math.max(lo, Math.min(hi, v));
    }
}
