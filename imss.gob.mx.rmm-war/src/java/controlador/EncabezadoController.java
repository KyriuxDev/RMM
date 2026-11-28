package controlador;

import jakarta.ejb.EJB;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.util.List;
import logica_negocio.AlertasBean;
import logica_negocio.InventarioBean;
import modelo.Equipo;

/**
 * Encabezado superior (plantillas/partes/encabezado.xhtml):
 *   - Buscador de equipos por hostname, IP o MAC (Enter = buscar).
 *       · Si hay un solo equipo (o uno coincide exacto) abre su ficha.
 *       · Si hay varios, abre el listado ya filtrado con ese texto.
 *       · Con permiso de Inventario va a Inventario; si no, a Monitoreo.
 *   - Campana con el número de alertas sin atender.
 *
 * @author kyriux
 */
@Named("encabezadoCtrl")
@RequestScoped
public class EncabezadoController {

    @jakarta.inject.Inject
    private AlcanceController alcance;

    @EJB
    private InventarioBean inventarioBean;

    @EJB
    private AlertasBean alertasBean;

    @Inject
    private AuthController authCtrl;

    private String texto;
    private Long alertasActivas;

    public String buscar() {
        String t = texto == null ? "" : texto.trim();
        if (t.isEmpty()) {
            return null;
        }
        boolean inventario = authCtrl.tienePermiso("GESTIONAR_INVENTARIO");
        boolean monitoreo = authCtrl.tienePermiso("VER_MONITOREO");
        if (!inventario && !monitoreo) {
            Mensajes.error("Sin permiso", "Su rol no puede consultar equipos.");
            return null;
        }

        List<Equipo> encontrados = alcance.get().filtrar(inventarioBean.listarEquipos(t, null, null), e -> e);
        Equipo uno = exacto(encontrados, t);
        if (uno == null && encontrados.size() == 1) {
            uno = encontrados.get(0);
        }

        if (uno != null) {
            return (inventario ? "/vista/inventario/detalle-equipo" : "/vista/monitoreo/equipo")
                    + "?faces-redirect=true&id=" + uno.getIdEquipo();
        }
        // Varios o ninguno: el listado filtrado (si no hay, ahí mismo lo dice)
        return (inventario ? "/vista/inventario/equipos" : "/vista/monitoreo/estado-rendimiento")
                + "?faces-redirect=true&q=" + t;
    }

    /** Equipo cuyo hostname, IP o MAC es exactamente el texto (p. ej. "11.1.21.20" no es "11.1.21.200"). */
    private static Equipo exacto(List<Equipo> lista, String t) {
        Equipo r = null;
        for (Equipo e : lista) {
            if (t.equalsIgnoreCase(e.getHostname()) || t.equals(e.getIpLocal())
                    || t.equalsIgnoreCase(e.getDireccionMac())) {
                if (r != null) {
                    return null;   // más de uno igual: mejor el listado
                }
                r = e;
            }
        }
        return r;
    }

    /** Alertas sin atender (se calcula una vez por página). */
    public long getAlertasActivas() {
        if (alertasActivas == null) {
            alertasActivas = authCtrl.tienePermiso("GESTIONAR_ALERTAS") ? alertasBean.contarActivas(alcance.get()) : 0L;
        }
        return alertasActivas;
    }

    public String getTexto() {
        return texto;
    }

    public void setTexto(String texto) {
        this.texto = texto;
    }
}
