package logica_negocio;

import acceso_datos.AreaFacade;
import acceso_datos.RegionFacade;
import acceso_datos.UnidadHomologadaFacade;
import jakarta.ejb.EJB;
import jakarta.ejb.LocalBean;
import jakarta.ejb.Stateless;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import modelo.Equipo;
import modelo.ClasificacionUnidad;
import modelo.Zona;
import java.util.stream.Collectors;
import java.util.Map;
import acceso_datos.EquipoFacade;
import acceso_datos.ClasificacionUnidadFacade;
import acceso_datos.ZonaFacade;
import acceso_datos.UsuarioFacade;
import modelo.Usuario;
import excepciones.Excepciones;
import modelo.Area;
import modelo.Region;
import modelo.UnidadHomologada;

/**
 * Lógica de negocio de SD-07b Consultar catálogo de unidades, y consultas
 * del catálogo que usan otras pantallas (por ejemplo, el alta de equipo).
 *
 * Es sólo de consulta, así que no tiene validaciones de respaldo.
 *
 * @author kyriux
 */
@Stateless
@LocalBean
public class CatalogoUnidadesBean {

    /** Valores de unidad_informacion.tipo_regimen. */
    public static final List<String> REGIMENES = List.of("ORDINARIO", "EX BIENESTAR");

    @EJB
    private AreaFacade areaFacade;

    @EJB
    private RegionFacade regionFacade;

    @EJB
    private UnidadHomologadaFacade unidadHomologadaFacade;

    @EJB
    private ZonaFacade zonaFacade;

    @EJB
    private ClasificacionUnidadFacade clasificacionFacade;

    @EJB
    private EquipoFacade equipoFacade;

    @EJB
    private UsuarioFacade usuarioFacade;

    /**
     * listarUnidades(filtro) de SD-07b: cada fila es un área con su unidad de
     * información, centro de costo, inmueble, unidad homologada y región.
     *
     * @param texto    texto a buscar (null o vacío = sin filtro)
     * @param idRegion región (null = todas)
     * @param regimen  ORDINARIO / EX BIENESTAR (null = todos)
     * @param idUnidadHomologada hospital o sede (null = todos)
     */
    public List<Area> listarUnidades(String texto, Short idRegion, String regimen, Short idUnidadHomologada) {
        String t = Validacion.limpiar(texto);
        String r = Validacion.limpiar(regimen);
        return areaFacade.buscarCatalogo(t, idRegion, r, idUnidadHomologada);
    }

    /** Regiones ordenadas por número (I, II, III...). */
    public List<Region> listarRegiones() {
        List<Region> lista = new ArrayList<>(regionFacade.findAll());
        lista.sort(Comparator.comparing(Region::getNombre));
        return lista;
    }

    /** Hospitales y sedes (tabla unidad_homologada), ordenados por nombre. */
    public List<UnidadHomologada> listarUnidadesHomologadas() {
        List<UnidadHomologada> lista = new ArrayList<>(unidadHomologadaFacade.findAll());
        lista.sort(Comparator.comparing(UnidadHomologada::getNombre));
        return lista;
    }

    /** Áreas (unidad / servicio) de un hospital o sede (unidad homologada). */
    public List<Area> listarAreas(Short idUnidadHomologada) {
        return idUnidadHomologada == null ? new ArrayList<>()
                : areaFacade.listarPorUnidadHomologada(idUnidadHomologada);
    }

    /** Área por id, o null. */
    public Area buscarArea(Integer idArea) {
        return idArea == null ? null : areaFacade.find(idArea);
    }

    /** Región por id, o null. */
    public Region buscarRegion(Short idRegion) {
        return idRegion == null ? null : regionFacade.find(idRegion);
    }

    // ------------------------------------------------------------------
    // Ubicación de unidades (Geomapa de Tableros → Vista general)
    // ------------------------------------------------------------------

    /** Límites aproximados del estado de Oaxaca, con margen, para atrapar coordenadas mal capturadas. */
    public static final double LAT_MIN = 15.5, LAT_MAX = 18.8;
    public static final double LNG_MIN = -98.7, LNG_MAX = -93.7;

    /**
     * Guarda la latitud y longitud de una unidad homologada. Si las dos vienen
     * vacías, le quita la ubicación (deja de dibujarse en el mapa).
     *
     * @throws Excepciones si la unidad no existe, falta una de las dos
     *         coordenadas o el punto queda fuera de Oaxaca (casi siempre es
     *         que se invirtieron latitud y longitud o falta el signo menos)
     */
    public void guardarCoordenadas(Short idUnidadHomologada, Double latitud, Double longitud) {
        UnidadHomologada u = buscarUnidadHomologada(idUnidadHomologada);
        if (u == null) {
            throw new Excepciones("unidad", "Seleccione la unidad.");
        }
        if (latitud == null && longitud == null) {
            u.setLatitud(null);
            u.setLongitud(null);
            unidadHomologadaFacade.edit(u);
            return;
        }
        if (latitud == null) {
            throw new Excepciones("latitud", "Escriba la latitud o elija el punto en el mapa.");
        }
        if (longitud == null) {
            throw new Excepciones("longitud", "Escriba la longitud o elija el punto en el mapa.");
        }
        if (latitud < LAT_MIN || latitud > LAT_MAX) {
            throw new Excepciones("latitud", String.format(java.util.Locale.ROOT,
                    "La latitud debe estar entre %.1f y %.1f (estado de Oaxaca).", LAT_MIN, LAT_MAX));
        }
        if (longitud < LNG_MIN || longitud > LNG_MAX) {
            throw new Excepciones("longitud", String.format(java.util.Locale.ROOT,
                    "La longitud debe estar entre %.1f y %.1f (estado de Oaxaca; lleva signo menos).", LNG_MIN, LNG_MAX));
        }
        // 6 decimales ≈ 10 cm: más precisión no aporta nada
        u.setLatitud(Math.round(latitud * 1e6) / 1e6);
        u.setLongitud(Math.round(longitud * 1e6) / 1e6);
        unidadHomologadaFacade.edit(u);
    }

