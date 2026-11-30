package acceso_datos;

import jakarta.ejb.Stateless;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import modelo.Equipo;
import modelo.Incidencia;
import modelo.SesionMonitoreo;

/**
 * Consultas de sólo lectura para Reportes → Disponibilidad, SLA e incidencias (HU-13).
 *
 * Todas reciben el mismo filtro de equipos:
 *   - unidades: unidades que puede ver el usuario; null = alcance total (incluye
 *     equipos sin área o sin unidad).
 *   - idRegion / idUnidad: filtros de la pantalla (null = sin filtro).
 *
 * El periodo es [desde, hasta).
 *
 * @author kyriux
 */
@Stateless
public class ReportesFacade {

    @PersistenceContext(unitName = "rmmPU")
    private EntityManager em;

    /** Alias de la consulta: e = equipo, a = área, u = unidad homologada. */
    private static final String JOIN_UNIDAD = " LEFT JOIN e.idArea a LEFT JOIN a.idUnidadHomologada u";

    /**
     * Equipos que existieron en algún momento del periodo: registrados antes de
     * hasta y no dados de baja antes de desde.
     */
    public List<Equipo> equiposDelPeriodo(Collection<Short> unidades, Short idRegion, Short idUnidad,
            Date desde, Date hasta) {
        String jpql = "SELECT e FROM Equipo e" + JOIN_UNIDAD
                + " WHERE (e.fechaRegistro IS NULL OR e.fechaRegistro < :hasta)"
                + " AND (e.fechaBaja IS NULL OR e.fechaBaja > :desde)"
                + " AND (e.estaActivo = TRUE OR e.fechaBaja IS NOT NULL)"
                + filtro(unidades, idRegion, idUnidad)
                + " ORDER BY e.hostname";
        TypedQuery<Equipo> q = em.createQuery(jpql, Equipo.class)
                .setParameter("desde", desde)
                .setParameter("hasta", hasta);
        return parametros(q, unidades, idRegion, idUnidad).getResultList();
    }

    /** Sesiones de monitoreo que se traslapan con el periodo (abiertas incluidas). */
    public List<SesionMonitoreo> sesionesDelPeriodo(Collection<Short> unidades, Short idRegion, Short idUnidad,
            Date desde, Date hasta) {
        String jpql = "SELECT s FROM SesionMonitoreo s JOIN s.idEquipo e" + JOIN_UNIDAD
                + " WHERE s.inicioSesion < :hasta"
                + " AND (s.finSesion IS NULL OR s.finSesion > :desde)"
                + filtro(unidades, idRegion, idUnidad);
        TypedQuery<SesionMonitoreo> q = em.createQuery(jpql, SesionMonitoreo.class)
                .setParameter("desde", desde)
                .setParameter("hasta", hasta);
        return parametros(q, unidades, idRegion, idUnidad).getResultList();
    }

    /** Incidencias registradas en el periodo (la más reciente primero). */
    public List<Incidencia> incidenciasDelPeriodo(Collection<Short> unidades, Short idRegion, Short idUnidad,
            Date desde, Date hasta) {
        String jpql = "SELECT i FROM Incidencia i JOIN i.idEquipo e" + JOIN_UNIDAD
                + " WHERE i.fechaRegistro >= :desde AND i.fechaRegistro < :hasta"
                + filtro(unidades, idRegion, idUnidad)
                + " ORDER BY i.fechaRegistro DESC";
        TypedQuery<Incidencia> q = em.createQuery(jpql, Incidencia.class)
                .setParameter("desde", desde)
                .setParameter("hasta", hasta);
        return parametros(q, unidades, idRegion, idUnidad).getResultList();
    }

    private static String filtro(Collection<Short> unidades, Short idRegion, Short idUnidad) {
        StringBuilder sb = new StringBuilder();
        if (unidades != null) {
            sb.append(" AND u.idUnidadHomologada IN :unidades");
        }
        if (idRegion != null) {
            sb.append(" AND u.idRegion.idRegion = :region");
        }
        if (idUnidad != null) {
            sb.append(" AND u.idUnidadHomologada = :unidad");
        }
        return sb.toString();
    }

    private static <T> TypedQuery<T> parametros(TypedQuery<T> q, Collection<Short> unidades,
            Short idRegion, Short idUnidad) {
        if (unidades != null) {
            q.setParameter("unidades", unidades);
        }
        if (idRegion != null) {
            q.setParameter("region", idRegion);
        }
        if (idUnidad != null) {
            q.setParameter("unidad", idUnidad);
        }
        return q;
    }
}
