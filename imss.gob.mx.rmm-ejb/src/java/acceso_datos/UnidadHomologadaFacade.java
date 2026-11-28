/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package acceso_datos;

import jakarta.ejb.Stateless;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import modelo.UnidadHomologada;

/**
 *
 * @author kyriux
 */
@Stateless
public class UnidadHomologadaFacade extends AbstractFacade<UnidadHomologada> {

    @PersistenceContext(unitName = "rmmPU")
    private EntityManager em;

    @Override
    protected EntityManager getEntityManager() {
        return em;
    }

    public UnidadHomologadaFacade() {
        super(UnidadHomologada.class);
    }
    
    /** Unidades de las que el usuario es responsable (Mi actividad → "Unidades a mi cargo"). */
    public java.util.List<UnidadHomologada> unidadesACargo(Integer idUsuario) {
        return em.createQuery("SELECT DISTINCT uh FROM UnidadHomologada uh JOIN uh.responsables r"
                + " WHERE r.idUsuario = :id ORDER BY uh.nombre", UnidadHomologada.class)
                .setParameter("id", idUsuario)
                .getResultList();
    }

    /** Unidad (hospital o sede) del área del equipo, o null si el equipo no tiene área o unidad. */
    public UnidadHomologada unidadDeEquipo(Integer idEquipo) {
        java.util.List<UnidadHomologada> r = em.createQuery(
                "SELECT a.idUnidadHomologada FROM Equipo e JOIN e.idArea a WHERE e.idEquipo = :id",
                UnidadHomologada.class)
                .setParameter("id", idEquipo)
                .getResultList();
        return r.isEmpty() ? null : r.get(0);
    }
}
