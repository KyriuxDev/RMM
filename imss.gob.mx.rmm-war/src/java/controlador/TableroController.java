package controlador;

import jakarta.annotation.PostConstruct;
import jakarta.ejb.EJB;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.json.Json;
import jakarta.json.JsonArrayBuilder;
import java.io.Serializable;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import logica_negocio.TablerosBean;
import logica_negocio.TablerosBean.FilaUnidad;
import logica_negocio.TablerosBean.Resumen;
import modelo.Area;
import modelo.Equipo;

/**
 * Tableros → Vista general (PR-03, SD-04a). Mismo diseño que el inicio de la
 * intranet: saludo, indicadores, equipos por unidad y lo que lleva más tiempo
 * sin señal, más el mapa.
 *
 * @author kyriux
 */
@Named("tableroCtrl")
@ViewScoped
public class TableroController implements Serializable {

    private static final long serialVersionUID = 1L;

    private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");
    private static final Locale ES_MX = Locale.forLanguageTag("es-MX");

    @EJB
    private TablerosBean tablerosBean;

    @Inject
    private AlcanceController alcance;

    @Inject
    private AuthController authCtrl;

    private Resumen resumen;
    private List<FilaUnidad> unidades;
    private List<Equipo> sinSenal;

    @PostConstruct
    public void init() {
        actualizar();
    }

    /** SD-04a consultarIndicadores(): también lo llama el botón "Actualizar". */
    public void actualizar() {
        // Alcance por unidad: sin "Todas las unidades", sólo las unidades a cargo del usuario
        resumen = tablerosBean.resumen(alcance.get());
        unidades = tablerosBean.equiposPorUnidad(alcance.get());
        sinSenal = tablerosBean.sinSenal(8, alcance.get());
    }

    /** "Buenos días, Tania" según la hora. */
    public String getSaludo() {
        int h = ZonedDateTime.now(ZONA).getHour();
        String s = h < 12 ? "Buenos días" : h < 19 ? "Buenas tardes" : "Buenas noches";
        String nombre = authCtrl.getUsuario() == null ? null : authCtrl.getUsuario().getNombre();
        return nombre == null ? s : s + ", " + nombre.trim().split("\\s+")[0];
    }

    /** "jueves 19 de noviembre de 2026" */
    public String getHoy() {
        return ZonedDateTime.now(ZONA).format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'de' y", ES_MX));
    }

    /** Cuánto lleva sin señal: "hace 3 h", "hace 2 d" o "nunca ha reportado". */
    public String haceCuanto(Date fecha) {
        if (fecha == null) {
            return "Nunca ha reportado";
        }
        long min = Math.max(0, Duration.between(fecha.toInstant(), ZonedDateTime.now(ZONA).toInstant()).toMinutes());
        if (min < 60) {
            return "Hace " + min + " min";
        }
        if (min < 60 * 24) {
            return "Hace " + (min / 60) + " h";
        }
        return "Hace " + (min / (60 * 24)) + " d";
    }

    public String unidad(Equipo e) {
        Area a = e.getIdArea();
        return a == null || a.getIdUnidadHomologada() == null ? "Sin área asignada" : a.getIdUnidadHomologada().getNombre();
    }

    /** Clase del color de la barra de disponibilidad. */
    public String claseDisponibilidad(long porcentaje) {
        return porcentaje >= 90 ? "buena" : porcentaje >= 70 ? "regular" : "mala";
    }

    /** Unidades que caben en la gráfica de la Vista general (las de más equipos). */
    private static final int UNIDADES_VISTA_GENERAL = 8;

