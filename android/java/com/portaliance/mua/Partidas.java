package com.portaliance.mua;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Respaldo de partidas: user_data/mua1 (partidas y logros) en un .zip y de vuelta. Los registros no entran.
 * El .zip guarda las rutas como "mua1/...", así se reconoce al importarlo.
 */
final class Partidas {
    static final String CARPETA = "mua1";

    private Partidas() {}

    /** Escribe el .zip y devuelve cuántos archivos guardó. */
    static int exportar(Context c, File userData, Uri destino) throws IOException {
        File origen = new File(userData, CARPETA);
        int[] n = {0};
        try (OutputStream os = c.getContentResolver().openOutputStream(destino);
             ZipOutputStream zip = new ZipOutputStream(os)) {
            if (os == null) throw new IOException("no se pudo abrir el destino");
            agregar(zip, origen, CARPETA, n);
        }
        return n[0];
    }

    private static void agregar(ZipOutputStream zip, File f, String ruta, int[] n) throws IOException {
        if (f.isDirectory()) {
            File[] hijos = f.listFiles();
            if (hijos == null) return;
            for (File h : hijos) agregar(zip, h, ruta + "/" + h.getName(), n);
            return;
        }
        if (!f.isFile()) return;
        zip.putNextEntry(new ZipEntry(ruta));
        try (InputStream in = new FileInputStream(f)) {
            copiar(in, zip);
        }
        zip.closeEntry();
        n[0]++;
    }

    /**
     * Reemplaza user_data/mua1 por el contenido del .zip. La versión anterior queda en user_data/mua1.antes.
     * Devuelve cuántos archivos importó; lanza IOException si el .zip no es un respaldo de partidas.
     */
    static int importar(Context c, File userData, Uri origen) throws IOException {
        File tmp = new File(userData, "importando");
        borrar(tmp);
        int n = 0;
        try (InputStream is = c.getContentResolver().openInputStream(origen);
             ZipInputStream zip = new ZipInputStream(is)) {
            if (is == null) throw new IOException("no se pudo abrir el archivo");
            String base = tmp.getCanonicalPath() + File.separator;
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                String nombre = e.getName().replace('\\', '/');
                if (!nombre.startsWith(CARPETA + "/")) continue;
                File f = new File(tmp, nombre);
                if (!f.getCanonicalPath().startsWith(base)) continue;  // rutas que salen de la carpeta
                if (e.isDirectory()) {
                    f.mkdirs();
                    continue;
                }
                f.getParentFile().mkdirs();
                try (OutputStream out = new FileOutputStream(f)) {
                    copiar(zip, out);
                }
                n++;
            }
        } catch (IOException ex) {
            borrar(tmp);
            throw ex;
        }
        File nueva = new File(tmp, CARPETA);
        if (n == 0 || !nueva.isDirectory()) {
            borrar(tmp);
            throw new IOException("no es un respaldo de partidas de MUA Android");
        }
        File actual = new File(userData, CARPETA);
        File antes = new File(userData, CARPETA + ".antes");
        borrar(antes);
        if (actual.exists() && !actual.renameTo(antes)) {
            borrar(tmp);
            throw new IOException("no se pudo apartar las partidas actuales");
        }
        if (!nueva.renameTo(actual)) {
            antes.renameTo(actual);
            borrar(tmp);
            throw new IOException("no se pudo colocar las partidas importadas");
        }
        borrar(tmp);
        return n;
    }

    private static void copiar(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[1 << 16];
        int r;
        while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
    }

    static void borrar(File f) {
        File[] hijos = f.listFiles();
        if (hijos != null) for (File h : hijos) borrar(h);
        f.delete();
    }
}
