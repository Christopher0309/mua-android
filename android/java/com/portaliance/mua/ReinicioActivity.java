package com.portaliance.mua;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

/**
 * Reinicia el juego para aplicar ajustes: corre en otro proceso (":reinicio"), espera a que el proceso del
 * juego termine y vuelve a abrir MuaActivity. El runtime nativo no se puede reiniciar dentro del mismo proceso.
 */
public class ReinicioActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Intent i = new Intent(this, MuaActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
            finish();
            overridePendingTransition(0, 0);
            Process.killProcess(Process.myPid());
        }, 700);
    }
}
