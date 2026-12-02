package controlador;

import excepciones.Excepciones;
import jakarta.annotation.PostConstruct;
import jakarta.ejb.EJB;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.json.Json;
import jakarta.json.JsonArrayBuilder;
import java.io.ByteArrayInputStream;
import java.io.Serializable;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import logica_negocio.Alcance;
import logica_negocio.CatalogoUnidadesBean;
import logica_negocio.ReportesBean;
import logica_negocio.ReportesBean.FilaTecnico;
import logica_negocio.ReportesBean.FilaUnidad;
import logica_negocio.ReportesBean.Reporte;
import modelo.Region;
import modelo.UnidadHomologada;
import org.primefaces.model.DefaultStreamedContent;
import org.primefaces.model.StreamedContent;
import reportes.ExportadorReporte;
import reportes.GraficasReporte;

/**
 * Controlador de Reportes → Disponibilidad, SLA e incidencias (HU-13).
 *
 * Filtros: periodo (mes actual, mes anterior, últimos 7 o 30 días o
 * personalizado), región y unidad, siempre dentro del alcance del usuario.
 * El reporte completo (indicadores, gráficas y las cuatro tablas) se descarga
 * en PDF o Excel con p:fileDownload (reportes/ExportadorReporte). Las gráficas
 * de la pantalla reciben sus datos en JSON (getGrafica*).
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
        // "Mes actual" el día 1: Desde = hoy y el mínimo (mañana) quedaría después del máximo (hoy);
        // PrimeFaces lanza "minimum date must be less than maximum date". En ese caso no se pone mínimo.
        return c.getTime().after(getHoy()) ? null : c.getTime();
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
    // Gráficas de la pantalla (resources/js/reportes/graficas-reporte.js)
    // ------------------------------------------------------------------

    /** {labels, valores, metas, estados, equipos}: las unidades de menor disponibilidad. */
    public String getGraficaDisponibilidad() {
        JsonArrayBuilder labels = Json.createArrayBuilder(), valores = Json.createArrayBuilder(),
                metas = Json.createArrayBuilder(), estados = Json.createArrayBuilder(),
                equipos = Json.createArrayBuilder();
        if (reporte != null) {
            for (FilaUnidad u : GraficasReporte.unidadesParaGrafica(reporte.getUnidades())) {
                labels.add(u.getUnidad() == null ? "—" : u.getUnidad());
                valores.add(u.getDisponibilidad());
                if (u.getMetaDisponibilidad() == null) {
                    metas.addNull();
                } else {
                    metas.add(u.getMetaDisponibilidad());
                }
                estados.add(u.getEstadoDisponibilidad() == null ? ReportesBean.SIN_META : u.getEstadoDisponibilidad());
                equipos.add(u.getEquipos());
            }
        }
        return Json.createObjectBuilder().add("labels", labels).add("valores", valores).add("metas", metas)
                .add("estados", estados).add("equipos", equipos).build().toString();
    }

    /** {labels, dentro, enPlazo, fuera, sinMeta, totales}: los técnicos con más incidencias. */
    public String getGraficaTecnicos() {
        JsonArrayBuilder labels = Json.createArrayBuilder(), dentro = Json.createArrayBuilder(),
                enPlazo = Json.createArrayBuilder(), fuera = Json.createArrayBuilder(),
                sinMeta = Json.createArrayBuilder(), totales = Json.createArrayBuilder();
        if (reporte != null) {
            for (FilaTecnico t : GraficasReporte.tecnicosParaGrafica(reporte.getTecnicos())) {
                labels.add(t.getNombre());
                dentro.add(t.getDentroSla());
                enPlazo.add(t.getEnPlazo());
                fuera.add(t.getFueraSla());
                sinMeta.add(t.getSinMeta());
                totales.add(t.getAsignadas());
            }
        }
        return Json.createObjectBuilder().add("labels", labels).add("dentro", dentro).add("enPlazo", enPlazo)
                .add("fuera", fuera).add("sinMeta", sinMeta).add("totales", totales).build().toString();
    }

    /** "Se muestran las 15 unidades con menor disponibilidad (de 40)". */
    public String getNotaGraficaUnidades() {
        if (reporte == null) {
            return null;
        }
        long conDatos = reporte.getUnidades().stream().filter(u -> u.getDisponibilidad() != null).count();
        int n = GraficasReporte.unidadesParaGrafica(reporte.getUnidades()).size();
        return conDatos > n ? "Las " + n + " unidades con menor disponibilidad (de " + conDatos + ")" : null;
    }

    public String getNotaGraficaTecnicos() {
        if (reporte == null) {
            return null;
        }
        int n = GraficasReporte.tecnicosParaGrafica(reporte.getTecnicos()).size();
        return reporte.getTecnicos().size() > n
                ? "Los " + n + " técnicos con más incidencias (de " + reporte.getTecnicos().size() + ")" : null;
    }

    // ------------------------------------------------------------------
    // Descarga del reporte completo (p:fileDownload)
    // ------------------------------------------------------------------

    public StreamedContent getDescargaPdf() {
        byte[] b = ExportadorReporte.pdf(reporte, contexto());
        return DefaultStreamedContent.builder()
                .name(nombreArchivo() + ".pdf")
                .contentType("application/pdf")
                .contentLength((long) b.length)
                .stream(() -> new ByteArrayInputStream(b))
                .build();
    }

    public StreamedContent getDescargaExcel() {
        byte[] b = ExportadorReporte.excel(reporte, contexto());
        return DefaultStreamedContent.builder()
                .name(nombreArchivo() + ".xlsx")
                .contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .contentLength((long) b.length)
                .stream(() -> new ByteArrayInputStream(b))
                .build();
    }

    private ExportadorReporte.Contexto contexto() {
        return new ExportadorReporte.Contexto(getTextoPeriodo(),
                descripcionFiltros == null ? "" : descripcionFiltros, getTextoGenerado(),
                authCtrl.getUsuario() == null ? "" : authCtrl.getUsuario().getNombre());
    }

    /** reporte-disponibilidad-sla_20261101-20261130 */
    private String nombreArchivo() {
        if (reporte == null) {
            return "reporte-disponibilidad-sla";
        }
        SimpleDateFormat f = formato("yyyyMMdd");
        return "reporte-disponibilidad-sla_" + f.format(reporte.getDesde())
                + "-" + f.format(new Date(reporte.getHasta().getTime() - 1));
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
