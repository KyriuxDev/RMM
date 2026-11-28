package controlador;

import jakarta.annotation.PostConstruct;
import jakarta.ejb.EJB;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Named;
import java.io.Serializable;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import logica_negocio.IngestaBean;
import logica_negocio.InventarioBean;
import modelo.Area;
import modelo.Equipo;

/**
 * Inventario → Agentes (HU-1): qué equipos tienen el agente instalado, qué
 * versión reportan y cuándo fue su último contacto.
 *
 *   - Con agente: el equipo ha mandado al menos una señal.
 *   - Al día: reporta la versión que se distribuye (rmm.agente.versionActual).
 *   - Desactualizado: otra versión, o un agente anterior a 1.1.0 (no la reportaba).
 *   - Sin reportar: con agente, pero más de 24 h sin señal.
 *   - Sin agente: alta manual que nunca ha reportado.
 *
 * @author kyriux
 */
@Named("agentesCtrl")
@ViewScoped
public class AgentesController implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final String CON_AGENTE = "CON_AGENTE";
    public static final String AL_DIA = "AL_DIA";
    public static final String DESACTUALIZADO = "DESACTUALIZADO";
    public static final String SIN_REPORTE = "SIN_REPORTE";
    public static final String SIN_AGENTE = "SIN_AGENTE";

    private static final long DIA_MS = 24L * 3600 * 1000;

    @jakarta.inject.Inject
    private AlcanceController alcance;

    @EJB
    private InventarioBean inventarioBean;

    private String texto;
    private String filtro = CON_AGENTE;

    private List<Equipo> todos;
    private List<Equipo> equipos;

    @PostConstruct
    public void init() {
        consultar();
    }

    public void consultar() {
        todos = inventarioBean.listarEquipos(texto, null, null).stream()
                .filter(Equipo::getEstaActivo)
                .filter(alcance::permite)   // alcance por unidad
                .collect(Collectors.toList());
        aplicarFiltro();
    }

    public void filtrar(String nuevo) {
        filtro = nuevo == null ? "" : nuevo;
        aplicarFiltro();
    }

    public void limpiar() {
        texto = null;
        filtro = CON_AGENTE;
        consultar();
    }

    private void aplicarFiltro() {
        equipos = todos.stream().filter(criterio(filtro)).collect(Collectors.toList());
    }

    private Predicate<Equipo> criterio(String f) {
        long ahora = System.currentTimeMillis();
        return switch (f == null ? "" : f) {
            case CON_AGENTE -> this::conAgente;
            case AL_DIA -> e -> conAgente(e) && alDia(e);
            case DESACTUALIZADO -> e -> conAgente(e) && !alDia(e);
            case SIN_REPORTE -> e -> conAgente(e) && ahora - e.getUltimaSenal().getTime() > DIA_MS;
            case SIN_AGENTE -> e -> !conAgente(e);
            default -> e -> true;
        };
    }

    private boolean conAgente(Equipo e) {
        return e.getUltimaSenal() != null;
    }

    private boolean alDia(Equipo e) {
        return getVersionActual().equals(e.getVersionAgente());
    }

    // ------------------------------------------------------------------
    // Datos para la vista
    // ------------------------------------------------------------------

    public long contar(String f) {
        return todos.stream().filter(criterio(f)).count();
    }

    public boolean elegido(String f) {
        return (filtro == null ? "" : filtro).equals(f);
    }

    public String getVersionActual() {
        return IngestaBean.versionAgenteActual();
    }

    /** "1.1.0", "Anterior a 1.1.0" o "Sin agente". */
    public String version(Equipo e) {
        if (!conAgente(e)) {
            return "Sin agente";
        }
        return e.getVersionAgente() == null ? "Anterior a 1.1.0" : e.getVersionAgente();
    }

    public String claseVersion(Equipo e) {
        if (!conAgente(e)) {
            return "";
        }
        return alDia(e) ? "estado-activo" : "estado-alerta";
    }

    public String unidad(Equipo e) {
        Area a = e.getIdArea();
        return a == null || a.getIdUnidadHomologada() == null ? "Sin área asignada" : a.getIdUnidadHomologada().getNombre();
    }

    public String fecha(Date d) {
        return d == null ? "—" : new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("es-MX")).format(d);
    }

    /** "Hace 3 min", "Hace 5 h", "Hace 2 d" o "Nunca". */
    public String haceCuanto(Date d) {
        if (d == null) {
            return "Nunca";
        }
        long min = Math.max(0, (System.currentTimeMillis() - d.getTime()) / 60000);
        if (min < 60) {
            return "Hace " + min + " min";
        }
        if (min < 60 * 24) {
            return "Hace " + (min / 60) + " h";
        }
        return "Hace " + (min / (60 * 24)) + " d";
    }

    /** Último contacto de más de 24 h: se resalta. */
    public boolean viejo(Equipo e) {
        return conAgente(e) && System.currentTimeMillis() - e.getUltimaSenal().getTime() > DIA_MS;
    }

    public String claseEstado(Equipo e) {
        String s = e.getEstadoConexion();
        return "ONLINE".equals(s) ? "estado-activo" : "ALERTA".equals(s) ? "estado-alerta" : "";
    }

    public String getTexto() {
        return texto;
    }

    public void setTexto(String texto) {
        this.texto = texto;
    }

    public List<Equipo> getEquipos() {
        return equipos;
    }
}
