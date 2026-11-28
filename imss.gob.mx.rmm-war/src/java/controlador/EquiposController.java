package controlador;

import jakarta.annotation.PostConstruct;
import jakarta.ejb.EJB;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Named;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.List;
import java.util.stream.Collectors;
import logica_negocio.CatalogoUnidadesBean;
import logica_negocio.InventarioBean;
import modelo.Area;
import modelo.ClasificacionUnidad;
import modelo.Equipo;
import modelo.UnidadHomologada;

/**
 * Controlador de Inventario → Equipos (PR-12 Inventario de equipos, versión
 * básica; SN-05a / SN-05c).
 *
 *   - Tarjetas de resumen (Total, Online, Offline, Alerta, Inactivos): clic = filtrar por estado.
 *   - Filtro (estilo Zabbix): texto (hostname, MAC, IP, hospital o servicio), hospital / sede
 *     y estado; se aplica con "Aplicar" (consultarInventario) y "Restablecer" lo limpia.
 *   - Desde cada renglón se abre la edición, donde también está la baja (SD-05c).
 *
 * El resumen cuenta los equipos con el texto y el hospital elegidos, pero sin el
 * filtro de estado, para que cada tarjeta muestre cuántos hay de ese estado.
 *
 * HU-11: filtros combinados por tipo de unidad (médica, administrativa, ...),
 * subtipo (hospitales, UMF, subdelegaciones, ...) y una o varias unidades; y
 * "Agrupar por" unidad o tipo de unidad (un panel por grupo con sus totales).
 *
 * @author kyriux
 */
@Named("equiposCtrl")
@ViewScoped
public class EquiposController implements Serializable {

    private static final long serialVersionUID = 1L;

    @jakarta.inject.Inject
    private AlcanceController alcance;

    @EJB
    private InventarioBean inventarioBean;

    @EJB
    private CatalogoUnidadesBean catalogoBean;

    // Filtros
    private String texto;
    private String estado;
    private Short idUnidadHomologada;          // ?unidad=N (Vista general, mapa)
    private String tipoUnidad;                // HU-11: "UNIDADES MEDICAS", "ADMINISTRATIVAS", ...
    private String subtipoUnidad;             // HU-11: "HOSPITALES", "UMF", ...
    private List<Short> unidades = new ArrayList<>();   // HU-11: varias unidades
    private String agrupar = "";              // HU-11: "", "UNIDAD" o "TIPO"

    // Datos de la pantalla
    private List<UnidadHomologada> hospitales;
    private List<Equipo> todos;      // con texto y hospital, sin filtro de estado (para el resumen)
    /** id de unidad → "Ana López, Juan Pérez" (encargados de Administración → Unidades). */
    private java.util.Map<Short, String> encargados = new java.util.HashMap<>();
    private List<Equipo> equipos;    // lo que muestra la tabla

    @PostConstruct
    public void init() {
        hospitales = alcance.get().filtrarUnidades(catalogoBean.listarUnidadesHomologadas());
        cargarEncargados();
        consultarInventario();
    }

    /** SN-05a consultarInventario(filtros). */
    public void consultarInventario() {
        // Con una sola unidad la filtra la consulta; tipo, subtipo y varias unidades, aquí
        Short una = unidades.size() == 1 ? unidades.get(0) : null;
        todos = inventarioBean.listarEquipos(texto, null, una).stream()
                .filter(alcance::permite)   // alcance por unidad
                .filter(this::cumpleUnidad)
                .collect(Collectors.toList());
        aplicarEstado();
    }

    /** HU-11: ¿el equipo pasa los filtros de tipo, subtipo y unidades? */
    private boolean cumpleUnidad(Equipo e) {
        if (tipoUnidad == null && subtipoUnidad == null && unidades.isEmpty()) {
            return true;
        }
        UnidadHomologada u = e.getIdArea() == null ? null : e.getIdArea().getIdUnidadHomologada();
        if (u == null) {
            return false;   // sin unidad asignada no entra en ningún filtro de unidad
        }
        if (!unidades.isEmpty() && !unidades.contains(u.getIdUnidadHomologada())) {
            return false;
        }
        ClasificacionUnidad c = u.getIdClasificacion();
        if (tipoUnidad != null && (c == null || !tipoUnidad.equals(c.getTipoUnidad()))) {
            return false;
        }
        return subtipoUnidad == null || (c != null && subtipoUnidad.equals(c.getSubTipoUnidad()));
    }

