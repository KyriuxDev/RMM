package logica_negocio;

import acceso_datos.AlertaFacade;
import acceso_datos.EquipoFacade;
import acceso_datos.IncidenciaFacade;
import acceso_datos.UnidadHomologadaFacade;
import jakarta.ejb.EJB;
import jakarta.ejb.LocalBean;
import jakarta.ejb.Stateless;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import modelo.Equipo;
import modelo.UnidadHomologada;

/**
 * Datos de Tableros → Vista general (PR-03, SD-04a).
 *
 * Indicadores (equipos por estado, disponibilidad, alertas activas e incidencias
 * abiertas), equipos por unidad y la lista de equipos que llevan más tiempo sin señal.
 *
 * @author kyriux
 */
@Stateless
@LocalBean
public class TablerosBean {

    @EJB
    private EquipoFacade equipoFacade;

    @EJB
    private AlertaFacade alertaFacade;

    @EJB
    private IncidenciaFacade incidenciaFacade;

    @EJB
    private UnidadHomologadaFacade unidadFacade;

    /** Indicadores de la parte de arriba del tablero (todo el OOAD). */
    public Resumen resumen() {
        return resumen(Alcance.total());
    }

    /** Indicadores de la parte de arriba del tablero, sólo con las unidades del alcance. */
    public Resumen resumen(Alcance alcance) {
        if (alcance.isSinUnidades()) {
            return new Resumen();
        }
        boolean total = alcance.isTotal();
        java.util.Set<Short> u = alcance.getUnidades();
        Map<String, Long> porEstado = total ? equipoFacade.contarActivosPorEstado() : equipoFacade.contarActivosPorEstado(u);
        Resumen r = new Resumen();
        r.enLinea = porEstado.getOrDefault("ONLINE", 0L);
        r.conAlerta = porEstado.getOrDefault("ALERTA", 0L);
        r.sinConexion = porEstado.entrySet().stream()
                .filter(e -> !"ONLINE".equals(e.getKey()) && !"ALERTA".equals(e.getKey()))
                .mapToLong(Map.Entry::getValue).sum();
        r.activos = r.enLinea + r.conAlerta + r.sinConexion;
        r.bajas = total ? equipoFacade.contarBajas() : equipoFacade.contarBajas(u);
        r.alertasActivas = total ? alertaFacade.contarActivas() : alertaFacade.contarActivas(u);
        r.incidenciasAbiertas = total ? incidenciaFacade.contarAbiertas() : incidenciaFacade.contarAbiertas(u);
        return r;
    }

    /**
     * Mi actividad → "Unidades a mi cargo": las unidades de las que el usuario es
     * responsable (Administración → Unidades) con sus equipos por estado. Las que
     * todavía no tienen equipos salen en ceros.
     */
    public List<FilaUnidad> unidadesACargo(Integer idUsuario) {
        List<FilaUnidad> r = new java.util.ArrayList<>();
        if (idUsuario == null) {
            return r;
        }
        Map<Short, FilaUnidad> porId = new LinkedHashMap<>();
        for (FilaUnidad f : equiposPorUnidad()) {
            porId.put(f.idUnidadHomologada, f);
        }
        for (UnidadHomologada u : unidadFacade.unidadesACargo(idUsuario)) {
            FilaUnidad f = porId.get(u.getIdUnidadHomologada());
            r.add(f != null ? f : new FilaUnidad(u.getIdUnidadHomologada(), u.getNombre()));
        }
        return r;
    }