    /**
     * HU-12: datos de la gráfica de equipos por unidad, en JSON para Chart.js
     * (resources/js/tableros/graficas.js). Colores de estado validados para
     * daltonismo: en línea #1F7A45, con alerta #E6A817, sin conexión #9AA6B2.
     *
     * @param todas true = todas las unidades (Indicadores por unidad);
     *              false = las 8 con más equipos (Vista general)
     */
    public String graficaUnidades(boolean todas) {
        List<FilaUnidad> filas = unidades.stream()
                .filter(u -> u.getTotal() > 0)
                .sorted(Comparator.comparingLong(FilaUnidad::getTotal).reversed())
                .limit(todas ? Long.MAX_VALUE : UNIDADES_VISTA_GENERAL)
                .toList();
        JsonArrayBuilder etiquetas = Json.createArrayBuilder();
        JsonArrayBuilder ids = Json.createArrayBuilder();
        JsonArrayBuilder total = Json.createArrayBuilder();
        JsonArrayBuilder enLinea = Json.createArrayBuilder();
        JsonArrayBuilder conAlerta = Json.createArrayBuilder();
        JsonArrayBuilder sinConexion = Json.createArrayBuilder();
        for (FilaUnidad u : filas) {
            etiquetas.add(u.getNombre() == null ? "Sin nombre" : u.getNombre());
            if (u.getIdUnidadHomologada() == null) {
                ids.addNull();
            } else {
                ids.add(u.getIdUnidadHomologada().intValue());
            }
            total.add(u.getTotal());
            enLinea.add(u.getEnLinea());
            conAlerta.add(u.getConAlerta());
            sinConexion.add(u.getSinConexion());
        }
        return Json.createObjectBuilder()
                .add("labels", etiquetas)
                .add("ids", ids)
                .add("total", total)
                .add("enLinea", enLinea)
                .add("conAlerta", conAlerta)
                .add("sinConexion", sinConexion)
                .build().toString();
    }

    /**
     * Unidades con coordenadas para el mapa de la Vista general, en JSON
     * (resources/js/tableros/mapa.js). Las que no tienen coordenadas no se dibujan.
     */
    public String getMapaUnidadesJson() {
        jakarta.json.JsonArrayBuilder arr = Json.createArrayBuilder();
        for (FilaUnidad u : unidades) {
            if (u.getLatitud() == null || u.getLongitud() == null || u.getTotal() == 0) {
                continue;
            }
            arr.add(Json.createObjectBuilder()
                    .add("id", u.getIdUnidadHomologada().intValue())
                    .add("nombre", u.getNombre() == null ? "Sin nombre" : u.getNombre())
                    .add("lat", u.getLatitud())
                    .add("lng", u.getLongitud())
                    .add("total", u.getTotal())
                    .add("enLinea", u.getEnLinea())
                    .add("conAlerta", u.getConAlerta())
                    .add("sinConexion", u.getSinConexion())
                    .add("disponibilidad", u.getDisponibilidad()));
        }
        return arr.build().toString();
    }

    /** Unidades con equipos que todavía no tienen coordenadas (para avisar bajo el mapa). */
    public long getUnidadesSinCoordenadas() {
        return unidades.stream()
                .filter(u -> u.getTotal() > 0 && (u.getLatitud() == null || u.getLongitud() == null))
                .count();
    }

    /** ¿Hay más unidades de las que caben en la gráfica de la Vista general? */
    public boolean isHayMasUnidades() {
        return unidades.stream().filter(u -> u.getTotal() > 0).count() > UNIDADES_VISTA_GENERAL;
    }

    /** Porcentaje de equipos de la unidad que están en ALERTA. */
    public long porcentajeConAlerta(FilaUnidad u) {
        return u.getTotal() == 0 ? 0 : Math.round(100.0 * u.getConAlerta() / u.getTotal());
    }

    public Resumen getResumen() {
        return resumen;
    }

    /** Unidades de la que tiene más equipos a la que tiene menos (Indicadores por unidad). */
    public List<FilaUnidad> getUnidadesPorTotal() {
        return unidades.stream()
                .sorted(Comparator.comparingLong(FilaUnidad::getTotal).reversed())
                .toList();
    }

    /** Vista general: las 5 unidades con equipos que tienen la disponibilidad más baja. */
    public List<FilaUnidad> getUnidadesMenorDisponibilidad() {
        return unidades.stream()
                .filter(u -> u.getTotal() > 0)
                .sorted(Comparator.comparingLong(FilaUnidad::getDisponibilidad)
                        .thenComparing(Comparator.comparingLong(FilaUnidad::getTotal).reversed()))
                .limit(5)
                .toList();
    }

    public List<FilaUnidad> getUnidades() {
        return unidades;
    }

    public List<Equipo> getSinSenal() {
        return sinSenal;
    }
}