    /** Al cambiar el tipo se limpia el subtipo y las unidades que ya no aplican. */
    public void cambioTipo() {
        subtipoUnidad = null;
        depurarUnidades();
    }

    public void cambioSubtipo() {
        depurarUnidades();
    }

    private void depurarUnidades() {
        Set<Short> validas = getOpcionesUnidad().stream()
                .map(UnidadHomologada::getIdUnidadHomologada).collect(Collectors.toSet());
        unidades = unidades.stream().filter(validas::contains).collect(Collectors.toCollection(ArrayList::new));
    }

    /**
     * f:viewAction: desde la Vista general se llega con ?estado=ONLINE o ?unidad=N
     * (los f:viewParam ya pusieron el filtro); se vuelve a consultar con él.
     */
    public void aplicarParametros() {
        // Sólo al abrir la página (f:viewAction no corre en postback): ?unidad=N pasa
        // a ser la unidad elegida en el filtro de unidades (HU-11), que ya se puede quitar.
        if (idUnidadHomologada != null) {
            unidades = new ArrayList<>(List.of(idUnidadHomologada));
        }
        if (estado != null || idUnidadHomologada != null || (texto != null && !texto.isBlank())) {
            consultarInventario();
        }
    }

    /** Clic en una tarjeta del resumen ("" = todos). */
    public void filtrarEstado(String nuevo) {
        estado = nuevo == null || nuevo.isBlank() ? null : nuevo;
        aplicarEstado();
    }

    public void limpiarFiltros() {
        texto = null;
        estado = null;
        idUnidadHomologada = null;
        tipoUnidad = null;
        subtipoUnidad = null;
        unidades = new ArrayList<>();
        agrupar = "";
        consultarInventario();
    }

    private void aplicarEstado() {
        equipos = estado == null ? todos
                : todos.stream().filter(e -> estado.equals(e.getEstadoConexion())).collect(Collectors.toList());
    }

    public boolean isHayFiltros() {
        return (texto != null && !texto.isBlank()) || estado != null
                || tipoUnidad != null || subtipoUnidad != null || !unidades.isEmpty();
    }

    /** Cuántos equipos hay con ese estado ("" = total). */
    public long contar(String est) {
        if (todos == null) {
            return 0;
        }
        if (est == null || est.isBlank()) {
            return todos.size();
        }
        return todos.stream().filter(e -> est.equals(e.getEstadoConexion())).count();
    }

    /** true si la tarjeta de ese estado es la elegida ("" = Total). */
    public boolean elegido(String est) {
        return (est == null || est.isBlank()) ? estado == null : est.equals(estado);
    }

    public String hospital(Equipo e) {
        Area a = e.getIdArea();
        return a == null || a.getIdUnidadHomologada() == null ? null : a.getIdUnidadHomologada().getNombre();
    }

    public String area(Equipo e) {
        Area a = e.getIdArea();
        if (a == null || a.getIdUnidadCc() == null || a.getIdUnidadCc().getClaveCc() == null) {
            return null;
        }
        return a.getIdUnidadCc().getClaveCc().getDescripcion();
    }

    /** Clase CSS de la pastilla de estado. */
    public String claseEstado(Equipo e) {
        String s = e.getEstadoConexion();
        if ("ONLINE".equals(s)) {
            return "estado-activo";
        }
        if ("ALERTA".equals(s)) {
            return "estado-alerta";
        }
        if (InventarioBean.ESTADO_INACTIVO.equals(s)) {
            return "estado-inactivo";
        }
        return "";
    }

    // ------------------------------------------------------------------
    // HU-11: opciones de los filtros y grupos
    // ------------------------------------------------------------------