    /** Equipos por unidad (las que más equipos tienen primero). */
    public List<FilaUnidad> equiposPorUnidad() {
        Map<Short, FilaUnidad> filas = new LinkedHashMap<>();
        for (Object[] f : equipoFacade.contarPorUnidadYEstado()) {
            Short id = (Short) f[0];
            FilaUnidad fila = filas.computeIfAbsent(id, k -> new FilaUnidad(k, (String) f[1]));
            long n = ((Number) f[3]).longValue();
            String estado = (String) f[2];
            if ("ONLINE".equals(estado)) {
                fila.enLinea += n;
            } else if ("ALERTA".equals(estado)) {
                fila.conAlerta += n;
            } else {
                fila.sinConexion += n;
            }
            fila.total += n;
        }
        // Coordenadas de cada unidad para el mapa (son pocas unidades: una búsqueda por cada una)
        for (FilaUnidad fila : filas.values()) {
            if (fila.idUnidadHomologada != null) {
                UnidadHomologada u = unidadFacade.find(fila.idUnidadHomologada);
                if (u != null) {
                    fila.latitud = u.getLatitud();
                    fila.longitud = u.getLongitud();
                }
            }
        }
        List<FilaUnidad> r = new ArrayList<>(filas.values());
        r.sort(Comparator.comparingLong(FilaUnidad::getTotal).reversed().thenComparing(FilaUnidad::getNombre));
        return r;
    }

    public List<Equipo> sinSenal(int maximo) {
        return equipoFacade.listarSinSenal(maximo);
    }

    public List<Equipo> sinSenal(int maximo, Alcance alcance) {
        if (alcance.isTotal()) {
            return sinSenal(maximo);
        }
        return alcance.isSinUnidades() ? new ArrayList<>() : equipoFacade.listarSinSenal(maximo, alcance.getUnidades());
    }

    /** Equipos por unidad, sólo las unidades del alcance. */
    public List<FilaUnidad> equiposPorUnidad(Alcance alcance) {
        List<FilaUnidad> r = equiposPorUnidad();
        if (!alcance.isTotal()) {
            r.removeIf(f -> !alcance.permite(f.idUnidadHomologada));
        }
        return r;
    }

    public List<Equipo> ultimosRegistrados(int maximo) {
        return equipoFacade.listarUltimosRegistrados(maximo);
    }

    /** Porcentaje entero (0 si no hay base). */
    static long porcentaje(long parte, long total) {
        return total == 0 ? 0 : Math.round(parte * 100.0 / total);
    }

    // ------------------------------------------------------------------

    public static class Resumen implements Serializable {

        private static final long serialVersionUID = 1L;
        long activos;
        long enLinea;
        long sinConexion;
        long conAlerta;
        long bajas;
        long alertasActivas;
        long incidenciasAbiertas;

        public long getActivos() {
            return activos;
        }

        public long getEnLinea() {
            return enLinea;
        }

        public long getSinConexion() {
            return sinConexion;
        }

        public long getConAlerta() {
            return conAlerta;
        }

        public long getBajas() {
            return bajas;
        }

        public long getAlertasActivas() {
            return alertasActivas;
        }

        public long getIncidenciasAbiertas() {
            return incidenciasAbiertas;
        }

        /** Disponibilidad: equipos en línea (o con alerta, que sí reportan) entre los activos. */
        public long getDisponibilidad() {
            return porcentaje(enLinea + conAlerta, activos);
        }
    }

    public static class FilaUnidad implements Serializable {

        private static final long serialVersionUID = 1L;
        private final Short idUnidadHomologada;
        private final String nombre;
        long total;
        long enLinea;
        long sinConexion;
        long conAlerta;
        Double latitud;
        Double longitud;

        FilaUnidad(Short idUnidadHomologada, String nombre) {
            this.idUnidadHomologada = idUnidadHomologada;
            this.nombre = nombre;
        }

        public Short getIdUnidadHomologada() {
            return idUnidadHomologada;
        }

        public String getNombre() {
            return nombre;
        }

        public Double getLatitud() {
            return latitud;
        }

        public Double getLongitud() {
            return longitud;
        }

        public long getTotal() {
            return total;
        }

        public long getEnLinea() {
            return enLinea;
        }

        public long getSinConexion() {
            return sinConexion;
        }

        public long getConAlerta() {
            return conAlerta;
        }

        public long getDisponibilidad() {
            return porcentaje(enLinea + conAlerta, total);
        }
    }
}
