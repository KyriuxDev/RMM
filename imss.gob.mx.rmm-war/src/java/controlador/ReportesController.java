package controlador;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import excepciones.Excepciones;
import jakarta.annotation.PostConstruct;
import jakarta.ejb.EJB;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.io.Serializable;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TimeZone;
import logica_negocio.Alcance;
import logica_negocio.CatalogoUnidadesBean;
import logica_negocio.ReportesBean;
import logica_negocio.ReportesBean.Reporte;
import modelo.Region;
import modelo.UnidadHomologada;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.primefaces.component.export.ExcelOptions;
import org.primefaces.component.export.PDFOptions;
import org.primefaces.component.export.PDFOrientationType;

/**
 * Controlador de Reportes → Disponibilidad, SLA e incidencias (HU-13).
 *
 * Filtros: periodo (mes actual, mes anterior, últimos 7 o 30 días o
 * personalizado), región y unidad, siempre dentro del alcance del usuario.
 * Las tablas se exportan con p:dataExporter; los pdf* (preProcessor) y xlsx*
 * (postProcessor) agregan el encabezado del reporte (periodo, alcance y fecha
 * de generación).
 *
 * @author kyriux
 */
@Named("reportesCtrl")
@ViewScoped
public class ReportesController implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final String MES_ACTUAL = "MES_ACTUAL";
    public static final String MES_ANTERIOR = "MES_ANTERIOR";
    public static final String ULTIMOS_7 = "ULTIMOS_7";
    public static final String ULTIMOS_30 = "ULTIMOS_30";
    public static final String PERSONALIZADO = "PERSONALIZADO";

    private static final Locale MX = Locale.of("es", "MX");
    /** La misma zona que usan los f:convertDateTime de las vistas. */
    private static final TimeZone ZONA = TimeZone.getTimeZone("America/Mexico_City");

    @EJB
    private ReportesBean reportesBean;

    @EJB
    private CatalogoUnidadesBean catalogoBean;

    @Inject
    private AlcanceController alcance;

    @Inject
    private AuthController authCtrl;

    // Filtros
    private String periodo = MES_ACTUAL;
    private Date fechaInicio;
    private Date fechaFin;
    private Short idRegion;
    private Short idUnidad;

    // Catálogos (sólo lo que el usuario puede ver)
    private List<Region> regiones;
    private List<UnidadHomologada> todasUnidades;
    private List<UnidadHomologada> unidades;
    private final Map<String, String> periodos = new LinkedHashMap<>();

    private Reporte reporte;
    /** Descripción de los filtros con que se generó el reporte (para la exportación). */
    private String descripcionFiltros;

    @PostConstruct
    public void init() {
        periodos.put("Mes actual", MES_ACTUAL);
        periodos.put("Mes anterior", MES_ANTERIOR);
        periodos.put("Últimos 7 días", ULTIMOS_7);
        periodos.put("Últimos 30 días", ULTIMOS_30);
        periodos.put("Personalizado", PERSONALIZADO);

        Alcance alc = alcance.get();
        todasUnidades = alc.filtrarUnidades(catalogoBean.listarUnidadesHomologadas());
        if (alc.isTotal()) {
            regiones = catalogoBean.listarRegiones();
        } else {
            Map<Short, Region> visibles = new LinkedHashMap<>();
            for (UnidadHomologada u : todasUnidades) {
                if (u.getIdRegion() != null) {
                    visibles.putIfAbsent(u.getIdRegion().getIdRegion(), u.getIdRegion());
                }
            }
            regiones = new ArrayList<>(visibles.values());
        }
        unidades = todasUnidades;
        cambiarPeriodo();
        generar();
    }

    /** Botón "Generar reporte". */
    public void generar() {
        try {
            Date[] rango = rango();
            reporte = reportesBean.generar(alcance.get(), rango[0], rango[1], idRegion, idUnidad);
            descripcionFiltros = describirFiltros();
        } catch (Excepciones e) {
            Mensajes.error("formReporte", e, "No se pudo generar el reporte");
        }
    }

    /** Al cambiar el periodo preestablecido, muestra sus fechas en los calendarios. */
    public void cambiarPeriodo() {
        if (!isPersonalizado()) {
            Date[] r = rangoPreestablecido(periodo);
            fechaInicio = r[0];
            fechaFin = new Date(r[1].getTime() - 1);
        } else if (fechaInicio == null || fechaInicio.after(getMaxFechaInicio())) {
            // Ej. "Mes actual" el día 1: inicio y fin serían el mismo día
            fechaInicio = getMaxFechaInicio();
            fechaFin = inicioDelDia(new Date()).getTime();
        }
    }

    /** Al cambiar la región, deja en la lista sólo sus unidades. */
    public void cambiarRegion() {
        if (idRegion == null) {
            unidades = todasUnidades;
        } else {
            unidades = todasUnidades.stream()
                    .filter(u -> u.getIdRegion() != null && idRegion.equals(u.getIdRegion().getIdRegion()))
                    .toList();
        }
        if (idUnidad != null && unidades.stream().noneMatch(u -> idUnidad.equals(u.getIdUnidadHomologada()))) {
            idUnidad = null;
        }
    }

    /** [desde, hasta) del periodo elegido. */
    private Date[] rango() {
        if (!isPersonalizado()) {
            return rangoPreestablecido(periodo);
        }
        if (fechaInicio == null) {
            throw new Excepciones("fechaInicio", "Indique la fecha inicial");
        }
        if (fechaFin == null) {
            throw new Excepciones("fechaFin", "Indique la fecha final");
        }
        Calendar ini = inicioDelDia(fechaInicio);
        Calendar fin = inicioDelDia(fechaFin);
        if (!fin.after(ini)) {
            throw new Excepciones("fechaFin", "La fecha final debe ser posterior a la fecha inicial");
        }
        fin.add(Calendar.DAY_OF_MONTH, 1);   // el día final completo
        return new Date[]{ini.getTime(), fin.getTime()};
    }

    /** Al elegir "Desde": si "Hasta" ya no es posterior, se limpia para que la elija de nuevo. */
    public void cambiarFechaInicio() {
        if (fechaInicio != null && fechaFin != null && !inicioDelDia(fechaFin).after(inicioDelDia(fechaInicio))) {
            fechaFin = null;
        }
    }

    /** Primer día que se puede elegir en "Hasta": el día siguiente a "Desde". */
    public Date getMinFechaFin() {
        if (fechaInicio == null) {
            return null;
        }
        Calendar c = inicioDelDia(fechaInicio);
        c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTime();
    }

    /** Último día que se puede elegir en "Desde": ayer (el fin tiene que ser posterior y no futuro). */
    public Date getMaxFechaInicio() {
        Calendar c = inicioDelDia(new Date());
        c.add(Calendar.DAY_OF_MONTH, -1);
        return c.getTime();
    }

    static Date[] rangoPreestablecido(String codigo) {
        Calendar hoy = inicioDelDia(new Date());
        Calendar ini = (Calendar) hoy.clone();
        Calendar fin = (Calendar) hoy.clone();
        fin.add(Calendar.DAY_OF_MONTH, 1);
        switch (codigo == null ? MES_ACTUAL : codigo) {
            case MES_ANTERIOR -> {
                ini.set(Calendar.DAY_OF_MONTH, 1);
                ini.add(Calendar.MONTH, -1);
                fin = (Calendar) ini.clone();
                fin.add(Calendar.MONTH, 1);
            }
            case ULTIMOS_7 -> ini.add(Calendar.DAY_OF_MONTH, -6);
            case ULTIMOS_30 -> ini.add(Calendar.DAY_OF_MONTH, -29);
            default -> ini.set(Calendar.DAY_OF_MONTH, 1);   // MES_ACTUAL
        }
        return new Date[]{ini.getTime(), fin.getTime()};
    }

    private static SimpleDateFormat formato(String patron) {
        SimpleDateFormat f = new SimpleDateFormat(patron, MX);
        f.setTimeZone(ZONA);
        return f;
    }

    private static Calendar inicioDelDia(Date d) {
        Calendar c = Calendar.getInstance(ZONA, MX);
        c.setTime(d);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c;
    }

    private String describirFiltros() {
        StringBuilder sb = new StringBuilder();
        Alcance alc = alcance.get();
        if (idUnidad != null) {
            sb.append(nombreUnidad(idUnidad));
        } else if (idRegion != null) {
            sb.append("Región ").append(nombreRegion(idRegion));
        } else {
            sb.append(alc.isTotal() ? "Todo el OOAD" : "Unidades a su cargo (" + alc.getUnidades().size() + ")");
        }
        return sb.toString();
    }

    private String nombreUnidad(Short id) {
        return todasUnidades.stream().filter(u -> id.equals(u.getIdUnidadHomologada()))
                .map(UnidadHomologada::getNombre).findFirst().orElse("Unidad " + id);
    }

    private String nombreRegion(Short id) {
        return regiones.stream().filter(r -> id.equals(r.getIdRegion()))
                .map(Region::getNombre).findFirst().orElse(String.valueOf(id));
    }

    // ------------------------------------------------------------------
    // Textos de la pantalla
    // ------------------------------------------------------------------

    /** "01/11/2026 – 30/11/2026" (el fin del periodo es exclusivo). */
    public String getTextoPeriodo() {
        if (reporte == null) {
            return "";
        }
        SimpleDateFormat f = formato("dd/MM/yyyy");
        Date finInclusivo = new Date(reporte.getHasta().getTime() - 1);
        return f.format(reporte.getDesde()) + " – " + f.format(finInclusivo);
    }

    public String getTextoGenerado() {
        return reporte == null ? "" : formato("dd/MM/yyyy HH:mm").format(reporte.getGenerado());
    }

    /** "98.5 %", "12.3 h" o "—". */
    public String valor(Double v, String unidadMedida) {
        if (v == null) {
            return "—";
        }
        String num = String.format(MX, "%,.2f", v).replaceAll("\\.?0+$", "");
        return "%".equals(unidadMedida) ? num + " %" : num + " " + unidadMedida;
    }

    public String porcentaje(Double v) {
        return valor(v, "%");
    }

    public String horas(Double v) {
        return v == null ? "—" : valor(v, "h");
    }

    /** Ancho de la barra de disponibilidad (0–100). */
    public double ancho(Double v) {
        return v == null ? 0 : Math.max(0, Math.min(100, v));
    }

    // ------------------------------------------------------------------
    // Exportación (p:dataExporter)
    // ------------------------------------------------------------------

    /** Nombre del archivo: reporte-disponibilidad-sla_unidades_20261101-20261130. */
    public String nombreArchivo(String tabla) {
        if (reporte == null) {
            return "reporte-disponibilidad-sla_" + tabla;
        }
        SimpleDateFormat f = formato("yyyyMMdd");
        return "reporte-disponibilidad-sla_" + tabla + "_" + f.format(reporte.getDesde())
                + "-" + f.format(new Date(reporte.getHasta().getTime() - 1));
    }

    /** Título de cada tabla en la exportación. */
    private String tituloTabla(String tabla) {
        return switch (Objects.requireNonNullElse(tabla, "")) {
            case "unidades" -> "Disponibilidad y SLA por unidad";
            case "equipos" -> "Disponibilidad por equipo";
            case "incidencias" -> "Incidencias del periodo";
            default -> "Disponibilidad, SLA e incidencias";
        };
    }

    private List<String> lineasEncabezado(String tabla) {
        List<String> l = new ArrayList<>();
        l.add("IMSS · RMM — " + tituloTabla(tabla));
        l.add("Periodo: " + getTextoPeriodo() + "   ·   Alcance: " + (descripcionFiltros == null ? "" : descripcionFiltros));
        String usuario = authCtrl.getUsuario() == null ? "" : "   ·   Generado por: " + authCtrl.getUsuario().getNombre();
        l.add("Generado: " + getTextoGenerado() + usuario);
        return l;
    }

    // PrimeFaces llama al pre/postProcessor sólo con el documento: un método por tabla.

    public void pdfUnidades(Object documento) {
        encabezadoPdf(documento, "unidades");
    }

    public void pdfEquipos(Object documento) {
        encabezadoPdf(documento, "equipos");
    }

    public void pdfIncidencias(Object documento) {
        encabezadoPdf(documento, "incidencias");
    }

    public void xlsxUnidades(Object documento) {
        encabezadoXlsx(documento, "unidades");
    }

    public void xlsxEquipos(Object documento) {
        encabezadoXlsx(documento, "equipos");
    }

    public void xlsxIncidencias(Object documento) {
        encabezadoXlsx(documento, "incidencias");
    }

    /** Antes de la tabla: hoja horizontal y encabezado con periodo y alcance. */
    private void encabezadoPdf(Object documento, String tabla) {
        Document pdf = (Document) documento;
        if (!pdf.isOpen()) {
            pdf.setPageSize(PageSize.LETTER.rotate());
            pdf.setMargins(28, 28, 28, 28);
            pdf.open();
        }
        try {
            List<String> lineas = lineasEncabezado(tabla);
            Font titulo = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 13);
            Font normal = FontFactory.getFont(FontFactory.HELVETICA, 9);
            pdf.add(new Paragraph(lineas.get(0), titulo));
            for (int i = 1; i < lineas.size(); i++) {
                pdf.add(new Paragraph(lineas.get(i), normal));
            }
            Paragraph espacio = new Paragraph(" ", normal);
            pdf.add(espacio);
        } catch (DocumentException e) {
            throw new IllegalStateException("No se pudo armar el encabezado del PDF", e);
        }
    }

    /** Después de la tabla: recorre las filas y escribe el encabezado arriba. */
    private void encabezadoXlsx(Object documento, String tabla) {
        Workbook wb = (Workbook) documento;
        if (wb.getNumberOfSheets() == 0) {
            return;
        }
        Sheet hoja = wb.getSheetAt(0);
        List<String> lineas = lineasEncabezado(tabla);
        int n = lineas.size() + 1;   // más una fila vacía
        if (hoja.getPhysicalNumberOfRows() > 0) {
            hoja.shiftRows(hoja.getFirstRowNum(), hoja.getLastRowNum(), n);
        }
        CellStyle negrita = wb.createCellStyle();
        org.apache.poi.ss.usermodel.Font fuente = wb.createFont();
        fuente.setBold(true);
        fuente.setFontHeightInPoints((short) 13);
        negrita.setFont(fuente);
        for (int i = 0; i < lineas.size(); i++) {
            Row fila = hoja.createRow(i);
            fila.createCell(0).setCellValue(lineas.get(i));
            if (i == 0) {
                fila.getCell(0).setCellStyle(negrita);
            }
        }
    }

    public PDFOptions getOpcionesPdf() {
        PDFOptions o = new PDFOptions();
        o.setOrientation(PDFOrientationType.LANDSCAPE);
        o.setFacetBgColor("#1B3A57");
        o.setFacetFontColor("#FFFFFF");
        o.setFacetFontStyle("BOLD");
        o.setCellFontSize("8");
        return o;
    }

    public ExcelOptions getOpcionesExcel() {
        ExcelOptions o = new ExcelOptions();
        o.setFacetBgColor("#1B3A57");
        o.setFacetFontColor("#FFFFFF");
        o.setFacetFontStyle("BOLD");
        o.setAutoSizeColumn(true);
        return o;
    }

    // ------------------------------------------------------------------
    // Getters y setters
    // ------------------------------------------------------------------

    public boolean isPersonalizado() {
        return PERSONALIZADO.equals(periodo);
    }

    public boolean isSinUnidades() {
        return alcance.get().isSinUnidades();
    }

    public Reporte getReporte() {
        return reporte;
    }

    public String getDescripcionFiltros() {
        return descripcionFiltros;
    }

    public Map<String, String> getPeriodos() {
        return periodos;
    }

    public String getPeriodo() {
        return periodo;
    }

    public void setPeriodo(String periodo) {
        this.periodo = periodo;
    }

    public Date getFechaInicio() {
        return fechaInicio;
    }

    public void setFechaInicio(Date fechaInicio) {
        this.fechaInicio = fechaInicio;
    }

    public Date getFechaFin() {
        return fechaFin;
    }

    public void setFechaFin(Date fechaFin) {
        this.fechaFin = fechaFin;
    }

    public Date getHoy() {
        return new Date();
    }

    public Short getIdRegion() {
        return idRegion;
    }

    public void setIdRegion(Short idRegion) {
        this.idRegion = idRegion;
    }

    public Short getIdUnidad() {
        return idUnidad;
    }

    public void setIdUnidad(Short idUnidad) {
        this.idUnidad = idUnidad;
    }

    public List<Region> getRegiones() {
        return regiones;
    }

    public List<UnidadHomologada> getUnidades() {
        return unidades;
    }

    public int getMaxDias() {
        return ReportesBean.MAX_DIAS;
    }
}