    /** Tipos de unidad que existen en el catálogo ("UNIDADES MEDICAS", "ADMINISTRATIVAS", ...). */
    public List<String> getTipos() {
        return hospitales.stream().map(UnidadHomologada::getIdClasificacion).filter(Objects::nonNull)
                .map(ClasificacionUnidad::getTipoUnidad).filter(Objects::nonNull)
                .map(String::trim).distinct().sorted().collect(Collectors.toList());
    }

    /** Subtipos del tipo elegido (o de todos si no hay tipo). */
    public List<String> getSubtipos() {
        TreeSet<String> r = new TreeSet<>();
        for (UnidadHomologada u : hospitales) {
            ClasificacionUnidad c = u.getIdClasificacion();
            if (c != null && c.getSubTipoUnidad() != null
                    && (tipoUnidad == null || tipoUnidad.equals(c.getTipoUnidad()))) {
                r.add(c.getSubTipoUnidad().trim());
            }
        }
        return new ArrayList<>(r);
    }

    /** Unidades que cumplen el tipo y subtipo elegidos (para el selector de unidades). */
    public List<UnidadHomologada> getOpcionesUnidad() {
        return hospitales.stream().filter(u -> {
            ClasificacionUnidad c = u.getIdClasificacion();
            return (tipoUnidad == null || (c != null && tipoUnidad.equals(c.getTipoUnidad())))
                    && (subtipoUnidad == null || (c != null && subtipoUnidad.equals(c.getSubTipoUnidad())));
        }).collect(Collectors.toList());
    }

    /** Siglas que se dejan en mayúsculas al mostrar tipos y subtipos. */
    private static final Set<String> SIGLAS = Set.of("UMF", "UMR", "UMU", "OOAD", "CSS", "CARO", "IMSS", "HGZ", "C");

    /** "UNIDADES MEDICAS" → "Unidades médicas", "OFICINAS OOAD" → "Oficinas OOAD" (para mostrar). */
    public String etiqueta(String s) {
        if (s == null || s.isBlank()) {
            return "Sin clasificación";
        }
        StringBuilder r = new StringBuilder();
        for (String p : s.trim().split("\\s+")) {
            String w = SIGLAS.contains(p.toUpperCase(Locale.ROOT)) ? p.toUpperCase(Locale.ROOT)
                    : p.toLowerCase(Locale.ROOT).replace("medicas", "médicas").replace("medica", "médica")
                            .replace("guarderia", "guardería").replace("cap.", "capacitación");
            r.append(r.length() == 0 ? "" : " ").append(w);
        }
        return Character.toUpperCase(r.charAt(0)) + r.substring(1);
    }

    public boolean isAgrupado() {
        return "UNIDAD".equals(agrupar) || "TIPO".equals(agrupar);
    }

    /** HU-11: equipos de la tabla agrupados por unidad o por tipo de unidad. */
    public List<Grupo> getGrupos() {
        Map<String, Grupo> m = new LinkedHashMap<>();
        for (Equipo e : equipos) {
            UnidadHomologada u = e.getIdArea() == null ? null : e.getIdArea().getIdUnidadHomologada();
            ClasificacionUnidad c = u == null ? null : u.getIdClasificacion();
            String clave;
            String nombre;
            String detalle;
            if ("TIPO".equals(agrupar)) {
                clave = c == null ? "~" : c.getTipoUnidad() + "|" + c.getSubTipoUnidad();
                nombre = c == null ? "Sin unidad asignada" : etiqueta(c.getTipoUnidad());
                detalle = c == null ? "" : etiqueta(c.getSubTipoUnidad());
            } else {
                clave = u == null ? "~" : String.valueOf(u.getIdUnidadHomologada());
                nombre = u == null ? "Sin unidad asignada" : u.getNombre();
                detalle = c == null ? "" : etiqueta(c.getTipoUnidad()) + " · " + etiqueta(c.getSubTipoUnidad());
            }
            m.computeIfAbsent(clave, k -> new Grupo(k, nombre, detalle)).agregar(e);
        }
        List<Grupo> r = new ArrayList<>(m.values());
        // Los de más equipos primero; "Sin unidad asignada" al final
        r.sort(Comparator.comparing((Grupo g) -> g.getClave().equals("~"))
                .thenComparing(Comparator.comparingInt(Grupo::getTotal).reversed())
                .thenComparing(Grupo::getNombre));
        return r;
    }

