package reportes;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;
import logica_negocio.ReportesBean;
import logica_negocio.ReportesBean.FilaTecnico;
import logica_negocio.ReportesBean.FilaUnidad;

/**
 * Gráficas del reporte de disponibilidad, SLA e incidencias (HU-13) dibujadas en
 * el servidor (Java2D → PNG) para el PDF y el Excel. Son las mismas que la
 * pantalla dibuja con Chart.js (resources/js/reportes/graficas-reporte.js):
 *
 *   - Disponibilidad por unidad: una barra por unidad, color por semáforo
 *     contra su meta, y una marca vertical en la meta.
 *   - Incidencias por técnico: barras apiladas Dentro del SLA / En plazo /
 *     Fuera del SLA / Sin meta, con el número dentro del tramo cuando cabe.
 *
 * Colores: los de estado del sistema (verde / ámbar / rojo) y un gris neutro
 * para "sin meta"; siempre van con leyenda y con la tabla al lado, nunca solos.
 * Se dibuja al doble de resolución para que se vea nítida al imprimir.
 */
public final class GraficasReporte {

    // Estado (los mismos de reportes.css y graficas-reporte.js)
    static final Color CUMPLE = new Color(0x1F7A45);
    static final Color CERCA = new Color(0xE6A817);
    static final Color NO_CUMPLE = new Color(0xC42B2B);
    static final Color NEUTRO = new Color(0x9AA6B2);
    static final Color EN_PLAZO = new Color(0x3A78B5);

    private static final Color TEXTO = new Color(0x1A2433);
    private static final Color TEXTO_SEC = new Color(0x5C6F7B);
    private static final Color REJILLA = new Color(0xE6EAEE);
    private static final Color EJE = new Color(0xC9D1D8);
    private static final Color META = new Color(0x1A2433);

    /** Máximo de barras por gráfica; si hay más, se muestran las más relevantes. */
    public static final int MAX_BARRAS = 15;

    private static final int ESCALA = 2;
    private static final String FUENTE = "SansSerif";

    private GraficasReporte() {
    }

    /** Color del semáforo (clase CSS de ReportesBean) para la gráfica. */
    static Color colorEstado(String estado) {
        if (estado == null) {
            return NEUTRO;
        }
        return switch (estado) {
            case ReportesBean.CUMPLE -> CUMPLE;
            case ReportesBean.CERCA -> CERCA;
            case ReportesBean.NO_CUMPLE -> NO_CUMPLE;
            default -> NEUTRO;
        };
    }

    // ------------------------------------------------------------------
    // Disponibilidad por unidad
    // ------------------------------------------------------------------

    /** Unidades que entran en la gráfica: las de menor disponibilidad primero, hasta MAX_BARRAS. */
    public static List<FilaUnidad> unidadesParaGrafica(List<FilaUnidad> unidades) {
        List<FilaUnidad> l = new ArrayList<>();
        for (FilaUnidad u : unidades) {
            if (u.getDisponibilidad() != null) {
                l.add(u);
            }
        }
        l.sort(Comparator.comparingDouble(FilaUnidad::getDisponibilidad)
                .thenComparing(FilaUnidad::getUnidad, Comparator.nullsLast(Comparator.naturalOrder())));
        return l.size() > MAX_BARRAS ? new ArrayList<>(l.subList(0, MAX_BARRAS)) : l;
    }

