package controlador;

import excepciones.Excepciones;
import jakarta.annotation.PostConstruct;
import jakarta.ejb.EJB;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Named;
import jakarta.json.Json;
import jakarta.json.JsonArrayBuilder;
import java.io.Serializable;
import java.util.List;
import java.util.stream.Collectors;
import java.util.ArrayList;
import logica_negocio.AdministracionBean;
import logica_negocio.CatalogoUnidadesBean;
import modelo.UnidadHomologada;
import modelo.Usuario;

/**
 * Controlador de Administración → Unidades.
 *
 * Por cada unidad homologada se captura:
 *   - Latitud y longitud, para el Geomapa de Tableros → Vista general. El punto se
 *     escribe o se elige con clic en el mapa (resources/js/administracion/ubicacion-unidades.js).
 *   - Responsables (varios: auxiliares, supervisores, jefe). Reciben el correo de
 *     alertas críticas (HU-15) y se proponen como técnico de las incidencias (HU-7).
 *
 * @author kyriux
 */
@Named("unidadesCtrl")
@ViewScoped
public class UnidadesController implements Serializable {

    private static final long serialVersionUID = 1L;

    @EJB
    private CatalogoUnidadesBean catalogoBean;

    @EJB
    private AdministracionBean administracionBean;

    private List<UnidadHomologada> unidades;
    private List<Usuario> usuarios;

    // Formulario
    private Short idUnidadHomologada;
    private Double latitud;
    private Double longitud;
    private List<Integer> idsResponsables = new ArrayList<>();

    // Filtros de la tabla
    private boolean soloSinUbicacion;
    private boolean soloSinResponsable;

    @PostConstruct
    public void init() {
        unidades = catalogoBean.listarUnidadesConResponsables();
        usuarios = administracionBean.listarUsuariosActivos();
    }

    /** Al elegir la unidad en la lista: carga sus coordenadas (si tiene). */
    public void cambiarUnidad() {
        UnidadHomologada u = unidad(idUnidadHomologada);
        latitud = u == null ? null : u.getLatitud();
        longitud = u == null ? null : u.getLongitud();
        idsResponsables = new ArrayList<>();
        if (u != null && u.getResponsables() != null) {
            u.getResponsables().forEach(r -> idsResponsables.add(r.getIdUsuario()));
        }
    }

    /** Botón "Ubicar" de la tabla. */
    public void seleccionar(UnidadHomologada u) {
        idUnidadHomologada = u.getIdUnidadHomologada();
        cambiarUnidad();
    }

    public void guardar() {
        try {
            catalogoBean.guardarUnidad(idUnidadHomologada, latitud, longitud, idsResponsables);
            UnidadHomologada u = unidad(idUnidadHomologada);
            unidades = catalogoBean.listarUnidadesConResponsables();
            int n = idsResponsables == null ? 0 : idsResponsables.size();
            Mensajes.info("Unidad guardada", (u == null ? "La unidad" : u.getNombre())
                    + (latitud == null ? " no aparece en el mapa" : " aparece en el Geomapa")
                    + (n == 0 ? " y no tiene responsables." : " y tiene " + n + " responsable(s)."));
            limpiar();
        } catch (Excepciones e) {
            Mensajes.error("formUbicacion", e, "No se guardó la ubicación");
        }
    }

    /** Quita las coordenadas de la unidad seleccionada (conserva sus responsables). */
    public void quitar() {
        UnidadHomologada u = unidad(idUnidadHomologada);
        if (u != null && u.getResponsables() != null) {
            idsResponsables = new ArrayList<>();
            u.getResponsables().forEach(r -> idsResponsables.add(r.getIdUsuario()));
        }
        latitud = null;
        longitud = null;
        guardar();
    }

    public void limpiar() {
        idUnidadHomologada = null;
        latitud = null;
        longitud = null;
        idsResponsables = new ArrayList<>();
    }