    public static class Grupo implements Serializable {

        private static final long serialVersionUID = 1L;

        private final String clave;
        private final String nombre;
        private final String detalle;
        private final List<Equipo> equipos = new ArrayList<>();
        private int enLinea;
        private int conAlerta;
        private int sinConexion;

        Grupo(String clave, String nombre, String detalle) {
            this.clave = clave;
            this.nombre = nombre;
            this.detalle = detalle;
        }

        void agregar(Equipo e) {
            equipos.add(e);
            String s = e.getEstadoConexion();
            if ("ONLINE".equals(s)) {
                enLinea++;
            } else if ("ALERTA".equals(s)) {
                conAlerta++;
            } else if (e.getEstaActivo()) {
                sinConexion++;
            }
        }

        public String getClave() {
            return clave;
        }

        public String getNombre() {
            return nombre;
        }

        public String getDetalle() {
            return detalle;
        }

        public List<Equipo> getEquipos() {
            return equipos;
        }

        public int getTotal() {
            return equipos.size();
        }

        public int getEnLinea() {
            return enLinea;
        }

        public int getConAlerta() {
            return conAlerta;
        }

        public int getSinConexion() {
            return sinConexion;
        }
    }

    // Getters y setters

    public String getTipoUnidad() {
        return tipoUnidad;
    }

    public void setTipoUnidad(String tipoUnidad) {
        this.tipoUnidad = tipoUnidad == null || tipoUnidad.isBlank() ? null : tipoUnidad;
    }

    public String getSubtipoUnidad() {
        return subtipoUnidad;
    }

    public void setSubtipoUnidad(String subtipoUnidad) {
        this.subtipoUnidad = subtipoUnidad == null || subtipoUnidad.isBlank() ? null : subtipoUnidad;
    }

    public List<Short> getUnidades() {
        return unidades;
    }

    public void setUnidades(List<Short> unidades) {
        this.unidades = unidades == null ? new ArrayList<>() : new ArrayList<>(unidades);
    }

    public String getAgrupar() {
        return agrupar;
    }

    public void setAgrupar(String agrupar) {
        this.agrupar = agrupar == null ? "" : agrupar;
    }


    public String getTexto() {
        return texto;
    }

    public void setTexto(String texto) {
        this.texto = texto;
    }

    public String getEstado() {
        return estado;
    }

    public void setEstado(String estado) {
        this.estado = estado == null || estado.isBlank() ? null : estado;
    }

    public Short getIdUnidadHomologada() {
        return idUnidadHomologada;
    }

    public void setIdUnidadHomologada(Short idUnidadHomologada) {
        this.idUnidadHomologada = idUnidadHomologada;
    }

    public List<String> getEstados() {
        return InventarioBean.ESTADOS;
    }

    public List<UnidadHomologada> getHospitales() {
        return hospitales;
    }

    public List<Equipo> getEquipos() {
        return equipos;
    }

    /** Encargados de cada unidad (una sola consulta al abrir la página). */
    private void cargarEncargados() {
        encargados = new java.util.HashMap<>();
        for (modelo.UnidadHomologada u : catalogoBean.listarUnidadesConResponsables()) {
            if (u.getResponsables() != null && !u.getResponsables().isEmpty()) {
                encargados.put(u.getIdUnidadHomologada(), u.getResponsables().stream()
                        .filter(modelo.Usuario::getEstaActivo)
                        .map(modelo.Usuario::getNombre)
                        .collect(Collectors.joining(", ")));
            }
        }
    }

    /**
     * Columna "Responsable": el responsable propio del equipo; si no tiene, los
     * encargados de su unidad (la vista los muestra en gris para distinguirlos).
     */
    public String encargadosUnidad(Equipo e) {
        String r = encargados.get(logica_negocio.Alcance.unidadDe(e));
        return r == null || r.isEmpty() ? null : r;
    }
}