    /** PNG de la disponibilidad por unidad, o null si no hay datos. */
    public static byte[] disponibilidadPorUnidad(List<FilaUnidad> unidades, int ancho) {
        List<FilaUnidad> filas = unidadesParaGrafica(unidades);
        if (filas.isEmpty()) {
            return null;
        }
        int barra = 16;
        int paso = 30;
        int arriba = 40;          // leyenda
        int abajo = 30;           // eje X
        int alto = arriba + paso * filas.size() + abajo;

        Lienzo lz = new Lienzo(ancho, alto);
        Graphics2D g = lz.g;
        Font etiqueta = new Font(FUENTE, Font.PLAIN, 11);
        Font valor = new Font(FUENTE, Font.BOLD, 11);

        // Columna de nombres: lo que ocupe el más largo, con tope
        g.setFont(etiqueta);
        int maxNombre = (int) (ancho * 0.36);
        int izq = 0;
        for (FilaUnidad u : filas) {
            izq = Math.max(izq, g.getFontMetrics().stringWidth(ajustar(g, u.getUnidad(), maxNombre)));
        }
        izq += 14;
        int der = ancho - 58;     // espacio para el valor al final de la barra
        double plot = der - izq;

        leyenda(g, 0, 14, new String[]{"Cumple", "Cerca de la meta", "No cumple", "Sin meta"},
                new Color[]{CUMPLE, CERCA, NO_CUMPLE, NEUTRO}, true);

        // Rejilla y eje X (0–100 %)
        int baseY = arriba + paso * filas.size();
        g.setFont(new Font(FUENTE, Font.PLAIN, 10));
        for (int p = 0; p <= 100; p += 20) {
            int x = izq + (int) Math.round(plot * p / 100.0);
            g.setColor(p == 0 ? EJE : REJILLA);
            g.setStroke(new BasicStroke(1f));
            g.drawLine(x, arriba - 6, x, baseY);
            g.setColor(TEXTO_SEC);
            String t = p + " %";
            g.drawString(t, x - g.getFontMetrics().stringWidth(t) / 2, baseY + 16);
        }

        for (int i = 0; i < filas.size(); i++) {
            FilaUnidad u = filas.get(i);
            int cy = arriba + paso * i + paso / 2;
            // Nombre
            g.setFont(etiqueta);
            g.setColor(TEXTO);
            String nombre = ajustar(g, u.getUnidad(), maxNombre);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(nombre, izq - 10 - fm.stringWidth(nombre), cy + fm.getAscent() / 2 - 1);
            // Barra (punta redondeada sólo al final)
            double v = Math.max(0, Math.min(100, u.getDisponibilidad()));
            int w = (int) Math.round(plot * v / 100.0);
            g.setColor(colorEstado(u.getEstadoDisponibilidad()));
            barraHorizontal(g, izq, cy - barra / 2, w, barra);
            // Meta: marca vertical
            int finEtiqueta = izq + w;
            if (u.getMetaDisponibilidad() != null) {
                int mx = izq + (int) Math.round(plot * Math.min(100, u.getMetaDisponibilidad()) / 100.0);
                g.setColor(META);
                g.setStroke(new BasicStroke(2f));
                g.drawLine(mx, cy - barra / 2 - 4, mx, cy + barra / 2 + 4);
                finEtiqueta = Math.max(finEtiqueta, mx + 1);
            }
            // Valor (sin encimarse con la marca de la meta)
            g.setFont(valor);
            g.setColor(TEXTO);
            g.drawString(porcentaje(u.getDisponibilidad()), finEtiqueta + 6, cy + 4);
        }
        return lz.png();
    }

    // ------------------------------------------------------------------
    // Incidencias por técnico
    // ------------------------------------------------------------------

    public static List<FilaTecnico> tecnicosParaGrafica(List<FilaTecnico> tecnicos) {
        List<FilaTecnico> l = new ArrayList<>();
        for (FilaTecnico t : tecnicos) {
            if (t.getAsignadas() > 0) {
                l.add(t);
            }
        }
        return l.size() > MAX_BARRAS ? new ArrayList<>(l.subList(0, MAX_BARRAS)) : l;
    }

    /** PNG de incidencias por técnico (apiladas por estado de SLA), o null si no hay. */
    public static byte[] incidenciasPorTecnico(List<FilaTecnico> tecnicos, int ancho) {
        List<FilaTecnico> filas = tecnicosParaGrafica(tecnicos);
        if (filas.isEmpty()) {
            return null;
        }
        long max = 1;
        for (FilaTecnico t : filas) {
            max = Math.max(max, t.getAsignadas());
        }
        long pasoEje = pasoBonito(max);
        long tope = ((max + pasoEje - 1) / pasoEje) * pasoEje;

        int barra = 16;
        int paso = 30;
        int arriba = 40;
        int abajo = 30;
        int alto = arriba + paso * filas.size() + abajo;
        Lienzo lz = new Lienzo(ancho, alto);
        Graphics2D g = lz.g;
        Font etiqueta = new Font(FUENTE, Font.PLAIN, 11);

        g.setFont(etiqueta);
        int maxNombre = (int) (ancho * 0.34);
        int izq = 0;
        for (FilaTecnico t : filas) {
            izq = Math.max(izq, g.getFontMetrics().stringWidth(ajustar(g, t.getNombre(), maxNombre)));
        }
        izq += 14;
        int der = ancho - 40;
        double plot = der - izq;

        Color[] colores = {CUMPLE, EN_PLAZO, NO_CUMPLE, NEUTRO};
        leyenda(g, 0, 14, new String[]{"Dentro del SLA", "En plazo", "Fuera del SLA", "Sin meta"}, colores, false);

        int baseY = arriba + paso * filas.size();
        g.setFont(new Font(FUENTE, Font.PLAIN, 10));
        for (long p = 0; p <= tope; p += pasoEje) {
            int x = izq + (int) Math.round(plot * p / tope);
            g.setColor(p == 0 ? EJE : REJILLA);
            g.setStroke(new BasicStroke(1f));
            g.drawLine(x, arriba - 6, x, baseY);
            g.setColor(TEXTO_SEC);
            String t = String.valueOf(p);
            g.drawString(t, x - g.getFontMetrics().stringWidth(t) / 2, baseY + 16);
        }

        for (int i = 0; i < filas.size(); i++) {
            FilaTecnico t = filas.get(i);
            int cy = arriba + paso * i + paso / 2;
            g.setFont(etiqueta);
            g.setColor(TEXTO);
            String nombre = ajustar(g, t.getNombre(), maxNombre);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(nombre, izq - 10 - fm.stringWidth(nombre), cy + fm.getAscent() / 2 - 1);

            long[] tramos = {t.getDentroSla(), t.getEnPlazo(), t.getFueraSla(), t.getSinMeta()};
            double x = izq;
            int ultimo = -1;
            for (int k = 0; k < tramos.length; k++) {
                if (tramos[k] > 0) {
                    ultimo = k;
                }
            }
            for (int k = 0; k < tramos.length; k++) {
                if (tramos[k] == 0) {
                    continue;
                }
                double w = plot * tramos[k] / tope;
                g.setColor(colores[k]);
                int xi = (int) Math.round(x);
                int wi = Math.max(1, (int) Math.round(x + w) - xi - (k == ultimo ? 0 : 2));  // 2 px de separación
                if (k == ultimo) {
                    barraHorizontal(g, xi, cy - barra / 2, wi, barra);
                } else {
                    g.fillRect(xi, cy - barra / 2, wi, barra);
                }
                // Número dentro del tramo si cabe
                String n = String.valueOf(tramos[k]);
                g.setFont(new Font(FUENTE, Font.BOLD, 10));
                int tw = g.getFontMetrics().stringWidth(n);
                if (wi >= tw + 8) {
                    g.setColor(k == 1 || k == 0 || k == 2 ? Color.WHITE : TEXTO);
                    g.drawString(n, xi + (wi - tw) / 2, cy + 4);
                }
                x += w;
            }
            // Total al final
            g.setFont(new Font(FUENTE, Font.BOLD, 11));
            g.setColor(TEXTO);
            g.drawString(String.valueOf(t.getAsignadas()), (int) Math.round(x) + 6, cy + 4);
        }
        return lz.png();
    }

