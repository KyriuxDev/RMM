package reportes;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfTemplate;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import logica_negocio.ReportesBean;
import logica_negocio.ReportesBean.FilaEquipo;
import logica_negocio.ReportesBean.FilaIncidencia;
import logica_negocio.ReportesBean.FilaTecnico;
import logica_negocio.ReportesBean.FilaUnidad;
import logica_negocio.ReportesBean.Indicador;
import logica_negocio.ReportesBean.Reporte;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.ClientAnchor;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Exportación del reporte de disponibilidad, SLA e incidencias (HU-13) a PDF
 * (OpenPDF) y Excel (Apache POI) "conservando el formato visual de tablas y
 * gráficos":
 *
 *   PDF (carta horizontal): encabezado y pie en cada hoja, indicadores con su
 *   semáforo, las dos gráficas y las tablas Por unidad, Por técnico, Por equipo
 *   e Incidencias con encabezado repetido en cada página.
 *
 *   Excel: hoja "Resumen" (indicadores y gráficas) y una hoja por tabla, con
 *   números reales (porcentajes, horas, fechas) para poder filtrar y sumar,
 *   filtros automáticos, encabezado fijo y el semáforo con color.
 *
 * No depende de la pantalla: recibe el Reporte ya calculado y el contexto.
 */
public final class ExportadorReporte {

    /** Datos del encabezado: periodo, alcance, fecha de generación y quién lo generó. */
    public record Contexto(String periodo, String alcance, String generado, String usuario) {
    }

    private static final String TITULO = "Disponibilidad, SLA e incidencias";
    private static final String INSTITUCION = "IMSS · OOAD Oaxaca · Monitoreo y Administración Remota (RMM)";

    // Colores (los del sistema)
    private static final Color MARINO = new Color(0x1B3A57);
    private static final Color MARINO_CLARO = new Color(0xEAF0F6);
    private static final Color TEXTO = new Color(0x1A2433);
    private static final Color TEXTO_SEC = new Color(0x5C6F7B);
    private static final Color LINEA = new Color(0xD6DCE2);
    private static final Color CEBRA = new Color(0xF6F8FA);
    private static final Color ROJO_IMSS = new Color(0xC8102E);

    private static final TimeZone ZONA = TimeZone.getTimeZone("America/Mexico_City");

    private ExportadorReporte() {
    }

    // ==================================================================
    // PDF
    // ==================================================================