    private UnidadHomologada unidad(Short id) {
        if (id == null) {
            return null;
        }
        return unidades.stream().filter(u -> id.equals(u.getIdUnidadHomologada())).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------
    // Datos para la vista
    // ------------------------------------------------------------------

    public List<UnidadHomologada> getUnidades() {
        return unidades;
    }

    public List<UnidadHomologada> getUnidadesTabla() {
        return unidades.stream()
                .filter(u -> !soloSinUbicacion || !tieneUbicacion(u))
                .filter(u -> !soloSinResponsable || !tieneResponsables(u))
                .collect(Collectors.toList());
    }

    public boolean tieneResponsables(UnidadHomologada u) {
        return u.getResponsables() != null && !u.getResponsables().isEmpty();
    }

    public long getSinResponsable() {
        return unidades.stream().filter(u -> !tieneResponsables(u)).count();
    }

    /** "Ana López (Auxiliar)" */
    public String etiquetaUsuario(Usuario u) {
        return u.getNombre() + (u.getIdRol() == null ? "" : " (" + u.getIdRol().getNombre() + ")");
    }

    public List<Usuario> getUsuarios() {
        return usuarios;
    }

    public boolean tieneUbicacion(UnidadHomologada u) {
        return u.getLatitud() != null && u.getLongitud() != null;
    }

    public long getSinUbicacion() {
        return unidades.stream().filter(u -> !tieneUbicacion(u)).count();
    }

    /** ¿La unidad del formulario ya tenía coordenadas guardadas? (para el botón "Quitar"). */
    public boolean isSeleccionadaConUbicacion() {
        UnidadHomologada u = unidad(idUnidadHomologada);
        return u != null && tieneUbicacion(u);
    }

    public String tipo(UnidadHomologada u) {
        return u.getIdClasificacion() == null ? "" : u.getIdClasificacion().getTipoUnidad();
    }

    /** Las demás unidades con ubicación, como referencia en el mapa: [{id, nombre, lat, lng}]. */
    public String getUnidadesJson() {
        JsonArrayBuilder arr = Json.createArrayBuilder();
        for (UnidadHomologada u : unidades) {
            if (tieneUbicacion(u)) {
                arr.add(Json.createObjectBuilder()
                        .add("id", u.getIdUnidadHomologada().intValue())
                        .add("nombre", u.getNombre() == null ? "Sin nombre" : u.getNombre())
                        .add("lat", u.getLatitud())
                        .add("lng", u.getLongitud()));
            }
        }
        return arr.build().toString();
    }

    public double getLatMin() { return CatalogoUnidadesBean.LAT_MIN; }
    public double getLatMax() { return CatalogoUnidadesBean.LAT_MAX; }
    public double getLngMin() { return CatalogoUnidadesBean.LNG_MIN; }
    public double getLngMax() { return CatalogoUnidadesBean.LNG_MAX; }

    // ------------------------------------------------------------------
    // Getters / setters
    // ------------------------------------------------------------------

    public Short getIdUnidadHomologada() { return idUnidadHomologada; }
    public void setIdUnidadHomologada(Short idUnidadHomologada) { this.idUnidadHomologada = idUnidadHomologada; }
    public Double getLatitud() { return latitud; }
    public void setLatitud(Double latitud) { this.latitud = latitud; }
    public Double getLongitud() { return longitud; }
    public void setLongitud(Double longitud) { this.longitud = longitud; }
    public List<Integer> getIdsResponsables() { return idsResponsables; }
    public void setIdsResponsables(List<Integer> idsResponsables) { this.idsResponsables = idsResponsables; }
    public boolean isSoloSinResponsable() { return soloSinResponsable; }
    public void setSoloSinResponsable(boolean soloSinResponsable) { this.soloSinResponsable = soloSinResponsable; }
    public boolean isSoloSinUbicacion() { return soloSinUbicacion; }
    public void setSoloSinUbicacion(boolean soloSinUbicacion) { this.soloSinUbicacion = soloSinUbicacion; }
}