    // ------------------------------------------------------------------
    // Utilerías de dibujo
    // ------------------------------------------------------------------

    /** Barra horizontal con la punta (lado derecho) redondeada a 4 px y la base recta. */
    private static void barraHorizontal(Graphics2D g, int x, int y, int w, int h) {
        if (w <= 0) {
            return;
        }
        int r = Math.min(4, w);
        g.fill(new RoundRectangle2D.Double(x, y, w, h, r * 2, r * 2));
        g.fillRect(x, y, Math.max(0, w - r), h);   // base recta
    }

    private static void leyenda(Graphics2D g, int x, int y, String[] textos, Color[] colores, boolean conMeta) {
        g.setFont(new Font(FUENTE, Font.PLAIN, 11));
        FontMetrics fm = g.getFontMetrics();
        int cx = x;
        for (int i = 0; i < textos.length; i++) {
            g.setColor(colores[i]);
            g.fill(new RoundRectangle2D.Double(cx, y - 9, 11, 11, 3, 3));
            g.setColor(TEXTO);
            g.drawString(textos[i], cx + 16, y);
            cx += 16 + fm.stringWidth(textos[i]) + 16;
        }
        if (conMeta) {
            g.setColor(META);
            g.setStroke(new BasicStroke(2f));
            g.drawLine(cx + 5, y - 11, cx + 5, y + 3);
            g.setColor(TEXTO);
            g.drawString("Meta", cx + 14, y);
        }
    }

    static String porcentaje(Double v) {
        if (v == null) {
            return "—";
        }
        String t = String.format(Locale.ROOT, "%.1f", v);
        return (t.endsWith(".0") ? t.substring(0, t.length() - 2) : t) + " %";
    }

    /** Paso del eje (1, 2, 5, 10, 20, 50…) para que queden 5 divisiones o menos. */
    private static long pasoBonito(long max) {
        long base = 1;
        while (true) {
            for (long m : new long[]{1, 2, 5}) {
                if (base * m * 5 >= max) {
                    return base * m;
                }
            }
            base *= 10;
        }
    }

    /** Recorta el texto con "…" para que quepa en el ancho dado (en píxeles). */
    private static String ajustar(Graphics2D g, String s, int ancho) {
        if (s == null) {
            return "—";
        }
        FontMetrics fm = g.getFontMetrics();
        if (fm.stringWidth(s) <= ancho) {
            return s;
        }
        String t = s;
        while (t.length() > 1 && fm.stringWidth(t + "…") > ancho) {
            t = t.substring(0, t.length() - 1);
        }
        return t.trim() + "…";
    }

    /** Imagen al doble de resolución con antialias; se dibuja en coordenadas "normales". */
    private static final class Lienzo {

        final BufferedImage img;
        final Graphics2D g;

        Lienzo(int ancho, int alto) {
            img = new BufferedImage(ancho * ESCALA, alto * ESCALA, BufferedImage.TYPE_INT_RGB);
            g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, img.getWidth(), img.getHeight());
            g.scale(ESCALA, ESCALA);
        }

        byte[] png() {
            g.dispose();
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ImageIO.write(img, "png", out);
                return out.toByteArray();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