    public static byte[] pdf(Reporte r, Contexto c) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.LETTER.rotate(), 32, 32, 58, 40);
        try {
            PdfWriter w = PdfWriter.getInstance(doc, out);
            w.setPageEvent(new EncabezadoPie(c));
            doc.addTitle(TITULO);
            doc.addAuthor(c.usuario());
            doc.addCreator("RMM IMSS");
            doc.open();

            // Título y contexto
            Paragraph t = new Paragraph(TITULO, fuente(18, Font.BOLD, TEXTO));
            t.setSpacingAfter(2);
            doc.add(t);
            Paragraph ctx = new Paragraph();
            ctx.add(new Chunk("Periodo: ", fuente(9, Font.NORMAL, TEXTO_SEC)));
            ctx.add(new Chunk(c.periodo(), fuente(9, Font.BOLD, TEXTO)));
            ctx.add(new Chunk("     Alcance: ", fuente(9, Font.NORMAL, TEXTO_SEC)));
            ctx.add(new Chunk(c.alcance(), fuente(9, Font.BOLD, TEXTO)));
            ctx.add(new Chunk("     Equipos: ", fuente(9, Font.NORMAL, TEXTO_SEC)));
            ctx.add(new Chunk(String.valueOf(r.getTotalEquipos()), fuente(9, Font.BOLD, TEXTO)));
            ctx.add(new Chunk("     Incidencias: ", fuente(9, Font.NORMAL, TEXTO_SEC)));
            ctx.add(new Chunk(String.valueOf(r.getTotalIncidencias()), fuente(9, Font.BOLD, TEXTO)));
            ctx.setSpacingAfter(12);
            doc.add(ctx);

            doc.add(tarjetasIndicadores(r));
            if (r.isMetasPorUnidad() && !r.getUnidades().isEmpty()) {
                Paragraph nota = new Paragraph("Las metas de arriba son las generales del alcance; en la tabla "
                        + "\"Por unidad\" cada unidad se compara con su propia meta.", fuente(8, Font.ITALIC, TEXTO_SEC));
                nota.setSpacingBefore(4);
                doc.add(nota);
            }

            // Gráficas lado a lado
            byte[] g1 = GraficasReporte.disponibilidadPorUnidad(r.getUnidades(), 520);
            byte[] g2 = GraficasReporte.incidenciasPorTecnico(r.getTecnicos(), 520);
            if (g1 != null || g2 != null) {
                PdfPTable graficas = new PdfPTable(2);
                graficas.setWidthPercentage(100);
                graficas.setSpacingBefore(14);
                graficas.setWidths(new float[]{1, 1});
                graficas.addCell(celdaGrafica("Disponibilidad por unidad",
                        nota(r.getUnidades().size(), GraficasReporte.unidadesParaGrafica(r.getUnidades()).size(),
                                "unidades con menor disponibilidad"), g1, "Sin equipos monitoreados en el periodo"));
                graficas.addCell(celdaGrafica("Incidencias por técnico",
                        nota(r.getTecnicos().size(), GraficasReporte.tecnicosParaGrafica(r.getTecnicos()).size(),
                                "técnicos con más incidencias"), g2, "Sin incidencias en el periodo"));
                doc.add(graficas);
            }

            // Tablas
            doc.newPage();
            seccion(doc, "Por unidad", r.getUnidades().size() + " unidades");
            doc.add(tablaUnidades(r.getUnidades()));

            seccion(doc, "Por técnico", r.getTecnicos().size() + " técnicos · incidencias registradas en el periodo");
            doc.add(tablaTecnicos(r.getTecnicos()));

            doc.newPage();
            seccion(doc, "Por equipo", r.getEquipos().size() + " equipos · de menor a mayor disponibilidad");
            doc.add(tablaEquipos(r.getEquipos()));

            doc.newPage();
            seccion(doc, "Incidencias", r.getTotalIncidencias() + " registradas en el periodo");
            doc.add(tablaIncidencias(r.getIncidencias()));

            doc.close();
            return out.toByteArray();
        } catch (DocumentException | IOException e) {
            throw new IllegalStateException("No se pudo generar el PDF del reporte", e);
        }
    }

    private static String nota(int total, int mostradas, String que) {
        return total > mostradas ? "Se muestran las " + mostradas + " " + que + " (de " + total + ")" : null;
    }

    /** Cuatro tarjetas: nombre, valor grande, meta y semáforo, con franja de color a la izquierda. */
    private static PdfPTable tarjetasIndicadores(Reporte r) throws DocumentException {
        List<Indicador> ind = r.getIndicadores();
        PdfPTable t = new PdfPTable(ind.size() * 2);
        t.setWidthPercentage(100);
        float[] anchos = new float[ind.size() * 2];
        for (int i = 0; i < ind.size(); i++) {
            anchos[i * 2] = 0.06f;
            anchos[i * 2 + 1] = 1f;
        }
        t.setWidths(anchos);
        for (Indicador i : ind) {
            PdfPCell franja = new PdfPCell();
            franja.setBackgroundColor(GraficasReporte.colorEstado(i.getEstado()));
            franja.setBorder(Rectangle.NO_BORDER);
            t.addCell(franja);

            PdfPCell cel = new PdfPCell();
            cel.setBorder(Rectangle.TOP | Rectangle.BOTTOM | Rectangle.RIGHT);
            cel.setBorderColor(LINEA);
            cel.setPadding(8);
            cel.setPaddingLeft(9);
            cel.addElement(new Paragraph(i.getNombre(), fuente(8, Font.NORMAL, TEXTO_SEC)));
            String valor = i.isDisponible() ? Formato.valor(i.getValor(), i.getUnidadMedida()) : "No disponible";
            cel.addElement(new Paragraph(valor, fuente(i.isDisponible() ? 18 : 12, Font.BOLD,
                    i.isDisponible() ? TEXTO : TEXTO_SEC)));
            Paragraph meta = new Paragraph();
            meta.add(new Chunk("Meta: " + (i.getMeta() == null ? "sin meta" : Formato.valor(i.getMeta(), i.getUnidadMedida()))
                    + "   ", fuente(8, Font.NORMAL, TEXTO)));
            meta.add(pastilla(i.getEtiquetaEstado(), i.getEstado()));
            cel.addElement(meta);
            Paragraph det = new Paragraph(i.getDetalle() == null ? "" : i.getDetalle(), fuente(7, Font.NORMAL, TEXTO_SEC));
            det.setSpacingBefore(2);
            cel.addElement(det);
            t.addCell(cel);
        }
        return t;
    }

    private static PdfPCell celdaGrafica(String titulo, String nota, byte[] png, String vacio)
            throws DocumentException, IOException {
        PdfPCell cel = new PdfPCell();
        cel.setBorder(Rectangle.BOX);
        cel.setBorderColor(LINEA);
        cel.setPadding(10);
        cel.addElement(new Paragraph(titulo, fuente(11, Font.BOLD, TEXTO)));
        if (nota != null) {
            cel.addElement(new Paragraph(nota, fuente(7, Font.NORMAL, TEXTO_SEC)));
        }
        if (png == null) {
            Paragraph p = new Paragraph(vacio, fuente(9, Font.NORMAL, TEXTO_SEC));
            p.setSpacingBefore(20);
            cel.addElement(p);
        } else {
            Image img = Image.getInstance(png);
            img.setSpacingBefore(6);
            img.setWidthPercentage(100);
            cel.addElement(img);
        }
        return cel;
    }

    private static void seccion(Document doc, String titulo, String detalle) throws DocumentException {
        Paragraph p = new Paragraph();
        p.add(new Chunk(titulo, fuente(13, Font.BOLD, TEXTO)));
        if (detalle != null) {
            p.add(new Chunk("   " + detalle, fuente(8, Font.NORMAL, TEXTO_SEC)));
        }
        p.setSpacingBefore(10);
        p.setSpacingAfter(6);
        doc.add(p);
    }

    private static PdfPTable tablaUnidades(List<FilaUnidad> l) throws DocumentException {
        Tabla t = new Tabla(new String[]{"Región", "Unidad", "Equipos", "Disponib.", "Meta", "Estado",
            "Desc. abrup.", "Incid.", "En SLA / fuera", "% en SLA", "Meta", "Estado", "Resol. prom.", "Meta", "Estado"},
                new float[]{1.1f, 2.3f, .8f, .9f, .7f, 1.1f, .9f, .7f, .9f, .8f, .7f, 1.1f, .9f, .7f, 1.1f});
        for (FilaUnidad u : l) {
            t.texto(u.getRegion());
            t.texto(u.getUnidad());
            t.numero(String.valueOf(u.getEquipos()));
            t.numero(Formato.porcentaje(u.getDisponibilidad()));
            t.numero(Formato.porcentaje(u.getMetaDisponibilidad()));
            t.estado(u.getEtiquetaDisponibilidad(), u.getEstadoDisponibilidad());
            t.numero(String.valueOf(u.getDesconexionesAbruptas()));
            t.numero(String.valueOf(u.getIncidencias()));
            t.numero(u.getDentroSla() + " / " + u.getFueraSla());
            t.numero(Formato.porcentaje(u.getEnTiempo()));
            t.numero(Formato.porcentaje(u.getMetaEnTiempo()));
            t.estado(u.getEtiquetaEnTiempo(), u.getEstadoEnTiempo());
            t.numero(Formato.horas(u.getResolucionPromedio()));
            t.numero(Formato.horas(u.getMetaResolucion()));
            t.estado(u.getEtiquetaResolucion(), u.getEstadoResolucion());
            t.finFila();
        }
        return t.listo("No hay equipos ni incidencias en el periodo");
    }

    private static PdfPTable tablaTecnicos(List<FilaTecnico> l) throws DocumentException {
        Tabla t = new Tabla(new String[]{"Técnico", "Asignadas", "Resueltas", "Pendientes", "Dentro SLA",
            "En plazo", "Fuera SLA", "% en SLA", "Meta", "Estado", "Resol. prom.", "Meta", "Estado"},
                new float[]{2.4f, .9f, .9f, .9f, .9f, .8f, .9f, .9f, .7f, 1.1f, .9f, .7f, 1.1f});
        for (FilaTecnico x : l) {
            t.texto(x.getNombre());
            t.numero(String.valueOf(x.getAsignadas()));
            t.numero(String.valueOf(x.getResueltas()));
            t.numero(String.valueOf(x.getPendientes()));
            t.numero(String.valueOf(x.getDentroSla()));
            t.numero(String.valueOf(x.getEnPlazo()));
            t.numero(String.valueOf(x.getFueraSla()));
            t.numero(Formato.porcentaje(x.getEnTiempo()));
            t.numero(Formato.porcentaje(x.getMetaEnTiempo()));
            t.estado(x.getEtiquetaEnTiempo(), x.getEstadoEnTiempo());
            t.numero(Formato.horas(x.getResolucionPromedio()));
            t.numero(Formato.horas(x.getMetaResolucion()));
            t.estado(x.getEtiquetaResolucion(), x.getEstadoResolucion());
            t.finFila();
        }
        return t.listo("No se registraron incidencias en el periodo");
    }

    private static PdfPTable tablaEquipos(List<FilaEquipo> l) throws DocumentException {
        Tabla t = new Tabla(new String[]{"Equipo", "Unidad", "Región", "Disponibilidad", "Meta", "Estado",
            "Horas monitoreadas", "Horas sin reportar", "Desc. abruptas"},
                new float[]{1.6f, 2.4f, 1.2f, 1f, .7f, 1.1f, 1f, 1f, .8f});
        for (FilaEquipo e : l) {
            t.texto(e.getHostname());
            t.texto(e.getUnidad());
            t.texto(e.getRegion());
            t.numero(Formato.porcentaje(e.getDisponibilidad()));
            t.numero(Formato.porcentaje(e.getMeta()));
            t.estado(e.getEtiquetaEstado(), e.getEstado());
            t.numero(Formato.horas(e.getHorasMonitoreadas()));
            t.numero(Formato.horas(e.getHorasFuera()));
            t.numero(String.valueOf(e.getDesconexionesAbruptas()));
            t.finFila();
        }
        return t.listo("No hay equipos monitoreados en el periodo");
    }

    private static PdfPTable tablaIncidencias(List<FilaIncidencia> l) throws DocumentException {
        Tabla t = new Tabla(new String[]{"Folio", "Equipo", "Unidad", "Técnico", "Prioridad", "Estado", "Origen",
            "Registro", "Resolución", "T. resolución", "Límite", "SLA"},
                new float[]{.8f, 1.4f, 1.7f, 1.6f, .85f, .9f, .7f, 1.3f, 1.3f, .9f, .6f, .9f});
        SimpleDateFormat f = fecha();
        for (FilaIncidencia i : l) {
            t.texto(i.getFolio());
            t.texto(i.getHostname());
            t.texto(i.getUnidad());
            t.texto(i.getTecnico());
            t.texto(i.getPrioridad());
            t.texto(i.getEstado());
            t.texto(i.getOrigen());
            t.numero(i.getFechaRegistro() == null ? "—" : f.format(i.getFechaRegistro()));
            t.numero(i.getFechaResolucion() == null ? "—" : f.format(i.getFechaResolucion()));
            t.numero(Formato.horas(i.getHorasResolucion()));
            t.numero(Formato.horas(i.getLimiteHoras()));
            t.estado(i.getSla(), i.getClaseSla());
            t.finFila();
        }
        return t.listo("No se registraron incidencias en el periodo");
    }

    /** Pastilla de semáforo como Chunk con fondo de color. */
    private static Chunk pastilla(String texto, String estado) {
        Color[] cs = coloresPastilla(estado);
        Chunk ch = new Chunk(" " + (texto == null ? "" : texto) + " ", fuente(7, Font.BOLD, cs[1]));
        ch.setBackground(cs[0], 1, 1.5f, 1, 2.5f);
        return ch;
    }

    /** [fondo, texto] del semáforo (los mismos de reportes.css). */
    private static Color[] coloresPastilla(String estado) {
        if (estado == null) {
            return new Color[]{new Color(0xF1F3F5), new Color(0x4A5A68)};
        }
        return switch (estado) {
            case ReportesBean.CUMPLE -> new Color[]{new Color(0xE6F6EC), new Color(0x1F6B40)};
            case ReportesBean.CERCA -> new Color[]{new Color(0xFFF4DE), new Color(0x7A4800)};
            case ReportesBean.NO_CUMPLE -> new Color[]{new Color(0xFCE8E8), new Color(0x9E1B1B)};
            default -> new Color[]{new Color(0xF1F3F5), new Color(0x4A5A68)};
        };
    }

    private static Font fuente(float tam, int estilo, Color color) {
        return new Font(Font.HELVETICA, tam, estilo, color);
    }

    /** Tabla con encabezado marino repetido en cada página, filas en cebra y semáforo con color. */
    private static final class Tabla {

        private final PdfPTable t;
        private int fila;
        private boolean vacia = true;
        private final int columnas;

        Tabla(String[] encabezados, float[] anchos) throws DocumentException {
            columnas = encabezados.length;
            t = new PdfPTable(columnas);
            t.setWidthPercentage(100);
            t.setWidths(anchos);
            t.setHeaderRows(1);
            t.setSplitLate(false);
            for (String e : encabezados) {
                PdfPCell c = new PdfPCell(new Phrase(e, fuente(7.5f, Font.BOLD, Color.WHITE)));
                c.setBackgroundColor(MARINO);
                c.setBorderColor(MARINO);
                c.setPadding(5);
                c.setVerticalAlignment(Element.ALIGN_MIDDLE);
                t.addCell(c);
            }
        }

        private PdfPCell base(Phrase p) {
            PdfPCell c = new PdfPCell(p);
            c.setPaddingTop(4);
            c.setPaddingBottom(5);
            c.setPaddingLeft(5);
            c.setPaddingRight(5);
            c.setBorder(Rectangle.BOTTOM);
            c.setBorderColor(LINEA);
            c.setVerticalAlignment(Element.ALIGN_MIDDLE);
            if (fila % 2 == 1) {
                c.setBackgroundColor(CEBRA);
            }
            return c;
        }

        void texto(String s) {
            t.addCell(base(new Phrase(s == null ? "—" : s, fuente(7.5f, Font.NORMAL, TEXTO))));
            vacia = false;
        }

        void numero(String s) {
            PdfPCell c = base(new Phrase(s == null ? "—" : s, fuente(7.5f, Font.NORMAL, TEXTO)));
            c.setHorizontalAlignment(Element.ALIGN_RIGHT);
            t.addCell(c);
            vacia = false;
        }

        void estado(String texto, String estado) {
            Phrase p = new Phrase();
            p.add(pastilla(texto, estado));
            t.addCell(base(p));
            vacia = false;
        }

        void finFila() {
            fila++;
        }

        PdfPTable listo(String siVacia) {
            if (vacia) {
                PdfPCell c = new PdfPCell(new Phrase(siVacia, fuente(8, Font.ITALIC, TEXTO_SEC)));
                c.setColspan(columnas);
                c.setBorder(Rectangle.BOTTOM);
                c.setBorderColor(LINEA);
                c.setPadding(10);
                c.setHorizontalAlignment(Element.ALIGN_CENTER);
                t.addCell(c);
            }
            return t;
        }
    }

    /** Franja con institución y título arriba; generado por y "Página X de Y" abajo. */
    private static final class EncabezadoPie extends PdfPageEventHelper {

        private final Contexto c;
        private PdfTemplate total;
        private BaseFont base;

        EncabezadoPie(Contexto c) {
            this.c = c;
        }

        @Override
        public void onOpenDocument(PdfWriter w, Document d) {
            total = w.getDirectContent().createTemplate(30, 12);
            try {
                base = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
            } catch (DocumentException | IOException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void onEndPage(PdfWriter w, Document d) {
            PdfContentByte cb = w.getDirectContent();
            Rectangle pag = d.getPageSize();
            float izq = d.leftMargin();
            float der = pag.getWidth() - d.rightMargin();
            float arriba = pag.getHeight() - 22;

            // Marca roja + institución + periodo
            cb.setColorFill(ROJO_IMSS);
            cb.rectangle(izq, arriba - 4, 30, 14);
            cb.fill();
            texto(cb, "RMM", izq + 4.5f, arriba, 8, Color.WHITE, PdfContentByte.ALIGN_LEFT);
            texto(cb, INSTITUCION, izq + 38, arriba, 8, TEXTO_SEC, PdfContentByte.ALIGN_LEFT);
            texto(cb, TITULO + "  ·  " + c.periodo(), der, arriba, 8, TEXTO_SEC, PdfContentByte.ALIGN_RIGHT);
            cb.setColorStroke(LINEA);
            cb.setLineWidth(0.6f);
            cb.moveTo(izq, arriba - 10);
            cb.lineTo(der, arriba - 10);
            cb.stroke();

            // Pie
            float abajo = 22;
            cb.moveTo(izq, abajo + 10);
            cb.lineTo(der, abajo + 10);
            cb.stroke();
            texto(cb, "Generado el " + c.generado() + (c.usuario() == null || c.usuario().isBlank() ? "" : " por " + c.usuario())
                    + "  ·  Alcance: " + c.alcance(), izq, abajo, 7, TEXTO_SEC, PdfContentByte.ALIGN_LEFT);
            String pagina = "Página " + w.getPageNumber() + " de ";
            float ancho = base.getWidthPoint(pagina, 7);
            texto(cb, pagina, der - 14 - ancho, abajo, 7, TEXTO_SEC, PdfContentByte.ALIGN_LEFT);
            cb.addTemplate(total, der - 14, abajo);
        }

        @Override
        public void onCloseDocument(PdfWriter w, Document d) {
            total.beginText();
            total.setFontAndSize(base, 7);
            total.setColorFill(TEXTO_SEC);
            total.showText(String.valueOf(w.getPageNumber() - 1));
            total.endText();
        }

        private void texto(PdfContentByte cb, String s, float x, float y, float tam, Color color, int alin) {
            cb.beginText();
            cb.setFontAndSize(base, tam);
            cb.setColorFill(color);
            cb.showTextAligned(alin, s, x, y, 0);
            cb.endText();
        }
    }

    // ==================================================================
    // Excel
    // ==================================================================

    public static byte[] excel(Reporte r, Contexto c) {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Estilos e = new Estilos(wb);

            // ---- Resumen
            Sheet res = wb.createSheet("Resumen");
            res.setDisplayGridlines(false);
            int f = encabezadoHoja(res, e, TITULO, c, r);
            Row h = res.createRow(f++);
            String[] cols = {"Indicador", "Valor", "Meta", "Estado", "Detalle"};
            for (int i = 0; i < cols.length; i++) {
                celda(h, i, cols[i], e.encabezado);
            }
            for (Indicador i : r.getIndicadores()) {
                Row fila = res.createRow(f++);
                fila.setHeightInPoints(18);
                celda(fila, 0, i.getNombre(), e.texto);
                boolean pct = i.isPorcentaje();
                if (i.isDisponible() && i.getValor() != null) {
                    numero(fila, 1, pct ? i.getValor() / 100 : i.getValor(), pct ? e.pct : e.horas);
                } else {
                    celda(fila, 1, i.isDisponible() ? "—" : "No disponible", e.textoDer);
                }
                if (i.getMeta() != null) {
                    numero(fila, 2, pct ? i.getMeta() / 100 : i.getMeta(), pct ? e.pct : e.horas);
                } else {
                    celda(fila, 2, "Sin meta", e.textoDer);
                }
                celda(fila, 3, i.getEtiquetaEstado(), e.estado(i.getEstado()));
                celda(fila, 4, i.getDetalle(), e.tenue);
            }
            res.setColumnWidth(0, 44 * 256);
            res.setColumnWidth(1, 14 * 256);
            res.setColumnWidth(2, 14 * 256);
            res.setColumnWidth(3, 18 * 256);
            res.setColumnWidth(4, 70 * 256);

            // Gráficas como imagen debajo de los indicadores
            f += 1;
            byte[] g1 = GraficasReporte.disponibilidadPorUnidad(r.getUnidades(), 560);
            byte[] g2 = GraficasReporte.incidenciasPorTecnico(r.getTecnicos(), 560);
            CreationHelper ch = wb.getCreationHelper();
            org.apache.poi.ss.usermodel.Drawing<?> dibujo = res.createDrawingPatriarch();   // una sola por hoja
            int filaGraf = f;
            Row titulos = res.createRow(filaGraf);
            if (g1 != null) {
                celda(titulos, 0, "Disponibilidad por unidad", e.subtitulo);
                imagen(wb, res, dibujo, ch, g1, 0, filaGraf + 1);
            }
            if (g2 != null) {
                celda(titulos, 4, "Incidencias por técnico", e.subtitulo);
                imagen(wb, res, dibujo, ch, g2, 4, filaGraf + 1);
            }

            // ---- Por unidad
            Sheet su = hojaTabla(wb, e, "Por unidad", c, r, new String[]{"Región", "Unidad", "Equipos",
                "Disponibilidad", "Meta disp.", "Disponibilidad vs meta", "Desc. abruptas", "Incidencias",
                "Dentro SLA", "Fuera SLA", "% en SLA", "Meta % SLA", "% SLA vs meta", "Resolución prom. (h)",
                "Meta resolución (h)", "Resolución vs meta"},
                    new int[]{18, 40, 10, 14, 11, 22, 13, 12, 11, 11, 11, 12, 20, 18, 18, 20});
            int fu = su.getLastRowNum() + 1;
            for (FilaUnidad u : r.getUnidades()) {
                Row x = su.createRow(fu++);
                celda(x, 0, u.getRegion(), e.texto);
                celda(x, 1, u.getUnidad(), e.texto);
                numero(x, 2, u.getEquipos(), e.entero);
                pct(x, 3, u.getDisponibilidad(), e);
                pct(x, 4, u.getMetaDisponibilidad(), e);
                celda(x, 5, u.getEtiquetaDisponibilidad(), e.estado(u.getEstadoDisponibilidad()));
                numero(x, 6, u.getDesconexionesAbruptas(), e.entero);
                numero(x, 7, u.getIncidencias(), e.entero);
                numero(x, 8, u.getDentroSla(), e.entero);
                numero(x, 9, u.getFueraSla(), e.entero);
                pct(x, 10, u.getEnTiempo(), e);
                pct(x, 11, u.getMetaEnTiempo(), e);
                celda(x, 12, u.getEtiquetaEnTiempo(), e.estado(u.getEstadoEnTiempo()));
                horas(x, 13, u.getResolucionPromedio(), e);
                horas(x, 14, u.getMetaResolucion(), e);
                celda(x, 15, u.getEtiquetaResolucion(), e.estado(u.getEstadoResolucion()));
            }
            cerrarTabla(su, 16);

            // ---- Por técnico
            Sheet st = hojaTabla(wb, e, "Por técnico", c, r, new String[]{"Técnico", "Asignadas", "Resueltas",
                "Pendientes", "Dentro SLA", "En plazo", "Fuera SLA", "Sin meta", "% en SLA", "Meta % SLA",
                "% SLA vs meta", "Resolución prom. (h)", "Meta resolución (h)", "Resolución vs meta"},
                    new int[]{34, 11, 11, 11, 11, 10, 11, 10, 11, 12, 20, 18, 18, 20});
            int ft = st.getLastRowNum() + 1;
            for (FilaTecnico x : r.getTecnicos()) {
                Row y = st.createRow(ft++);
                celda(y, 0, x.getNombre(), e.texto);
                numero(y, 1, x.getAsignadas(), e.entero);
                numero(y, 2, x.getResueltas(), e.entero);
                numero(y, 3, x.getPendientes(), e.entero);
                numero(y, 4, x.getDentroSla(), e.entero);
                numero(y, 5, x.getEnPlazo(), e.entero);
                numero(y, 6, x.getFueraSla(), e.entero);
                numero(y, 7, x.getSinMeta(), e.entero);
                pct(y, 8, x.getEnTiempo(), e);
                pct(y, 9, x.getMetaEnTiempo(), e);
                celda(y, 10, x.getEtiquetaEnTiempo(), e.estado(x.getEstadoEnTiempo()));
                horas(y, 11, x.getResolucionPromedio(), e);
                horas(y, 12, x.getMetaResolucion(), e);
                celda(y, 13, x.getEtiquetaResolucion(), e.estado(x.getEstadoResolucion()));
            }
            cerrarTabla(st, 14);

            // ---- Por equipo
            Sheet se = hojaTabla(wb, e, "Por equipo", c, r, new String[]{"Equipo", "Unidad", "Región",
                "Disponibilidad", "Meta", "Disponibilidad vs meta", "Horas monitoreadas", "Horas sin reportar",
                "Desc. abruptas"}, new int[]{20, 40, 18, 14, 10, 22, 18, 18, 13});
            int fe = se.getLastRowNum() + 1;
            for (FilaEquipo x : r.getEquipos()) {
                Row y = se.createRow(fe++);
                celda(y, 0, x.getHostname(), e.texto);
                celda(y, 1, x.getUnidad(), e.texto);
                celda(y, 2, x.getRegion(), e.texto);
                pct(y, 3, x.getDisponibilidad(), e);
                pct(y, 4, x.getMeta(), e);
                celda(y, 5, x.getEtiquetaEstado(), e.estado(x.getEstado()));
                horas(y, 6, x.getHorasMonitoreadas(), e);
                horas(y, 7, x.getHorasFuera(), e);
                numero(y, 8, x.getDesconexionesAbruptas(), e.entero);
            }
            cerrarTabla(se, 9);

            // ---- Incidencias
            Sheet si = hojaTabla(wb, e, "Incidencias", c, r, new String[]{"Folio", "Equipo", "Unidad", "Técnico",
                "Prioridad", "Estado", "Origen", "Registro", "Resolución", "Tiempo de resolución (h)",
                "Límite SLA (h)", "SLA"}, new int[]{11, 20, 36, 28, 11, 12, 10, 17, 17, 22, 14, 12});
            int fi = si.getLastRowNum() + 1;
            for (FilaIncidencia x : r.getIncidencias()) {
                Row y = si.createRow(fi++);
                celda(y, 0, x.getFolio(), e.texto);
                celda(y, 1, x.getHostname(), e.texto);
                celda(y, 2, x.getUnidad(), e.texto);
                celda(y, 3, x.getTecnico(), e.texto);
                celda(y, 4, x.getPrioridad(), e.texto);
                celda(y, 5, x.getEstado(), e.texto);
                celda(y, 6, x.getOrigen(), e.texto);
                fecha(y, 7, x.getFechaRegistro(), e);
                fecha(y, 8, x.getFechaResolucion(), e);
                horas(y, 9, x.getHorasResolucion(), e);
                horas(y, 10, x.getLimiteHoras(), e);
                celda(y, 11, x.getSla(), e.estado(x.getClaseSla()));
            }
            cerrarTabla(si, 12);

            for (int i = 0; i < wb.getNumberOfSheets(); i++) {
                paraImprimir(wb.getSheetAt(i), i > 0);
            }
            wb.setActiveSheet(0);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /** Título, contexto y una fila vacía. Devuelve la siguiente fila libre. */
    private static int encabezadoHoja(Sheet s, Estilos e, String titulo, Contexto c, Reporte r) {
        Row t = s.createRow(0);
        t.setHeightInPoints(26);
        celda(t, 0, titulo, e.titulo);
        celda(s.createRow(1), 0, INSTITUCION, e.tenue);
        celda(s.createRow(2), 0, "Periodo: " + c.periodo() + "   ·   Alcance: " + c.alcance()
                + "   ·   Equipos: " + r.getTotalEquipos() + "   ·   Incidencias: " + r.getTotalIncidencias(), e.texto);
        celda(s.createRow(3), 0, "Generado el " + c.generado()
                + (c.usuario() == null || c.usuario().isBlank() ? "" : " por " + c.usuario()), e.tenue);
        return 5;
    }

    private static Sheet hojaTabla(Workbook wb, Estilos e, String nombre, Contexto c, Reporte r,
            String[] encabezados, int[] anchos) {
        Sheet s = wb.createSheet(nombre);
        int f = encabezadoHoja(s, e, TITULO + " — " + nombre, c, r);
        Row h = s.createRow(f);
        h.setHeightInPoints(30);
        for (int i = 0; i < encabezados.length; i++) {
            celda(h, i, encabezados[i], e.encabezado);
            s.setColumnWidth(i, anchos[i] * 256);
        }
        s.createFreezePane(0, f + 1);
        return s;
    }

    /** Carta horizontal, ajustada a una página de ancho; en las tablas se repite el encabezado. */
    private static void paraImprimir(Sheet s, boolean esTabla) {
        org.apache.poi.ss.usermodel.PrintSetup ps = s.getPrintSetup();
        ps.setLandscape(true);
        ps.setPaperSize(org.apache.poi.ss.usermodel.PrintSetup.LETTER_PAPERSIZE);
        ps.setFitWidth((short) 1);
        ps.setFitHeight((short) 0);
        s.setFitToPage(true);
        s.setHorizontallyCenter(true);
        s.setMargin(Sheet.LeftMargin, 0.4);
        s.setMargin(Sheet.RightMargin, 0.4);
        s.setMargin(Sheet.TopMargin, 0.5);
        s.setMargin(Sheet.BottomMargin, 0.5);
        s.getFooter().setLeft("RMM · " + TITULO);
        s.getFooter().setRight("Página &P de &N");
        if (esTabla) {
            s.setRepeatingRows(new CellRangeAddress(5, 5, -1, -1));
        }
    }

    /** Filtro automático sobre la tabla (encabezado + filas). */
    private static void cerrarTabla(Sheet s, int columnas) {
        int encabezado = 5;
        int ultima = Math.max(encabezado, s.getLastRowNum());
        s.setAutoFilter(new CellRangeAddress(encabezado, ultima, 0, columnas - 1));
    }

    /**
     * Inserta la imagen con su tamaño real (la mitad de sus píxeles, porque se dibuja al
     * doble de resolución). El anclaje se calcula a mano con el ancho de las columnas y
     * el alto de las filas: Picture.resize() de POI la deja en ancho cero si empieza en A.
     */
    private static void imagen(Workbook wb, Sheet s, org.apache.poi.ss.usermodel.Drawing<?> dibujo,
            CreationHelper ch, byte[] png, int col, int fila) {
        java.awt.image.BufferedImage bi;
        try {
            bi = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        int anchoPx = bi.getWidth() / 2;
        int altoPx = bi.getHeight() / 2;
        final int emu = 9525;   // EMU por píxel

        int c2 = col;
        int restante = anchoPx;
        while (restante > anchoColumnaPx(s, c2)) {
            restante -= anchoColumnaPx(s, c2);
            c2++;
        }
        int r2 = fila;
        int restanteAlto = altoPx;
        while (restanteAlto > altoFilaPx(s, r2)) {
            restanteAlto -= altoFilaPx(s, r2);
            r2++;
        }
        ClientAnchor a = ch.createClientAnchor();
        a.setCol1(col);
        a.setRow1(fila);
        a.setDx1(0);
        a.setDy1(0);
        a.setCol2(c2);
        a.setRow2(r2);
        a.setDx2(restante * emu);
        a.setDy2(restanteAlto * emu);
        a.setAnchorType(ClientAnchor.AnchorType.MOVE_DONT_RESIZE);
        dibujo.createPicture(a, wb.addPicture(png, Workbook.PICTURE_TYPE_PNG));
    }

    /** Ancho de columna en píxeles (Calibri 11: 7 px por carácter + 5 de margen). */
    private static int anchoColumnaPx(Sheet s, int c) {
        return Math.max(1, Math.round(s.getColumnWidth(c) / 256f * 7 + 5));
    }

    private static int altoFilaPx(Sheet s, int f) {
        Row r = s.getRow(f);
        float pt = r == null ? s.getDefaultRowHeightInPoints() : r.getHeightInPoints();
        return Math.max(1, Math.round(pt * 96 / 72));
    }

    private static void celda(Row r, int c, String v, CellStyle st) {
        Cell x = r.createCell(c);
        x.setCellValue(v == null ? "" : v);
        x.setCellStyle(st);
    }

    private static void numero(Row r, int c, double v, CellStyle st) {
        Cell x = r.createCell(c);
        x.setCellValue(v);
        x.setCellStyle(st);
    }

    private static void pct(Row r, int c, Double v, Estilos e) {
        if (v == null) {
            celda(r, c, "—", e.textoDer);
        } else {
            numero(r, c, v / 100, e.pct);
        }
    }

    private static void horas(Row r, int c, Double v, Estilos e) {
        if (v == null) {
            celda(r, c, "—", e.textoDer);
        } else {
            numero(r, c, v, e.horas);
        }
    }

    private static void fecha(Row r, int c, Date d, Estilos e) {
        if (d == null) {
            celda(r, c, "—", e.textoDer);
            return;
        }
        Cell x = r.createCell(c);
        // Excel no tiene zona horaria: se guarda la hora local de México
        x.setCellValue(new Date(d.getTime() + ZONA.getOffset(d.getTime()) - TimeZone.getDefault().getOffset(d.getTime())));
        x.setCellStyle(e.fecha);
    }

    private static SimpleDateFormat fecha() {
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.of("es", "MX"));
        f.setTimeZone(ZONA);
        return f;
    }

    /** Estilos de Excel (se crean una sola vez por libro). */
    private static final class Estilos {

        final CellStyle titulo, subtitulo, encabezado, texto, textoDer, tenue, entero, pct, horas, fecha;
        final CellStyle cumple, cerca, noCumple, neutro;

        Estilos(XSSFWorkbook wb) {
            short fmtPct = wb.createDataFormat().getFormat("0.0%");
            short fmtHoras = wb.createDataFormat().getFormat("#,##0.0 \"h\"");
            short fmtEntero = wb.createDataFormat().getFormat("#,##0");
            short fmtFecha = wb.createDataFormat().getFormat("dd/mm/yyyy hh:mm");

            titulo = wb.createCellStyle();
            titulo.setFont(fuente(wb, 16, true, MARINO));

            subtitulo = wb.createCellStyle();
            subtitulo.setFont(fuente(wb, 12, true, TEXTO));

            encabezado = wb.createCellStyle();
            encabezado.setFont(fuente(wb, 10, true, Color.WHITE));
            ((XSSFCellStyle) encabezado).setFillForegroundColor(xcolor(MARINO));
            encabezado.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            encabezado.setVerticalAlignment(VerticalAlignment.CENTER);
            encabezado.setWrapText(true);

            texto = conBorde(wb, fuente(wb, 10, false, TEXTO));
            textoDer = conBorde(wb, fuente(wb, 10, false, TEXTO_SEC));
            textoDer.setAlignment(HorizontalAlignment.RIGHT);

            tenue = wb.createCellStyle();
            tenue.setFont(fuente(wb, 9, false, TEXTO_SEC));

            entero = conBorde(wb, fuente(wb, 10, false, TEXTO));
            entero.setDataFormat(fmtEntero);
            pct = conBorde(wb, fuente(wb, 10, false, TEXTO));
            pct.setDataFormat(fmtPct);
            horas = conBorde(wb, fuente(wb, 10, false, TEXTO));
            horas.setDataFormat(fmtHoras);
            fecha = conBorde(wb, fuente(wb, 10, false, TEXTO));
            fecha.setDataFormat(fmtFecha);
            fecha.setAlignment(HorizontalAlignment.RIGHT);

            cumple = pastilla(wb, new Color(0xE6F6EC), new Color(0x1F6B40));
            cerca = pastilla(wb, new Color(0xFFF4DE), new Color(0x7A4800));
            noCumple = pastilla(wb, new Color(0xFCE8E8), new Color(0x9E1B1B));
            neutro = pastilla(wb, new Color(0xF1F3F5), new Color(0x4A5A68));
        }

        CellStyle estado(String estado) {
            if (estado == null) {
                return neutro;
            }
            return switch (estado) {
                case ReportesBean.CUMPLE -> cumple;
                case ReportesBean.CERCA -> cerca;
                case ReportesBean.NO_CUMPLE -> noCumple;
                default -> neutro;
            };
        }

        private static CellStyle conBorde(XSSFWorkbook wb, XSSFFont f) {
            XSSFCellStyle s = wb.createCellStyle();
            s.setFont(f);
            s.setBorderBottom(BorderStyle.THIN);
            s.setBottomBorderColor(xcolor(LINEA));
            s.setVerticalAlignment(VerticalAlignment.CENTER);
            return s;
        }

        private static CellStyle pastilla(XSSFWorkbook wb, Color fondo, Color tinta) {
            XSSFCellStyle s = (XSSFCellStyle) conBorde(wb, fuente(wb, 10, true, tinta));
            s.setFillForegroundColor(xcolor(fondo));
            s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            s.setAlignment(HorizontalAlignment.CENTER);
            return s;
        }

        private static XSSFFont fuente(XSSFWorkbook wb, int tam, boolean negrita, Color color) {
            XSSFFont f = wb.createFont();
            f.setFontName("Calibri");
            f.setFontHeightInPoints((short) tam);
            f.setBold(negrita);
            f.setColor(xcolor(color));
            return f;
        }

        private static XSSFColor xcolor(Color c) {
            return new XSSFColor(new byte[]{(byte) c.getRed(), (byte) c.getGreen(), (byte) c.getBlue()}, null);
        }
    }

    /** Formato de números para el PDF (igual que la pantalla). */
    public static final class Formato {

        private static final Locale MX = Locale.of("es", "MX");

        private Formato() {
        }

        public static String valor(Double v, String unidadMedida) {
            if (v == null) {
                return "—";
            }
            String num = String.format(MX, "%,.2f", v).replaceAll("\\.?0+$", "");
            return "%".equals(unidadMedida) ? num + " %" : num + " " + unidadMedida;
        }

        public static String porcentaje(Double v) {
            return valor(v, "%");
        }

        public static String horas(Double v) {
            return v == null ? "—" : valor(v, "h");
        }
    }
}
