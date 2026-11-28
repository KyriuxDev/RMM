/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package acceso_datos;

import jakarta.ejb.Stateless;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import modelo.Alerta;

/**
 *
 * @author kyriux
 */
@Stateless
public class AlertaFacade extends AbstractFacade<Alerta> {

    @PersistenceContext(unitName = "rmmPU")
    private EntityManager em;

    @Override
    protected EntityManager getEntityManager() {
        return em;
    }

    public AlertaFacade() {
        super(Alerta.class);
    }
    

    /** Alertas sin atender (estado "Activa"). */
    public long contarActivas() {
        return em.createQuery("SELECT COUNT(a) FROM Alerta a WHERE UPPER(a.estado) = 'ACTIVA'", Long.class)
                .getSingleResult();
    }

    /** Alertas sin atender de equipos de esas unidades (no vacío). */
    public long contarActivas(java.util.Collection<Short> unidades) {
        return em.createQuery("SELECT COUNT(a) FROM Alerta a JOIN a.idEquipo e JOIN e.idArea ar"
                + " WHERE UPPER(a.estado) = 'ACTIVA' AND ar.idUnidadHomologada.idUnidadHomologada IN :u", Long.class)
                .setParameter("u", unidades).getSingleResult();
    }
}