    /**
     * Guarda en una sola transacción la ubicación y los responsables de la unidad
     * (Administración → Unidades).
     *
     * @param idsResponsables usuarios activos a cargo de la unidad (vacío = ninguno)
     */
    public void guardarUnidad(Short idUnidadHomologada, Double latitud, Double longitud,
            List<Integer> idsResponsables) {
        guardarCoordenadas(idUnidadHomologada, latitud, longitud);
        guardarResponsables(idUnidadHomologada, idsResponsables);
    }

    /** Reemplaza los responsables de la unidad. Sólo acepta usuarios activos. */
    public void guardarResponsables(Short idUnidadHomologada, List<Integer> idsResponsables) {
        UnidadHomologada u = buscarUnidadHomologada(idUnidadHomologada);
        if (u == null) {
            throw new Excepciones("unidad", "Seleccione la unidad.");
        }
        List<Usuario> nuevos = new ArrayList<>();
        if (idsResponsables != null) {
            for (Integer id : idsResponsables) {
                Usuario us = id == null ? null : usuarioFacade.find(id);
                if (us == null || !us.getEstaActivo()) {
                    throw new Excepciones("responsables", "Uno de los responsables ya no existe o está inactivo.");
                }
                if (nuevos.stream().noneMatch(x -> x.getIdUsuario().equals(us.getIdUsuario()))) {
                    nuevos.add(us);
                }
            }
        }
        u.setResponsables(nuevos);
        unidadHomologadaFacade.edit(u);
    }

    /** Responsables activos de la unidad del equipo (vacío si el equipo no tiene unidad o no hay). */
    public List<Usuario> responsablesDeEquipo(Integer idEquipo) {
        UnidadHomologada u = idEquipo == null ? null : unidadHomologadaFacade.unidadDeEquipo(idEquipo);
        if (u == null || u.getResponsables() == null) {
            return new ArrayList<>();
        }
        return u.getResponsables().stream().filter(Usuario::getEstaActivo).collect(Collectors.toList());
    }

    /** Usuario responsable del equipo (no de la unidad), o null. */
    public Usuario responsableDelEquipo(Integer idEquipo) {
        Equipo e = idEquipo == null ? null : equipoFacade.find(idEquipo);
        return e == null ? null : e.getIdUsuario();
    }

    /** Unidades homologadas con sus responsables ya cargados (Administración → Unidades). */
    public List<UnidadHomologada> listarUnidadesConResponsables() {
        List<UnidadHomologada> lista = listarUnidadesHomologadas();
        lista.forEach(u -> {
            if (u.getResponsables() != null) {
                u.getResponsables().size();   // carga la relación dentro de la transacción
            }
        });
        return lista;
    }

    /** Unidades de las que el usuario es responsable. */
    public List<UnidadHomologada> unidadesACargo(Integer idUsuario) {
        return idUsuario == null ? new ArrayList<>() : unidadHomologadaFacade.unidadesACargo(idUsuario);
    }

    /** Unidad homologada por id, o null. */
    public UnidadHomologada buscarUnidadHomologada(Short idUnidadHomologada) {
        return idUnidadHomologada == null ? null : unidadHomologadaFacade.find(idUnidadHomologada);
    }

    // ------------------------------------------------------------------
    // Estructura (SD-07b consultarEstructura): áreas y sus equipos
    // ------------------------------------------------------------------

    /** Áreas con los filtros de la pantalla Estructura (todos opcionales). */
    public List<Area> listarEstructura(String texto, Short idUnidadHomologada, Short idRegion, Short numZona,
            String tipoUnidad, String regimen, boolean sinUnidad) {
        return areaFacade.buscarEstructura(Validacion.limpiar(texto), idUnidadHomologada, idRegion, numZona,
                Validacion.limpiar(tipoUnidad), Validacion.limpiar(regimen), sinUnidad);
    }

    /** Equipos activos por área (idArea → cantidad). */
    public Map<Integer, Long> contarEquiposPorArea() {
        return equipoFacade.contarActivosPorArea();
    }

    /** Equipos de un área (los dados de baja al final). */
    public List<Equipo> listarEquiposDeArea(Integer idArea) {
        return idArea == null ? new ArrayList<>() : equipoFacade.listarPorArea(idArea);
    }

    /** Zonas ordenadas por número; con idRegion sólo las de esa región. */
    public List<Zona> listarZonas(Short idRegion) {
        List<Zona> lista = new ArrayList<>(zonaFacade.findAll());
        if (idRegion != null) {
            lista.removeIf(z -> z.getIdRegion() == null || !idRegion.equals(z.getIdRegion().getIdRegion()));
        }
        lista.sort(Comparator.comparing(Zona::getNumZona));
        return lista;
    }

    /** Tipos de unidad (HGZ, UMF, ...) sin repetir, en orden alfabético. */
    public List<String> listarTiposUnidad() {
        return clasificacionFacade.findAll().stream()
                .map(ClasificacionUnidad::getTipoUnidad)
                .filter(t -> t != null && !t.isBlank())
                .distinct().sorted().collect(Collectors.toList());
    }
}
